package com.himanshuvaza.statussaver

import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.AttributeSet
import android.util.LruCache
import android.util.Size
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.RequiresApi
import androidx.annotation.StringRes
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.himanshuvaza.statussaver.databinding.ItemSavedStatusBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// ─────────────────────────────────────────────────────────────────────────────
// Model
// ─────────────────────────────────────────────────────────────────────────────

/**
 * A status shown in a grid or the viewer: usually one saved in Downloads/StatusSaver; in the
 * picker, one still in WhatsApp's folder (see [StatusFile.toItem]).
 */
data class SavedStatus(
    /** MediaStore Downloads URI (Android 10+) or FileProvider URI (Android 7–9). Used for every action. */
    val uri: Uri,
    /** Android 10+: the same item in the Images/Video collection, best for thumbnails. */
    val thumbUri: Uri?,
    val name: String,
    val mimeType: String,
    val size: Long,
    val dateModifiedMs: Long,
    /** Android 7–9 only. */
    val file: File?,
) {
    val isVideo: Boolean get() = mimeType.startsWith("video/")
    val cacheKey: String get() = "$uri|$name|$size|$dateModifiedMs"
}

data class MediaDetails(val width: Int, val height: Int, val durationMs: Long?)

sealed interface EditResult {
    data object Done : EditResult
    data object NameTaken : EditResult
    data object Failed : EditResult
    /** Android 10: file belongs to an earlier install; the user must confirm once. */
    class NeedsConsent(val intentSender: IntentSender) : EditResult
}

class BatchDeleteResult(
    val deleted: Int,
    val failed: Int,
    val needConsent: List<SavedStatus>,
    val consent: IntentSender?,
)

// ─────────────────────────────────────────────────────────────────────────────
// List / rename / delete / details
// ─────────────────────────────────────────────────────────────────────────────

class SavedStatusRepository(private val context: Context) {

    private val resolver = context.contentResolver

    fun list(): List<SavedStatus> = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) listWithMediaStore() else listWithFiles()
    } catch (e: Exception) {
        emptyList()
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun listWithMediaStore(): List<SavedStatus> {
        val collection = DownloadStore.collection()
        val images = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val videos = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED,
        )
        val out = ArrayList<SavedStatus>()
        resolver.query(
            collection,
            projection,
            "${MediaStore.MediaColumns.RELATIVE_PATH} = ?",
            arrayOf(DownloadStore.RELATIVE_DIR + "/"),
            "${MediaStore.MediaColumns.DATE_MODIFIED} DESC",
        )?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val name = c.getString(1) ?: continue
                val mime = c.getString(2) ?: StatusSources.mimeFor(name) ?: continue
                if (!mime.startsWith("image/") && !mime.startsWith("video/")) continue
                out += SavedStatus(
                    uri = ContentUris.withAppendedId(collection, id),
                    thumbUri = ContentUris.withAppendedId(if (mime.startsWith("video/")) videos else images, id),
                    name = name,
                    mimeType = mime,
                    size = c.getLong(3),
                    dateModifiedMs = c.getLong(4) * 1000,
                    file = null,
                )
            }
        }
        return out
    }

    private fun listWithFiles(): List<SavedStatus> {
        val files = DownloadStore.legacyDir().listFiles() ?: return emptyList()
        return files.filter { it.isFile }.mapNotNull { f ->
            val mime = StatusSources.mimeFor(f.name) ?: return@mapNotNull null
            SavedStatus(
                uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f),
                thumbUri = null,
                name = f.name,
                mimeType = mime,
                size = f.length(),
                dateModifiedMs = f.lastModified(),
                file = f,
            )
        }.sortedByDescending { it.dateModifiedMs }
    }

    /** [newBaseName] is the name without extension; the original extension is always kept. */
    fun rename(item: SavedStatus, newBaseName: String): EditResult {
        val ext = item.name.substringAfterLast('.', "")
        val newName = if (ext.isEmpty()) newBaseName else "$newBaseName.$ext"
        if (newName == item.name) return EditResult.Done
        if (list().any { it.name.equals(newName, ignoreCase = true) && it.uri != item.uri }) {
            return EditResult.NameTaken
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return try {
                val values = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, newName) }
                if (resolver.update(item.uri, values, null, null) > 0) {
                    rememberRename(item.name, newName)
                    EditResult.Done
                } else {
                    EditResult.Failed
                }
            } catch (e: SecurityException) {
                consentFor(e) ?: EditResult.Failed
            } catch (e: Exception) {
                EditResult.Failed
            }
        }

        val file = item.file ?: return EditResult.Failed
        val target = File(file.parentFile, newName)
        if (target.exists()) return EditResult.NameTaken
        if (!file.renameTo(target)) return EditResult.Failed
        removeLegacyIndexEntry(file)
        MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), arrayOf(item.mimeType), null)
        rememberRename(item.name, newName)
        return EditResult.Done
    }

    fun delete(item: SavedStatus): EditResult {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return try {
                if (resolver.delete(item.uri, null, null) > 0) {
                    forget(item.name)
                    EditResult.Done
                } else {
                    EditResult.Failed
                }
            } catch (e: SecurityException) {
                consentFor(e) ?: EditResult.Failed
            } catch (e: Exception) {
                EditResult.Failed
            }
        }

        val file = item.file ?: return EditResult.Failed
        if (file.exists() && !file.delete()) return EditResult.Failed
        removeLegacyIndexEntry(file)
        forget(item.name)
        return EditResult.Done
    }

    /**
     * Deletes several items. Items that need the user's OK (Android 10, files from an earlier
     * install) are returned in [BatchDeleteResult.needConsent] together with the first prompt.
     */
    fun deleteMany(items: List<SavedStatus>): BatchDeleteResult {
        var deleted = 0
        var failed = 0
        val needConsent = ArrayList<SavedStatus>()
        var consent: IntentSender? = null
        for (item in items) {
            when (val r = delete(item)) {
                EditResult.Done -> deleted++
                is EditResult.NeedsConsent -> {
                    needConsent += item
                    if (consent == null) consent = r.intentSender
                }
                else -> failed++
            }
        }
        return BatchDeleteResult(deleted, failed, needConsent, consent)
    }

    /** Resolution and (for videos) duration. Null if the file can't be read. */
    fun details(item: SavedStatus): MediaDetails? = try {
        if (item.isVideo) {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(context, item.uri)
                var w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                var h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                val rotation = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                if (rotation == 90 || rotation == 270) w = h.also { h = w }
                MediaDetails(w, h, r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull())
            } finally {
                r.release()
            }
        } else {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(item.uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            MediaDetails(opts.outWidth, opts.outHeight, null)
        }
    } catch (e: Exception) {
        null
    }

    private fun consentFor(e: SecurityException): EditResult? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && e is RecoverableSecurityException) {
            EditResult.NeedsConsent(e.userAction.actionIntent.intentSender)
        } else {
            null
        }

    /** Android 7–9: drop the gallery entry for a path that no longer exists. */
    @Suppress("DEPRECATION")
    private fun removeLegacyIndexEntry(file: File) {
        runCatching {
            resolver.delete(
                MediaStore.Files.getContentUri("external"),
                "${MediaStore.MediaColumns.DATA} = ?",
                arrayOf(file.absolutePath),
            )
        }
    }

    // A renamed status must still count as "already saved", otherwise the picker would offer
    // the original again. We remember current → original name.

    private fun rememberRename(oldName: String, newName: String) {
        val prefs = prefs(context)
        val original = prefs.getString(oldName, null) ?: oldName
        prefs.edit {
            remove(oldName)
            if (original != newName) putString(newName, original)
        }
    }

    private fun forget(name: String) = prefs(context).edit { remove(name) }

    companion object {
        private const val PREFS = "renamed_statuses"
        private val ILLEGAL_CHARS = Regex("""[/\\:*?"<>|]""")

        private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        /** Original WhatsApp names of saved statuses that the user has renamed. */
        fun renamedOriginals(context: Context, currentNames: Set<String>): Set<String> =
            prefs(context).all.filterKeys { it in currentNames }.values.filterIsInstance<String>().toSet()

        /** Error message for an invalid base name, or null if it's fine. */
        @StringRes
        fun nameError(baseName: String): Int? = when {
            baseName.isBlank() -> R.string.rename_error_empty
            baseName.startsWith(".") || ILLEGAL_CHARS.containsMatchIn(baseName) -> R.string.rename_error_invalid
            else -> null
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Thumbnails (small in-memory cache, no third-party image library)
// ─────────────────────────────────────────────────────────────────────────────

class ThumbnailLoader(private val context: Context) {

    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 1024 / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
    }

    fun cached(item: SavedStatus): Bitmap? = cache.get(item.cacheKey)

    suspend fun load(item: SavedStatus): Bitmap? {
        cache.get(item.cacheKey)?.let { return it }
        val bitmap = withContext(Dispatchers.IO) {
            try {
                decode(item)
            } catch (e: Exception) {
                null
            }
        } ?: return null
        cache.put(item.cacheKey, bitmap)
        return bitmap
    }

    private fun decode(item: SavedStatus): Bitmap? {
        val file = item.file
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val size = Size(THUMB_PX, THUMB_PX)
            // Saved: Images/Video entry first, then the Downloads URI. WhatsApp's folder: the document URI.
            for (uri in listOfNotNull(item.thumbUri, item.uri.takeIf { file == null })) {
                try {
                    return context.contentResolver.loadThumbnail(uri, size, null)
                } catch (e: Exception) {
                    // try the next source
                }
            }
            // Status documents often have no provider thumbnail (videos especially): decode it ourselves.
            if (file == null) return decodeUri(item)
        }
        file ?: return null
        return if (item.isVideo) {
            @Suppress("DEPRECATION")
            ThumbnailUtils.createVideoThumbnail(file.path, MediaStore.Images.Thumbnails.MINI_KIND)
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sampleFor(bounds) })
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun decodeUri(item: SavedStatus): Bitmap? {
        if (item.isVideo) {
            val retriever = MediaMetadataRetriever()
            return try {
                retriever.setDataSource(context, item.uri)
                retriever.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, THUMB_PX, THUMB_PX)
            } finally {
                runCatching { retriever.release() }
            }
        }
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(item.uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleFor(bounds) }
        return resolver.openInputStream(item.uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }

    /** Largest power-of-two downscale that keeps both sides at least [THUMB_PX]. */
    private fun sampleFor(bounds: BitmapFactory.Options): Int {
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= THUMB_PX && bounds.outHeight / (sample * 2) >= THUMB_PX) sample *= 2
        return sample
    }

    private companion object {
        const val THUMB_PX = 320
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Grid
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Thumbnail grid. Saved statuses: long-press starts selection mode. Picker ([pickerMode]): every
 * cell shows a tick box (tap it or long-press to select), and cells in [setSaved] show "Saved"
 * and can't be selected.
 */
class SavedStatusAdapter(
    private val thumbnails: ThumbnailLoader,
    private val scope: CoroutineScope,
    private val onClick: (SavedStatus) -> Unit,
    private val onLongClick: (SavedStatus) -> Unit,
    private val pickerMode: Boolean = false,
) : ListAdapter<SavedStatus, SavedStatusAdapter.Holder>(Diff) {

    class Holder(val binding: ItemSavedStatusBinding) : RecyclerView.ViewHolder(binding.root) {
        var job: Job? = null
    }

    private var selection: Set<Uri> = emptySet()
    private var saved: Set<Uri> = emptySet()

    /** Updates only the cells whose selected state changed (or all of them when the mode turns on/off). */
    fun setSelection(newSelection: Set<Uri>) {
        if (newSelection == selection) return
        val old = selection
        selection = newSelection
        val modeChanged = !pickerMode && old.isEmpty() != newSelection.isEmpty()
        currentList.forEachIndexed { i, item ->
            if (modeChanged || (item.uri in old) != (item.uri in newSelection)) notifyItemChanged(i, PAYLOAD_SELECTION)
        }
    }

    /** Picker: statuses already in Downloads/StatusSaver. */
    fun setSaved(newSaved: Set<Uri>) {
        if (newSaved == saved) return
        saved = newSaved
        notifyItemRangeChanged(0, itemCount, PAYLOAD_SELECTION)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemSavedStatusBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int, payloads: MutableList<Any>) {
        if (PAYLOAD_SELECTION in payloads) {
            bindSelection(holder, getItem(position), animate = true)
        } else {
            super.onBindViewHolder(holder, position, payloads)
        }
    }

    private fun bindSelection(holder: Holder, item: SavedStatus, animate: Boolean) {
        val b = holder.binding
        val context = b.root.context
        val isSaved = pickerMode && item.uri in saved
        val selectionMode = if (pickerMode) !isSaved else selection.isNotEmpty()
        val selected = item.uri in selection

        b.selectIcon.isVisible = selectionMode
        b.selectIcon.setImageResource(if (selected) R.drawable.ic_check_circle else R.drawable.ic_circle_outline)
        b.savedBadge.isVisible = isSaved
        b.thumb.imageAlpha = if (isSaved) SAVED_ALPHA else 255

        val scale = if (selected) SELECTED_SCALE else 1f
        if (animate) {
            b.thumb.animate().scaleX(scale).scaleY(scale).setDuration(120).start()
        } else {
            b.thumb.animate().cancel()
            b.thumb.scaleX = scale
            b.thumb.scaleY = scale
        }

        ViewCompat.setStateDescription(
            b.thumb,
            when {
                isSaved -> context.getString(R.string.state_already_saved)
                selectionMode -> context.getString(if (selected) R.string.state_selected else R.string.state_not_selected)
                else -> null
            },
        )
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = getItem(position)
        val b = holder.binding
        b.playBadge.isVisible = item.isVideo
        b.thumb.contentDescription = b.root.context.getString(
            if (item.isVideo) R.string.saved_item_video else R.string.saved_item_image, item.name
        )
        b.thumb.setOnClickListener { onClick(item) }
        b.thumb.setOnLongClickListener { onLongClick(item); true }
        // Picker: the tick box is its own 40dp button, so a tap on the picture can still open it.
        if (pickerMode) b.selectIcon.setOnClickListener { onLongClick(item) }
        // TalkBack announces "double-tap and hold to Select".
        ViewCompat.replaceAccessibilityAction(
            b.thumb,
            AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_LONG_CLICK,
            b.root.context.getString(R.string.a11y_select),
            null,
        )
        bindSelection(holder, item, animate = false)

        holder.job?.cancel()
        val cached = thumbnails.cached(item)
        if (cached != null) {
            b.thumb.setImageBitmap(cached)
        } else {
            b.thumb.setImageDrawable(null)
            holder.job = scope.launch { thumbnails.load(item)?.let(b.thumb::setImageBitmap) }
        }
    }

    override fun onViewRecycled(holder: Holder) {
        holder.job?.cancel()
    }

    private object Diff : DiffUtil.ItemCallback<SavedStatus>() {
        override fun areItemsTheSame(a: SavedStatus, b: SavedStatus) = a.uri == b.uri
        override fun areContentsTheSame(a: SavedStatus, b: SavedStatus) = a == b
    }

    private companion object {
        const val PAYLOAD_SELECTION = "selection"
        const val SELECTED_SCALE = 0.85f
        const val SAVED_ALPHA = 140 // of 255: already-saved statuses are dimmed in the picker
    }
}

/** Grid cell that is always as tall as it is wide. */
class SquareFrameLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, widthMeasureSpec)
    }
}
