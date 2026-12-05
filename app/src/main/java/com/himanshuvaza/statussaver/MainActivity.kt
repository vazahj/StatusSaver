package com.himanshuvaza.statussaver

import android.Manifest
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.recyclerview.widget.GridLayoutManager
import com.google.android.material.color.DynamicColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.himanshuvaza.statussaver.databinding.ActivityMainBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

// ─────────────────────────────────────────────────────────────────────────────
// Screen
// ─────────────────────────────────────────────────────────────────────────────

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var viewModel: StatusViewModel
    private lateinit var adapter: SavedStatusAdapter

    /** Back leaves selection mode instead of closing the app. */
    private val selectionBackCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = viewModel.clearSelection()
    }

    /** Share / Rename / Info / Delete, shared with the viewer. */
    private val actions = StatusActions(this, { binding.root }, { viewModel.refreshSaved() })

    /** The picker returns the statuses the user ticked; only those are saved. */
    private val pickerLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) viewModel.save(PickerActivity.chosenFrom(result.data))
        }

    /** Android 6–10: runtime storage permission. */
    private val legacyPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
            if (results.values.all { it }) {
                openPicker()
            } else {
                viewModel.showMessage(getString(R.string.permission_denied))
            }
        }

    /** Android 11+: one-time folder grant through the system picker (SAF). */
    private val folderPickerLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { treeUri ->
            when {
                treeUri == null ->
                    viewModel.showMessage(getString(R.string.folder_cancelled))

                !StatusSources.isUsefulTree(treeUri) ->
                    viewModel.showMessage(getString(R.string.folder_wrong))

                else -> {
                    try {
                        // Persist the grant so the picker never has to be shown again.
                        contentResolver.takePersistableUriPermission(
                            treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                        openPicker()
                    } catch (e: SecurityException) {
                        viewModel.showMessage(getString(R.string.folder_cancelled))
                    }
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        DynamicColors.applyToActivityIfAvailable(this) // Material You colours on Android 12+
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.padForSystemBars(top = true)
        binding.savedList.padForSystemBars(bottom = true, horizontal = false)

        viewModel = ViewModelProvider(this)[StatusViewModel::class.java]

        binding.downloadButton.setOnClickListener { onChooseClicked() }
        binding.aboutButton.setOnClickListener { startActivity(Intent(this, AboutActivity::class.java)) }

        adapter = SavedStatusAdapter(
            thumbnails = viewModel.thumbnails,
            scope = lifecycleScope,
            onClick = { item ->
                if (viewModel.selection.value.isNotEmpty()) viewModel.toggleSelection(item) else openViewer(item)
            },
            onLongClick = { item -> viewModel.toggleSelection(item) },
        )
        val columns = (resources.configuration.screenWidthDp / 120).coerceAtLeast(3)
        binding.savedList.layoutManager = GridLayoutManager(this, columns)
        binding.savedList.adapter = adapter

        binding.selectionClose.setOnClickListener { viewModel.clearSelection() }
        binding.selectionSelectAll.setOnClickListener { viewModel.selectAll() }
        binding.selectionShare.setOnClickListener { actions.share(viewModel.selectedItems()) }
        binding.selectionDelete.setOnClickListener { actions.confirmDelete(viewModel.selectedItems()) }
        onBackPressedDispatcher.addCallback(this, selectionBackCallback)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.state.collect(::render) }
                launch { viewModel.saved.collect(::renderSaved) }
                launch { viewModel.selection.collect(::renderSelection) }
            }
        }
    }

    private fun openViewer(item: SavedStatus) {
        startActivity(ViewerActivity.intent(this, item.uri))
    }

    private fun renderSelection(selection: Set<Uri>) {
        val active = selection.isNotEmpty()
        binding.selectionBar.isVisible = active
        binding.savedHeaderGroup.isVisible = !active
        binding.selectionCount.text = resources.getQuantityString(R.plurals.selection_count, selection.size, selection.size)
        adapter.setSelection(selection)
        selectionBackCallback.isEnabled = active
    }

    override fun onStart() {
        super.onStart()
        viewModel.refreshSaved() // picks up files changed in other apps (e.g. deleted in Photos)
    }

    private fun renderSaved(items: List<SavedStatus>) {
        adapter.submitList(items)
        binding.emptyText.isVisible = items.isEmpty()
        binding.savedHint.isVisible = items.isNotEmpty()
        binding.savedHeader.text = if (items.isEmpty()) {
            getString(R.string.saved_header_empty)
        } else {
            resources.getQuantityString(R.plurals.saved_header, items.size, items.size)
        }
    }

    private fun render(state: StatusViewModel.UiState) {
        binding.downloadButton.isEnabled = !state.busy
        binding.statusText.text = state.message
        binding.progress.visibility = if (state.busy) View.VISIBLE else View.INVISIBLE
        binding.progress.max = state.max.coerceAtLeast(1)
        binding.progress.setProgressCompat(state.progress, true)
    }

    /** Makes sure the status folder can be read, then lets the user pick what to save. */
    private fun onChooseClicked() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (StatusSources.hasFolderAccess(this)) openPicker() else explainAndPickFolder()
        } else {
            val missing = legacyPermissions().filter {
                ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
            }
            if (missing.isEmpty()) openPicker()
            else legacyPermissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun openPicker() {
        pickerLauncher.launch(Intent(this, PickerActivity::class.java))
    }

    private fun legacyPermissions(): List<String> = buildList {
        add(Manifest.permission.READ_EXTERNAL_STORAGE)
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }

    private fun explainAndPickFolder() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.folder_needed_title)
            .setMessage(R.string.folder_needed_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.folder_needed_continue) { _, _ ->
                try {
                    folderPickerLauncher.launch(StatusSources.pickerInitialUri())
                } catch (e: ActivityNotFoundException) {
                    viewModel.showMessage(getString(R.string.picker_unavailable))
                }
            }
            .show()
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// State + work (survives rotation; the copy is not interrupted)
// ─────────────────────────────────────────────────────────────────────────────

class StatusViewModel(app: Application) : AndroidViewModel(app) {

    data class UiState(
        val busy: Boolean = false,
        val message: String,
        val progress: Int = 0,
        val max: Int = 0,
    )

    private data class CopyResult(val saved: Int, val failed: Int)

    private val _state = MutableStateFlow(UiState(message = app.getString(R.string.ready)))
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var job: Job? = null

    private val repository = SavedStatusRepository(app)
    val thumbnails = ThumbnailLoader(app) // lives here so the cache survives rotation

    private val _saved = MutableStateFlow<List<SavedStatus>>(emptyList())
    val saved: StateFlow<List<SavedStatus>> = _saved.asStateFlow()

    /** URIs of selected saved statuses; empty = not in selection mode. Survives rotation. */
    private val _selection = MutableStateFlow<Set<Uri>>(emptySet())
    val selection: StateFlow<Set<Uri>> = _selection.asStateFlow()

    fun toggleSelection(item: SavedStatus) =
        _selection.update { if (item.uri in it) it - item.uri else it + item.uri }

    fun selectAll() {
        _selection.value = _saved.value.mapTo(HashSet()) { it.uri }
    }

    fun clearSelection() {
        _selection.value = emptySet()
    }

    fun selectedItems(): List<SavedStatus> = _saved.value.filter { it.uri in _selection.value }

    fun refreshSaved() {
        viewModelScope.launch {
            val items = withContext(Dispatchers.IO) { repository.list() }
            _saved.value = items
            // Drop selections for files that no longer exist (deleted here or in another app).
            val present = items.mapTo(HashSet()) { it.uri }
            _selection.update { sel -> sel.filterTo(HashSet()) { it in present } }
        }
    }

    fun showMessage(message: String) {
        _state.value = UiState(message = message)
    }

    /** Copies the statuses the user picked ([chosen] = their URIs in WhatsApp's folder). */
    fun save(chosen: Set<Uri>) {
        if (chosen.isEmpty() || job?.isActive == true) return
        val app = getApplication<Application>()
        job = viewModelScope.launch {
            _state.value = UiState(busy = true, message = app.getString(R.string.scanning))
            val result = withContext(Dispatchers.IO) { runCatching { copySelected(app, chosen) } }
            _state.value = UiState(message = result.fold(
                onSuccess = { summarize(app, it) },
                onFailure = { app.getString(R.string.error_generic, it.localizedMessage ?: it.javaClass.simpleName) },
            ))
            refreshSaved()
        }
    }

    private suspend fun copySelected(context: Context, chosen: Set<Uri>): CopyResult {
        // Look them up again: WhatsApp may have removed some since they were picked.
        val statuses = StatusSources.find(context).filter { it.uri in chosen }
        val missing = chosen.size - statuses.size

        val store = DownloadStore(context)
        val alreadySaved = store.existingNames()
        val toSave = statuses.filter { it.name !in alreadySaved }

        var saved = 0
        var failed = 0
        toSave.forEachIndexed { index, status ->
            currentCoroutineContext().ensureActive()
            _state.value = UiState(
                busy = true,
                message = context.getString(R.string.saving_progress, index + 1, toSave.size),
                progress = index,
                max = toSave.size,
            )
            when (store.save(status)) {
                DownloadStore.Outcome.SAVED -> saved++
                DownloadStore.Outcome.ALREADY_EXISTS -> Unit
                DownloadStore.Outcome.FAILED -> failed++
            }
        }
        return CopyResult(saved, failed + missing)
    }

    private fun summarize(context: Context, r: CopyResult): String {
        val res = context.resources
        val main = when {
            r.saved == 0 && r.failed == 0 -> context.getString(R.string.already_saved_result)
            else -> res.getQuantityString(R.plurals.saved_result, r.saved, r.saved)
        }
        return if (r.failed > 0) main + "\n" + res.getQuantityString(R.plurals.some_failed, r.failed, r.failed) else main
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Finding statuses
// ─────────────────────────────────────────────────────────────────────────────

/**
 * One status in WhatsApp's folder: a SAF document URI (Android 11+) or a file:// URI (Android 10
 * and below). The URI is stable between scans, so it identifies the status in the picker.
 */
class StatusFile(
    val name: String,
    val mimeType: String,
    val uri: Uri,
    val size: Long,
    val dateModifiedMs: Long,
    /** Android 10 and below only. */
    val file: File? = null,
) {
    /** As a grid / viewer item: thumbnails and the viewer are shared with saved statuses. */
    fun toItem() = SavedStatus(uri, thumbUri = null, name, mimeType, size, dateModifiedMs, file)
}

object StatusSources {

    private const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"
    private const val PRIMARY = "primary:"
    private const val STATUSES_DIR_NAME = ".Statuses"

    /**
     * Status folders, relative to the root of the phone's main shared storage. The "demo" build
     * (store screenshots) reads only its own demo folder instead.
     */
    private val STATUS_DIRS = BuildConfig.DEMO_STATUS_DIR.takeIf { it.isNotEmpty() }?.let(::listOf) ?: listOf(
        // Current location (WhatsApp 2.21+, required on Android 11+).
        "Android/media/com.whatsapp/WhatsApp/Media/.Statuses",
        "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/.Statuses",
        // Legacy location (older WhatsApp builds, Android 10 and below).
        "WhatsApp/Media/.Statuses",
        "WhatsApp Business/Media/.Statuses",
    )

    private val MIME_BY_EXTENSION = mapOf(
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "png" to "image/png",
        "webp" to "image/webp",
        "gif" to "image/gif",
        "mp4" to "video/mp4",
        "3gp" to "video/3gpp",
        "mkv" to "video/x-matroska",
        "webm" to "video/webm",
    )

    /** Images and videos only; skips .nomedia, audio statuses, temp files, etc. */
    fun mimeFor(fileName: String): String? =
        MIME_BY_EXTENSION[fileName.substringAfterLast('.', "").lowercase()]

    /** Picker opens at Android/media, which covers both WhatsApp and WhatsApp Business. */
    fun pickerInitialUri(): Uri =
        DocumentsContract.buildDocumentUri(EXTERNAL_STORAGE_AUTHORITY, PRIMARY + "Android/media")

    /** Every image/video status on the phone, newest first. */
    fun find(context: Context): List<StatusFile> {
        val found = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) findWithSaf(context) else findWithFiles()
        return found.sortedByDescending { it.dateModifiedMs }
    }

    // ---- Android 11+ (Storage Access Framework) --------------------------------

    fun hasFolderAccess(context: Context): Boolean =
        context.contentResolver.persistedUriPermissions.any { it.isReadPermission && isUsefulTree(it.uri) }

    /** True if the granted tree is (or contains) at least one status folder. */
    fun isUsefulTree(treeUri: Uri): Boolean = statusDocIdsIn(treeUri).isNotEmpty()

    private fun statusDocIdsIn(treeUri: Uri): List<String> {
        if (treeUri.authority != EXTERNAL_STORAGE_AUTHORITY) return emptyList()
        val treeId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
            ?: return emptyList()
        val ids = STATUS_DIRS.map { PRIMARY + it }.filter { isSameOrInside(it, treeId) }.toMutableList()
        // Also accept a ".Statuses" folder at an unexpected path (WhatsApp moves things around).
        if (treeId.endsWith("/$STATUSES_DIR_NAME") && treeId !in ids) ids += treeId
        return ids
    }

    private fun isSameOrInside(docId: String, treeId: String): Boolean {
        val prefix = if (treeId.endsWith(":") || treeId.endsWith("/")) treeId else "$treeId/"
        return docId == treeId || docId.startsWith(prefix)
    }

    private fun findWithSaf(context: Context): List<StatusFile> {
        val resolver = context.contentResolver
        val found = LinkedHashMap<String, StatusFile>() // keyed by file name → de-duplicated
        val trees = resolver.persistedUriPermissions.filter { it.isReadPermission }.map { it.uri }
        for (tree in trees) {
            for (dirId in statusDocIdsIn(tree)) {
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, dirId)
                val projection = arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                )
                try {
                    // One query per folder: much faster than DocumentFile.listFiles().
                    resolver.query(childrenUri, projection, null, null, null)?.use { c ->
                        while (c.moveToNext()) {
                            val docId = c.getString(0) ?: continue
                            val name = c.getString(1) ?: continue
                            if (c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) continue
                            val mime = mimeFor(name) ?: continue
                            val docUri = DocumentsContract.buildDocumentUriUsingTree(tree, docId)
                            found.putIfAbsent(name, StatusFile(name, mime, docUri, c.getLong(3), c.getLong(4)))
                        }
                    }
                } catch (e: Exception) {
                    // Folder doesn't exist (e.g. WhatsApp Business not installed) or grant was revoked.
                }
            }
        }
        return found.values.toList()
    }

    // ---- Android 10 and below (direct file access) ------------------------------

    @Suppress("DEPRECATION") // Fine below Android 11 with READ_EXTERNAL_STORAGE + requestLegacyExternalStorage.
    private fun findWithFiles(): List<StatusFile> {
        val root = Environment.getExternalStorageDirectory()
        val found = LinkedHashMap<String, StatusFile>()
        for (dir in STATUS_DIRS.map { File(root, it) }) {
            dir.listFiles()?.forEach { file ->
                val mime = mimeFor(file.name)
                if (file.isFile && mime != null) {
                    found.putIfAbsent(
                        file.name,
                        StatusFile(file.name, mime, Uri.fromFile(file), file.length(), file.lastModified(), file),
                    )
                }
            }
        }
        return found.values.toList()
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Saving to Downloads/StatusSaver
// ─────────────────────────────────────────────────────────────────────────────

class DownloadStore(private val context: Context) {

    enum class Outcome { SAVED, ALREADY_EXISTS, FAILED }

    private val resolver = context.contentResolver

    /** Names already present in Downloads/StatusSaver, so they can be skipped. */
    fun existingNames(): Set<String> {
        val names = HashSet<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) names += queryMediaStoreNames()
        // Below Android 11 we can also see the folder directly (covers files from a previous install).
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) legacyDir().list()?.let { names += it }
        // Statuses the user renamed in the app still count as saved under their original name.
        names += SavedStatusRepository.renamedOriginals(context, names)
        return names
    }

    fun save(status: StatusFile): Outcome =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) saveWithMediaStore(status) else saveWithFile(status)

    // ---- Android 10+ --------------------------------------------------------------

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun queryMediaStoreNames(): Set<String> {
        val names = HashSet<String>()
        try {
            resolver.query(
                collection(),
                arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
                "${MediaStore.MediaColumns.RELATIVE_PATH} = ?",
                arrayOf("$RELATIVE_DIR/"),
                null,
            )?.use { c -> while (c.moveToNext()) c.getString(0)?.let(names::add) }
        } catch (e: Exception) {
            // Worst case we copy again and the duplicate check in saveWithMediaStore catches it.
        }
        return names
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun saveWithMediaStore(status: StatusFile): Outcome {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, status.name)
            put(MediaStore.MediaColumns.MIME_TYPE, status.mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, RELATIVE_DIR)
            put(MediaStore.MediaColumns.IS_PENDING, 1) // hidden from other apps until fully written
        }
        val uri = try {
            resolver.insert(collection(), values)
        } catch (e: Exception) {
            null
        } ?: return Outcome.FAILED

        return try {
            val input = resolver.openInputStream(status.uri) ?: throw IOException("Cannot read ${status.name}")
            input.use { inp ->
                val out = resolver.openOutputStream(uri) ?: throw IOException("Cannot write ${status.name}")
                out.use { inp.copyTo(it, BUFFER_SIZE) }
            }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)

            // After a reinstall, older copies aren't visible to the query above, and MediaStore
            // silently renames the new file to "name (1).jpg". Treat that as "already saved".
            val finalName = resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
            if (finalName != null && finalName != status.name &&
                finalName.startsWith(status.name.substringBeforeLast('.') + " (")
            ) {
                resolver.delete(uri, null, null)
                Outcome.ALREADY_EXISTS
            } else {
                Outcome.SAVED
            }
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) } // never leave half-written files behind
            Outcome.FAILED
        }
    }

    // ---- Android 7–9 --------------------------------------------------------------

    private fun saveWithFile(status: StatusFile): Outcome {
        val dir = legacyDir()
        if (!dir.exists() && !dir.mkdirs()) return Outcome.FAILED
        val target = File(dir, status.name)
        if (target.exists()) return Outcome.ALREADY_EXISTS
        return try {
            val input = resolver.openInputStream(status.uri) ?: throw IOException("Cannot read ${status.name}")
            input.use { inp -> FileOutputStream(target).use { inp.copyTo(it, BUFFER_SIZE) } }
            // Make it show up in the gallery straight away.
            MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), arrayOf(status.mimeType), null)
            Outcome.SAVED
        } catch (e: Exception) {
            target.delete()
            Outcome.FAILED
        }
    }

    companion object {
        private const val FOLDER_NAME = "StatusSaver"
        val RELATIVE_DIR = "${Environment.DIRECTORY_DOWNLOADS}/$FOLDER_NAME" // "Download/StatusSaver"
        private const val BUFFER_SIZE = 64 * 1024

        @RequiresApi(Build.VERSION_CODES.Q)
        fun collection(): Uri = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

        /** Android 7–9 location of the saved files. */
        @Suppress("DEPRECATION")
        fun legacyDir(): File =
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), FOLDER_NAME)
    }
}
