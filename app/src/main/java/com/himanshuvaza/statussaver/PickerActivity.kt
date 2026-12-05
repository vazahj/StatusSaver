package com.himanshuvaza.statussaver

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.net.toUri
import androidx.core.view.isVisible
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.recyclerview.widget.GridLayoutManager
import com.google.android.material.color.DynamicColors
import com.himanshuvaza.statussaver.databinding.ActivityPickerBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ─────────────────────────────────────────────────────────────────────────────
// Screen: tick the WhatsApp statuses to save. Saving itself happens back in MainActivity.
// ─────────────────────────────────────────────────────────────────────────────

class PickerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPickerBinding
    private lateinit var viewModel: PickerViewModel
    private lateinit var adapter: SavedStatusAdapter

    /** The preview can tick, untick and save statuses too; it hands back the outcome. */
    private val viewerLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            ViewerActivity.previewResultFrom(result.data)?.let(viewModel::applyPreview)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        DynamicColors.applyToActivityIfAvailable(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityPickerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.padForSystemBars(top = true, bottom = true)

        viewModel = ViewModelProvider(this)[PickerViewModel::class.java]

        adapter = SavedStatusAdapter(
            thumbnails = viewModel.thumbnails,
            scope = lifecycleScope,
            onClick = { item -> viewerLauncher.launch(ViewerActivity.pickerIntent(this, item.uri, viewModel.selection.value)) },
            onLongClick = viewModel::toggle,
            pickerMode = true,
        )
        val columns = (resources.configuration.screenWidthDp / 120).coerceAtLeast(3)
        binding.grid.layoutManager = GridLayoutManager(this, columns)
        binding.grid.adapter = adapter

        binding.back.setOnClickListener { finish() }
        binding.selectAll.setOnClickListener { viewModel.toggleAll() }
        binding.saveButton.setOnClickListener {
            setResult(RESULT_OK, Intent().putUris(EXTRA_CHOSEN, viewModel.selection.value))
            finish()
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(viewModel.content, viewModel.selection, ::Pair).collect { (content, selection) ->
                    render(content, selection)
                }
            }
        }
    }

    private fun render(content: AvailableStatuses?, selection: Set<Uri>) {
        val items = content?.items.orEmpty()
        val selectable = content?.selectableCount() ?: 0

        binding.emptyText.isVisible = items.isEmpty()
        binding.emptyText.setText(if (content == null) R.string.scanning else R.string.no_statuses_found)

        binding.subtitle.text = when {
            content == null || items.isEmpty() -> null
            selection.isNotEmpty() -> resources.getQuantityString(R.plurals.selection_count, selection.size, selection.size)
            selectable == 0 -> getString(R.string.picker_all_saved)
            else -> getString(R.string.picker_hint)
        }
        binding.subtitle.isVisible = !binding.subtitle.text.isNullOrEmpty()

        val allSelected = selectable > 0 && selection.size == selectable
        binding.selectAll.isVisible = selectable > 0
        binding.selectAll.contentDescription =
            getString(if (allSelected) R.string.selection_clear else R.string.selection_select_all)

        binding.saveButton.isEnabled = selection.isNotEmpty()
        binding.saveButton.text = if (selection.isEmpty()) {
            getString(R.string.save_none)
        } else {
            resources.getQuantityString(R.plurals.save_selected, selection.size, selection.size)
        }

        adapter.setSaved(content?.saved.orEmpty())
        adapter.setSelection(selection)
        adapter.submitList(items)
    }

    companion object {
        private const val EXTRA_CHOSEN = "chosen"

        /** URIs (in WhatsApp's folder) of the statuses the user chose to save. */
        fun chosenFrom(data: Intent?): Set<Uri> = data?.getUris(EXTRA_CHOSEN).orEmpty()
    }
}

/** WhatsApp statuses on the phone, newest first; [saved] marks those already in Downloads/StatusSaver. */
class AvailableStatuses(val items: List<SavedStatus>, val saved: Set<Uri>) {

    fun selectableCount() = items.size - saved.size

    companion object {
        fun load(context: Context): AvailableStatuses {
            val found = StatusSources.find(context)
            val savedNames = DownloadStore(context).existingNames()
            return AvailableStatuses(
                items = found.map { it.toItem() },
                saved = found.filter { it.name in savedNames }.mapTo(HashSet()) { it.uri },
            )
        }
    }
}

class PickerViewModel(app: Application) : AndroidViewModel(app) {

    val thumbnails = ThumbnailLoader(app)

    /** null = still looking. */
    private val _content = MutableStateFlow<AvailableStatuses?>(null)
    val content: StateFlow<AvailableStatuses?> = _content.asStateFlow()

    /** Nothing is ticked at first: the user picks what to save. Survives rotation. */
    private val _selection = MutableStateFlow<Set<Uri>>(emptySet())
    val selection: StateFlow<Set<Uri>> = _selection.asStateFlow()

    init {
        viewModelScope.launch {
            _content.value = withContext(Dispatchers.IO) {
                runCatching { AvailableStatuses.load(app) }.getOrElse { AvailableStatuses(emptyList(), emptySet()) }
            }
        }
    }

    fun toggle(item: SavedStatus) {
        if (isSelectable(item.uri)) _selection.update { if (item.uri in it) it - item.uri else it + item.uri }
    }

    /** Select every status not saved yet; if they all are selected already, clear instead. */
    fun toggleAll() {
        val content = _content.value ?: return
        val selectable = content.items.mapNotNullTo(LinkedHashSet()) { it.uri.takeIf(::isSelectable) }
        _selection.value = if (_selection.value.containsAll(selectable)) emptySet() else selectable
    }

    /** From the preview: statuses it saved become "Saved"; only listed, unsaved ones stay ticked. */
    fun applyPreview(result: PreviewResult) {
        val content = _content.value
        if (content != null && result.saved.isNotEmpty()) {
            _content.value = AvailableStatuses(content.items, content.saved + result.saved)
        }
        _selection.value = result.selection.filterTo(LinkedHashSet(), ::isSelectable)
    }

    private fun isSelectable(uri: Uri): Boolean {
        val content = _content.value ?: return false
        return uri !in content.saved && content.items.any { it.uri == uri }
    }
}

// URI sets travel between screens as string lists (no Parcelable boilerplate needed).

internal fun Intent.putUris(key: String, uris: Collection<Uri>): Intent =
    putStringArrayListExtra(key, uris.mapTo(ArrayList()) { it.toString() })

internal fun Intent.getUris(key: String): Set<Uri>? =
    getStringArrayListExtra(key)?.mapTo(LinkedHashSet()) { it.toUri() }
