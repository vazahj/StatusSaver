package com.kinkeep.whatsappstatussaver

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.content.IntentSender
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.text.bold
import androidx.core.text.buildSpannedString
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.kinkeep.whatsappstatussaver.databinding.DialogRenameBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/**
 * Share / Open with / Rename / Info / Delete for saved statuses, shared by the grid and the viewer.
 *
 * Create it as a property of the activity (it registers an activity-result launcher, which
 * must happen before the activity starts). [onChanged] is called after files were renamed or deleted.
 */
class StatusActions(
    private val activity: AppCompatActivity,
    private val snackbarAnchor: () -> View,
    private val onChanged: () -> Unit,
) {
    // Lazy: this object is built while the activity is being constructed, before it has a context.
    private val repository by lazy { SavedStatusRepository(activity.applicationContext) }

    /** Android 10: rename/delete of a file from an earlier install needs a one-time user OK. */
    private var afterConsent: (() -> Unit)? = null
    private val consentLauncher =
        activity.registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            val action = afterConsent
            afterConsent = null
            if (result.resultCode == Activity.RESULT_OK) action?.invoke()
        }

    fun openWith(item: SavedStatus) {
        val view = Intent(Intent.ACTION_VIEW)
            .setDataAndType(item.uri, item.mimeType)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            activity.startActivity(Intent.createChooser(view, activity.getString(R.string.action_open_with)))
        } catch (e: ActivityNotFoundException) {
            snack(activity.getString(R.string.no_app_to_open))
        }
    }

    fun share(items: List<SavedStatus>) {
        if (items.isEmpty()) return
        val uris = ArrayList(items.map { it.uri })
        val send = if (items.size == 1) {
            Intent(Intent.ACTION_SEND)
                .setType(items.first().mimeType)
                .putExtra(Intent.EXTRA_STREAM, uris.first())
        } else {
            val type = when {
                items.none { it.isVideo } -> "image/*"
                items.all { it.isVideo } -> "video/*"
                else -> "*/*"
            }
            Intent(Intent.ACTION_SEND_MULTIPLE)
                .setType(type)
                .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        }
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // ClipData carries the read grant for every file through the chooser.
        send.clipData = ClipData.newRawUri(items.first().name, uris.first()).apply {
            uris.drop(1).forEach { addItem(ClipData.Item(it)) }
        }
        activity.startActivity(Intent.createChooser(send, activity.getString(R.string.share_chooser_title)))
    }

    /** [current] is the full list, used to reject a name that is already taken. */
    fun askRename(item: SavedStatus, current: List<SavedStatus>) {
        val form = DialogRenameBinding.inflate(activity.layoutInflater)
        val ext = item.name.substringAfterLast('.', "")
        val base = if (ext.isEmpty()) item.name else item.name.substringBeforeLast('.')
        form.nameLayout.suffixText = if (ext.isEmpty()) null else ".$ext"
        form.nameInput.setText(base)
        form.nameInput.selectAll()
        form.nameInput.doAfterTextChanged { form.nameLayout.error = null }

        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.rename_title)
            .setView(form.root)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.rename_save, null) // click handled below so errors keep it open
            .create()

        fun submit() {
            val newBase = form.nameInput.text?.toString()?.trim().orEmpty()
            val newName = if (ext.isEmpty()) newBase else "$newBase.$ext"
            val error = SavedStatusRepository.nameError(newBase)
                ?: R.string.rename_error_taken.takeIf {
                    current.any { it.uri != item.uri && it.name.equals(newName, ignoreCase = true) }
                }
            if (error != null) {
                form.nameLayout.error = activity.getString(error)
            } else {
                dialog.dismiss()
                performRename(item, newBase)
            }
        }

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { submit() }
            form.nameInput.setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_DONE) { submit(); true } else false
            }
            form.nameInput.requestFocus()
        }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        dialog.show()
    }

    private fun performRename(item: SavedStatus, newBase: String) {
        activity.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { repository.rename(item, newBase) }
            onChanged()
            when (result) {
                EditResult.Done -> snack(R.string.renamed)
                EditResult.NameTaken -> snack(R.string.rename_error_taken)
                EditResult.Failed -> snack(R.string.action_failed)
                is EditResult.NeedsConsent -> askConsent(result.intentSender) { performRename(item, newBase) }
            }
        }
    }

    fun confirmDelete(items: List<SavedStatus>) {
        if (items.isEmpty()) return
        val res = activity.resources
        val builder = MaterialAlertDialogBuilder(activity)
        if (items.size == 1) {
            builder.setTitle(R.string.delete_title).setMessage(R.string.delete_message)
        } else {
            builder.setTitle(res.getQuantityString(R.plurals.delete_many_title, items.size, items.size))
                .setMessage(R.string.delete_many_message)
        }
        builder.setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.action_delete) { _, _ -> performDelete(items) }
            .show()
    }

    private fun performDelete(items: List<SavedStatus>) {
        activity.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { repository.deleteMany(items) }
            onChanged()

            val res = activity.resources
            val single = items.size == 1
            val parts = buildList {
                if (result.deleted > 0) {
                    add(if (single) activity.getString(R.string.deleted)
                        else res.getQuantityString(R.plurals.deleted_many, result.deleted, result.deleted))
                }
                if (result.failed > 0) {
                    add(if (single) activity.getString(R.string.action_failed)
                        else res.getQuantityString(R.plurals.delete_failed, result.failed, result.failed))
                }
            }
            if (parts.isNotEmpty()) snack(parts.joinToString(" · "))

            // Android 10 only: files from an earlier install need an OK each; continue with the rest.
            result.consent?.let { sender -> askConsent(sender) { performDelete(result.needConsent) } }
        }
    }

    fun showInfo(item: SavedStatus) {
        activity.lifecycleScope.launch {
            val details = withContext(Dispatchers.IO) { repository.details(item) }
            val rows = buildList {
                add(R.string.info_name to item.name)
                add(
                    R.string.info_type to activity.getString(
                        if (item.isVideo) R.string.info_type_video else R.string.info_type_image, item.mimeType
                    )
                )
                add(R.string.info_size to Formatter.formatFileSize(activity, item.size))
                if (details != null && details.width > 0 && details.height > 0) {
                    add(R.string.info_resolution to "${details.width} × ${details.height}")
                }
                details?.durationMs?.let { add(R.string.info_duration to DateUtils.formatElapsedTime(it / 1000)) }
                if (item.dateModifiedMs > 0) {
                    add(
                        R.string.info_saved_on to DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                            .format(Date(item.dateModifiedMs))
                    )
                }
                add(R.string.info_location to activity.getString(R.string.info_location_value))
            }
            val text = buildSpannedString {
                rows.forEachIndexed { i, (label, value) ->
                    if (i > 0) append("\n\n")
                    bold { append(activity.getString(label)) }
                    append("\n").append(value)
                }
            }
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.info_title)
                .setMessage(text)
                .setPositiveButton(R.string.info_ok, null)
                .show()
        }
    }

    private fun askConsent(sender: IntentSender, then: () -> Unit) {
        afterConsent = then
        consentLauncher.launch(IntentSenderRequest.Builder(sender).build())
    }

    private fun snack(@StringRes message: Int) = snack(activity.getString(message))

    private fun snack(message: String) {
        Snackbar.make(snackbarAnchor(), message, Snackbar.LENGTH_SHORT).show()
    }
}
