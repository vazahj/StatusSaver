package com.himanshuvaza.statussaver

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.RectF
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.format.DateUtils
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.PopupMenu
import android.widget.SeekBar
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.content.IntentCompat
import androidx.core.os.BundleCompat
import androidx.core.os.bundleOf
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.color.DynamicColors
import com.google.android.material.snackbar.Snackbar
import com.himanshuvaza.statussaver.databinding.ActivityViewerBinding
import com.himanshuvaza.statussaver.databinding.PageImageBinding
import com.himanshuvaza.statussaver.databinding.PageVideoBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min

// ─────────────────────────────────────────────────────────────────────────────
// Screen: swipe through saved statuses full-screen
// ─────────────────────────────────────────────────────────────────────────────

class ViewerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityViewerBinding
    private lateinit var viewModel: ViewerViewModel
    private lateinit var pagerAdapter: ViewerPagerAdapter

    private val actions = StatusActions(this, { binding.root }, { viewModel.reload() })

    override fun onCreate(savedInstanceState: Bundle?) {
        DynamicColors.applyToActivityIfAvailable(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false) // draw behind status/navigation bars
        binding = ActivityViewerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        viewModel = ViewModelProvider(this)[ViewerViewModel::class.java]
        viewModel.start(IntentCompat.getParcelableExtra(intent, EXTRA_URI, Uri::class.java), intent.getUris(EXTRA_PICKER_SELECTION))

        pagerAdapter = ViewerPagerAdapter(this)
        binding.pager.adapter = pagerAdapter
        binding.pager.offscreenPageLimit = 1
        binding.pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) = renderTitle()
        })

        binding.back.setOnClickListener { finish() }
        binding.share.setOnClickListener { current()?.let { actions.share(listOf(it)) } }
        binding.delete.setOnClickListener { current()?.let { actions.confirmDelete(listOf(it)) } }
        binding.more.setOnClickListener { showMoreMenu() }
        binding.select.setOnClickListener { current()?.let(viewModel::toggleSelection) }
        binding.save.setOnClickListener { current()?.let(viewModel::save) }
        if (viewModel.pickerMode) {
            binding.share.isVisible = false
            binding.delete.isVisible = false
            binding.more.isVisible = false
        }

        // Keep the overlays clear of the system bars; "ignoring visibility" so nothing jumps
        // when the bars are hidden in full-screen mode.
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val bars = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.systemBars())
            val side = dp(4)
            binding.topBar.updatePadding(top = bars.top, left = bars.left + side, right = bars.right + side)
            viewModel.bottomInset.value = bars.bottom
            insets
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.items.collect(::renderItems) }
                launch { viewModel.chromeVisible.collect(::renderChrome) }
                if (viewModel.pickerMode) {
                    launch {
                        combine(viewModel.selection, viewModel.saved, viewModel.saving) { _, _, _ -> }
                            .collect { renderPickerState() }
                    }
                    launch {
                        viewModel.messages.collect { Snackbar.make(binding.root, it, Snackbar.LENGTH_SHORT).show() }
                    }
                }
            }
        }
    }

    /** Picker preview: the picker gets the selection and what was saved here back, however the viewer is closed. */
    private fun renderPickerState() {
        setResult(
            RESULT_OK,
            Intent()
                .putUris(EXTRA_PICKER_SELECTION, viewModel.selection.value)
                .putUris(EXTRA_PICKER_SAVED, viewModel.savedHere()),
        )
        renderTitle()
    }

    private fun current(): SavedStatus? = pagerAdapter.itemAt(binding.pager.currentItem)

    private fun renderItems(items: List<SavedStatus>?) {
        if (items == null) return // still loading
        if (items.isEmpty()) {
            finish() // last one was deleted
            return
        }
        val firstLoad = pagerAdapter.itemCount == 0
        val target = viewModel.currentUri // read before submit(): submitting can fire onPageSelected(0)
        pagerAdapter.submit(items)
        if (firstLoad) {
            binding.pager.setCurrentItem(items.indexOfFirst { it.uri == target }.coerceAtLeast(0), false)
        }
        renderTitle()
    }

    private fun renderTitle() {
        val item = current() ?: return
        viewModel.currentUri = item.uri
        binding.title.text = item.name
        val position = binding.pager.currentItem + 1
        val alreadySaved = viewModel.pickerMode && item.uri in viewModel.saved.value
        binding.counter.text = getString(
            if (alreadySaved) R.string.viewer_position_saved else R.string.viewer_position,
            position, pagerAdapter.itemCount,
        )
        if (viewModel.pickerMode) {
            val selected = item.uri in viewModel.selection.value
            val saving = item.uri in viewModel.saving.value
            binding.select.isVisible = !alreadySaved
            binding.select.isEnabled = !saving
            binding.select.setImageResource(if (selected) R.drawable.ic_check_circle else R.drawable.ic_circle_outline)
            binding.select.contentDescription = getString(if (selected) R.string.a11y_unselect else R.string.a11y_select)
            binding.save.isVisible = !alreadySaved
            binding.save.isEnabled = !saving
            binding.save.alpha = if (saving) 0.4f else 1f
        }
    }

    /** Tap toggles a clean, immersive view (top bar, video controls and system bars hidden). */
    private fun renderChrome(visible: Boolean) {
        val bar = binding.topBar
        bar.animate().cancel()
        if (visible) {
            bar.isVisible = true
            bar.animate().alpha(1f).setDuration(150).start()
        } else {
            bar.animate().alpha(0f).setDuration(150).withEndAction { bar.isVisible = false }.start()
        }
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (visible) {
            controller.show(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun showMoreMenu() {
        val item = current() ?: return
        PopupMenu(this, binding.more).apply {
            inflate(R.menu.viewer_more)
            setOnMenuItemClickListener { menuItem ->
                when (menuItem.itemId) {
                    R.id.menu_info -> actions.showInfo(item)
                    R.id.menu_rename -> actions.askRename(item, viewModel.items.value.orEmpty())
                    R.id.menu_open_with -> actions.openWith(item)
                }
                true
            }
        }.show()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val EXTRA_URI = "uri"
        private const val EXTRA_PICKER_SELECTION = "picker_selection"
        private const val EXTRA_PICKER_SAVED = "picker_saved"

        /** Saved statuses, with Share / Delete / Info / Rename / Open with. */
        fun intent(context: Context, startAt: Uri): Intent =
            Intent(context, ViewerActivity::class.java).putExtra(EXTRA_URI, startAt)

        /** Preview of the statuses in WhatsApp's folder, with Tick and Save buttons. */
        fun pickerIntent(context: Context, startAt: Uri, selection: Set<Uri>): Intent =
            intent(context, startAt).putUris(EXTRA_PICKER_SELECTION, selection)

        fun previewResultFrom(data: Intent?): PreviewResult? {
            val selection = data?.getUris(EXTRA_PICKER_SELECTION) ?: return null
            return PreviewResult(selection, data.getUris(EXTRA_PICKER_SAVED).orEmpty())
        }
    }
}

/** What the picker's preview hands back: the (changed) selection and the statuses it saved itself. */
class PreviewResult(val selection: Set<Uri>, val saved: Set<Uri>)

class ViewerViewModel(app: Application) : AndroidViewModel(app) {

    private val repository = SavedStatusRepository(app)

    /** null = still loading. Same order as the grid (newest first). */
    private val _items = MutableStateFlow<List<SavedStatus>?>(null)
    val items: StateFlow<List<SavedStatus>?> = _items.asStateFlow()

    val chromeVisible = MutableStateFlow(true)
    val bottomInset = MutableStateFlow(0)

    /** The status on screen; kept here so rotation returns to the same one. */
    var currentUri: Uri? = null

    /** Previewing WhatsApp's statuses for the picker instead of browsing saved ones. */
    var pickerMode = false
        private set

    /** Picker mode: ticked statuses. */
    private val _selection = MutableStateFlow<Set<Uri>>(emptySet())
    val selection: StateFlow<Set<Uri>> = _selection.asStateFlow()

    /** Picker mode: statuses in Downloads/StatusSaver (can't be ticked or saved again). */
    private val _saved = MutableStateFlow<Set<Uri>>(emptySet())
    val saved: StateFlow<Set<Uri>> = _saved.asStateFlow()
    private var savedBefore: Set<Uri> = emptySet()

    /** Picker mode: statuses being copied by the Save button right now. */
    private val _saving = MutableStateFlow<Set<Uri>>(emptySet())
    val saving: StateFlow<Set<Uri>> = _saving.asStateFlow()

    /** One-off messages (Saved / failed); buffered so a rotation doesn't lose them. */
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    private var started = false

    /** [pickerSelection] non-null = picker mode, starting with that selection. */
    fun start(startAt: Uri?, pickerSelection: Set<Uri>?) {
        if (started) return
        started = true
        currentUri = startAt
        if (pickerSelection != null) {
            pickerMode = true
            _selection.value = pickerSelection
        }
        reload()
    }

    fun reload() {
        val app = getApplication<Application>()
        viewModelScope.launch {
            if (pickerMode) {
                val available = withContext(Dispatchers.IO) {
                    runCatching { AvailableStatuses.load(app) }.getOrElse { AvailableStatuses(emptyList(), emptySet()) }
                }
                savedBefore = available.saved
                _saved.value = available.saved
                _items.value = available.items
            } else {
                _items.value = withContext(Dispatchers.IO) { repository.list() }
            }
        }
    }

    fun toggleSelection(item: SavedStatus) {
        if (!pickerMode || item.uri in _saved.value || item.uri in _saving.value) return
        _selection.update { if (item.uri in it) it - item.uri else it + item.uri }
    }

    /** Picker mode: copies this one status to Downloads/StatusSaver straight away. */
    fun save(item: SavedStatus) {
        if (!pickerMode || item.uri in _saved.value || item.uri in _saving.value) return
        val app = getApplication<Application>()
        _saving.update { it + item.uri }
        viewModelScope.launch {
            val status = StatusFile(item.name, item.mimeType, item.uri, item.size, item.dateModifiedMs, item.file)
            val outcome = withContext(Dispatchers.IO) {
                runCatching { DownloadStore(app).save(status) }.getOrDefault(DownloadStore.Outcome.FAILED)
            }
            if (outcome != DownloadStore.Outcome.FAILED) {
                _selection.update { it - item.uri }
                _saved.update { it + item.uri }
            }
            _saving.update { it - item.uri }
            _messages.send(
                app.getString(
                    when (outcome) {
                        DownloadStore.Outcome.SAVED -> R.string.preview_saved
                        DownloadStore.Outcome.ALREADY_EXISTS -> R.string.state_already_saved
                        DownloadStore.Outcome.FAILED -> R.string.preview_save_failed
                    }
                )
            )
        }
    }

    /** Statuses saved with the Save button during this preview. */
    fun savedHere(): Set<Uri> = _saved.value - savedBefore

    fun toggleChrome() {
        chromeVisible.value = !chromeVisible.value
    }
}

class ViewerPagerAdapter(activity: FragmentActivity) : FragmentStateAdapter(activity) {

    private var items: List<SavedStatus> = emptyList()

    @SuppressLint("NotifyDataSetChanged") // stable ids below let ViewPager2 keep the right pages
    fun submit(newItems: List<SavedStatus>) {
        items = newItems
        notifyDataSetChanged()
    }

    fun itemAt(position: Int): SavedStatus? = items.getOrNull(position)

    override fun getItemCount() = items.size
    override fun getItemId(position: Int) = idOf(items[position])
    override fun containsItem(itemId: Long) = items.any { idOf(it) == itemId }

    override fun createFragment(position: Int): Fragment {
        val item = items[position]
        return (if (item.isVideo) VideoPageFragment() else ImagePageFragment()).apply {
            arguments = bundleOf(ARG_URI to item.uri, ARG_NAME to item.name)
        }
    }

    private fun idOf(item: SavedStatus) = item.uri.toString().hashCode().toLong()
}

private const val ARG_URI = "uri"
private const val ARG_NAME = "name"

private fun Fragment.argUri(): Uri = BundleCompat.getParcelable(requireArguments(), ARG_URI, Uri::class.java)!!
private fun Fragment.argName(): String = requireArguments().getString(ARG_NAME).orEmpty()
private fun Fragment.viewerViewModel() = ViewModelProvider(requireActivity())[ViewerViewModel::class.java]

// ─────────────────────────────────────────────────────────────────────────────
// Image page: pinch / double-tap zoom
// ─────────────────────────────────────────────────────────────────────────────

class ImagePageFragment : Fragment(R.layout.page_image) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val b = PageImageBinding.bind(view)
        val vm = viewerViewModel()
        val uri = argUri()
        b.image.contentDescription = argName()
        b.image.onSingleTap = { vm.toggleChrome() }

        val context = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val bitmap = withContext(Dispatchers.IO) { runCatching { decodeForScreen(context, uri) }.getOrNull() }
            b.loading.isVisible = false
            if (bitmap != null) b.image.setImageBitmap(bitmap) else b.error.isVisible = true
        }
    }

    /** Decodes at up to ~1.5× screen size: sharp when zoomed, without running out of memory. */
    private fun decodeForScreen(context: Context, uri: Uri): Bitmap? {
        val dm = context.resources.displayMetrics
        val target = (max(dm.widthPixels, dm.heightPixels) * 1.5f).toInt().coerceAtMost(3000)
        fun sampleFor(longest: Int): Int {
            var sample = 1
            while (longest / (sample * 2) >= target) sample *= 2
            return sample
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // ImageDecoder also applies EXIF rotation.
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.setTargetSampleSize(sampleFor(max(info.size.width, info.size.height)))
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val longest = max(bounds.outWidth, bounds.outHeight)
        if (longest <= 0) return null
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleFor(longest) }
        return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }
}

/** ImageView with pinch-zoom, double-tap zoom and panning. While zoomed, swipes pan instead of changing page. */
class ZoomImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : AppCompatImageView(context, attrs) {

    var onSingleTap: (() -> Unit)? = null

    private val drawMatrix = Matrix()
    private val values = FloatArray(9)
    private val bounds = RectF()
    private var fitScale = 1f

    private val currentScale: Float
        get() {
            drawMatrix.getValues(values)
            return values[Matrix.MSCALE_X]
        }

    private val isZoomed: Boolean get() = currentScale > fitScale * 1.01f

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            zoomTo(currentScale * detector.scaleFactor, detector.focusX, detector.focusY)
            return true
        }
    })

    private val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            performClick()
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (isZoomed) resetZoom() else zoomTo(fitScale * DOUBLE_TAP_ZOOM, e.x, e.y)
            return true
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
            if (!isZoomed) return false
            drawMatrix.postTranslate(-distanceX, -distanceY)
            applyMatrix()
            return true
        }
    })

    init {
        scaleType = ScaleType.MATRIX
        isClickable = true // so TalkBack's double-tap also toggles the controls
    }

    override fun setImageBitmap(bm: Bitmap?) {
        super.setImageBitmap(bm)
        resetZoom()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        resetZoom()
    }

    override fun performClick(): Boolean {
        super.performClick()
        onSingleTap?.invoke()
        return true
    }

    @SuppressLint("ClickableViewAccessibility") // taps go through performClick() above
    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        gestureDetector.onTouchEvent(event)
        // Keep the pager from stealing the gesture while zoomed or pinching.
        parent?.requestDisallowInterceptTouchEvent(isZoomed || scaleDetector.isInProgress || event.pointerCount > 1)
        return true
    }

    /** Fit the whole image, centred. */
    private fun resetZoom() {
        val d = drawable ?: return
        val vw = width.toFloat()
        val vh = height.toFloat()
        val dw = d.intrinsicWidth.toFloat()
        val dh = d.intrinsicHeight.toFloat()
        if (vw <= 0f || vh <= 0f || dw <= 0f || dh <= 0f) return
        fitScale = min(vw / dw, vh / dh)
        drawMatrix.reset()
        drawMatrix.postScale(fitScale, fitScale)
        drawMatrix.postTranslate((vw - dw * fitScale) / 2f, (vh - dh * fitScale) / 2f)
        imageMatrix = drawMatrix
    }

    private fun zoomTo(target: Float, focusX: Float, focusY: Float) {
        val clamped = target.coerceIn(fitScale, fitScale * MAX_ZOOM)
        val factor = clamped / currentScale
        drawMatrix.postScale(factor, factor, focusX, focusY)
        applyMatrix()
    }

    /** Keeps the image centred when smaller than the view and its edges inside the view when larger. */
    private fun applyMatrix() {
        val d = drawable ?: return
        bounds.set(0f, 0f, d.intrinsicWidth.toFloat(), d.intrinsicHeight.toFloat())
        drawMatrix.mapRect(bounds)
        val vw = width.toFloat()
        val vh = height.toFloat()
        val dx = when {
            bounds.width() <= vw -> (vw - bounds.width()) / 2f - bounds.left
            bounds.left > 0f -> -bounds.left
            bounds.right < vw -> vw - bounds.right
            else -> 0f
        }
        val dy = when {
            bounds.height() <= vh -> (vh - bounds.height()) / 2f - bounds.top
            bounds.top > 0f -> -bounds.top
            bounds.bottom < vh -> vh - bounds.bottom
            else -> 0f
        }
        drawMatrix.postTranslate(dx, dy)
        imageMatrix = drawMatrix
    }

    private companion object {
        const val MAX_ZOOM = 5f
        const val DOUBLE_TAP_ZOOM = 2.5f
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Video page: plays when on screen, pauses when swiped away
// ─────────────────────────────────────────────────────────────────────────────

class VideoPageFragment : Fragment(R.layout.page_video) {

    private var binding: PageVideoBinding? = null
    private var prepared = false
    private var completed = false
    private var userSeeking = false
    private var startPosition = 0

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val b = PageVideoBinding.bind(view)
        binding = b
        val vm = viewerViewModel()
        val uri = argUri()
        prepared = false
        completed = false
        startPosition = savedInstanceState?.getInt(KEY_POSITION) ?: 0

        b.root.setOnClickListener { vm.toggleChrome() }
        b.playPause.setOnClickListener { if (b.video.isPlaying) pause() else play() }

        b.video.setOnPreparedListener {
            prepared = true
            b.seek.max = b.video.duration
            b.duration.text = formatTime(b.video.duration)
            if (startPosition > 0) {
                b.video.seekTo(startPosition)
                startPosition = 0
            }
            // FragmentStateAdapter only RESUMEs the page that is on screen.
            if (isResumed) play() else renderButtons()
        }
        b.video.setOnInfoListener { _, what, _ ->
            if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) b.poster.isVisible = false
            false
        }
        b.video.setOnCompletionListener {
            completed = true
            vm.chromeVisible.value = true
            renderButtons()
        }
        b.video.setOnErrorListener { _, _, _ ->
            b.error.isVisible = true
            b.poster.isVisible = false
            b.playPause.isVisible = false
            true
        }
        b.video.setVideoURI(uri)

        b.seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) b.position.text = formatTime(progress)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar) {
                userSeeking = true
            }

            override fun onStopTrackingTouch(seekBar: SeekBar) {
                userSeeking = false
                completed = false
                b.video.seekTo(seekBar.progress)
            }
        })

        // Show the first frame straight away instead of a black screen.
        val context = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val frame = withContext(Dispatchers.IO) { firstFrame(context, uri) }
            if (b.poster.isVisible) b.poster.setImageBitmap(frame)
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { vm.chromeVisible.collect { renderButtons() } }
                launch { vm.bottomInset.collect { b.controls.updatePadding(bottom = it + dp(12)) } }
                launch {
                    while (true) {
                        if (prepared && !userSeeking) {
                            val pos = b.video.currentPosition
                            b.seek.progress = pos
                            b.position.text = formatTime(pos)
                        }
                        delay(250)
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (prepared) play() // swiped back to this page
    }

    override fun onPause() {
        super.onPause()
        binding?.video?.let { if (it.isPlaying) it.pause() }
        renderButtons()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        binding?.let { outState.putInt(KEY_POSITION, it.video.currentPosition) }
    }

    override fun onDestroyView() {
        binding?.video?.stopPlayback()
        binding = null
        super.onDestroyView()
    }

    private fun play() {
        val b = binding ?: return
        if (completed) {
            b.video.seekTo(0)
            completed = false
        }
        b.video.start()
        renderButtons()
    }

    private fun pause() {
        binding?.video?.pause()
        renderButtons()
    }

    /** Controls follow the viewer's show/hide; the play button always shows while paused. */
    private fun renderButtons() {
        val b = binding ?: return
        val chrome = viewerViewModel().chromeVisible.value
        val playing = b.video.isPlaying
        b.controls.isVisible = chrome && !b.error.isVisible
        b.playPause.isVisible = (chrome || !playing) && !b.error.isVisible
        b.playPause.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        b.playPause.contentDescription = getString(if (playing) R.string.viewer_pause else R.string.viewer_play)
    }

    private fun firstFrame(context: Context, uri: Uri): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } catch (e: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun formatTime(ms: Int) = DateUtils.formatElapsedTime(ms / 1000L)

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val KEY_POSITION = "position"
    }
}
