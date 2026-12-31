package mihon.desktop.app.reader

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.icerock.moko.resources.StringResource
import dev.zacsweers.metrox.viewmodel.assistedMetroViewModel
import eu.kanade.presentation.reader.ReaderContentOverlay
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.util.formattedMessage
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.ui.reader.ReaderViewModel
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.ui.reader.setting.ReadingMode
import eu.kanade.tachiyomi.util.system.openInBrowser
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.desktop.app.browser.EmbeddedBrowser
import mihon.desktop.app.main.ShortcutHelp
import mihon.desktop.app.platform.ExitHooks
import mihon.desktop.app.platform.FileDialogs
import mihon.desktop.app.platform.LocalWindowControls
import mihon.desktop.app.platform.ScreenKeeper
import mihon.desktop.app.reader.image.DecodeOptions
import mihon.desktop.app.reader.image.DecodedPageCache
import mihon.desktop.app.reader.viewer.LocalDecodeOptions
import mihon.desktop.app.reader.viewer.LocalViewerSettings
import mihon.desktop.app.reader.viewer.PagerViewer
import mihon.desktop.app.reader.viewer.ViewerController
import mihon.desktop.app.reader.viewer.ViewerSettings
import mihon.desktop.app.reader.viewer.WebtoonViewer
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Public
import mihon.icons.materialsymbols.rounded.Refresh
import mihon.icons.materialsymbols.roundedfilled.PlayArrow
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.EmptyScreenAction
import tachiyomi.presentation.core.screens.LoadingScreen
import tachiyomi.presentation.core.util.collectAsState
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.seconds

const val READER_TAG = "reader"

/** The reader takes the whole window (spec 2a §4, "Pantalla"): a screen pushed on top of everything else. */
class ReaderScreen(private val mangaId: Long, private val chapterId: Long) : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val viewModel = assistedMetroViewModel<ReaderViewModel, ReaderViewModel.Factory> { create(mangaId, chapterId) }

        BackHandler { navigator.pop() }
        DisposableEffect(viewModel) {
            val flush: suspend () -> Unit = { viewModel.flush() }
            ExitHooks.add(flush)
            onDispose {
                ExitHooks.remove(flush)
                viewModel.saveHistory()
            }
        }
        ReaderContent(viewModel, onClose = navigator::pop)
    }
}

@Composable
fun ReaderContent(viewModel: ReaderViewModel, onClose: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val preferences = viewModel.readerPreferences
    val window = LocalWindowControls.current
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    var controller by remember { mutableStateOf<ViewerController?>(null) }
    val mode = remember(state.manga) { viewModel.getMangaReadingMode() }
    val scale by preferences.imageScaleType.collectAsState()
    val background by preferences.readerTheme.collectAsState()
    val dualView by preferences.dualPageView.collectAsState()
    var shifted by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    // What a Ctrl key or Ctrl+wheel just changed, and when: shown for a moment over the page
    var notice by remember { mutableStateOf<Pair<String, Long>?>(null) }
    val autoScrollSpeed by preferences.webtoonAutoScrollSpeed.collectAsState()
    val ownPaddingPreference = remember(state.manga?.id) { preferences.webtoonSidePaddingFor(state.manga?.id ?: -1L) }
    val ownPadding by ownPaddingPreference.collectAsState()
    val keepScreenOn by preferences.keepScreenOn.collectAsState()
    // Made and cleared on the UI thread, which Windows ties the request to
    DisposableEffect(keepScreenOn) {
        if (keepScreenOn) ScreenKeeper.keepOn(true)
        onDispose { if (keepScreenOn) ScreenKeeper.keepOn(false) }
    }
    val customBrightness by preferences.customBrightness.collectAsState()
    val customBrightnessValue by preferences.customBrightnessValue.collectAsState()
    val colorFilter by preferences.colorFilter.collectAsState()
    val colorFilterValue by preferences.colorFilterValue.collectAsState()
    val colorFilterMode by preferences.colorFilterMode.collectAsState()
    val grayscale by preferences.grayscale.collectAsState()
    val invertedColors by preferences.invertedColors.collectAsState()
    val webtoon = mode.type == ReadingMode.ViewerType.Webtoon
    val cropPaged by preferences.cropBorders.collectAsState()
    val cropWebtoon by preferences.cropBordersWebtoon.collectAsState()
    val rotatePaged by preferences.dualPageRotateToFit.collectAsState()
    val rotatePagedInvert by preferences.dualPageRotateToFitInvert.collectAsState()
    val rotateWebtoon by preferences.dualPageRotateToFitWebtoon.collectAsState()
    val rotateWebtoonInvert by preferences.dualPageRotateToFitInvertWebtoon.collectAsState()
    val splitPaged by preferences.dualPageSplitPaged.collectAsState()
    val splitWebtoon by preferences.dualPageSplitWebtoon.collectAsState()
    val splitPagedInvert by preferences.dualPageInvertPaged.collectAsState()
    val splitWebtoonInvert by preferences.dualPageInvertWebtoon.collectAsState()
    val split = if (webtoon) splitWebtoon else splitPaged
    // Splitting wins over turning (spec 8c); the decoder turns only the pages that turn out wide
    val decodeOptions = DecodeOptions(
        crop = if (webtoon) cropWebtoon else cropPaged,
        rotateWide = !split && if (webtoon) rotateWebtoon else rotatePaged,
        rotateInvert = if (webtoon) rotateWebtoonInvert else rotatePagedInvert,
    )
    val cache = remember(decodeOptions) { DecodedPageCache() }
    DisposableEffect(cache) { onDispose(cache::close) }
    val showPageNumber by preferences.showPageNumber.collectAsState()
    val alwaysShowTransition by preferences.alwaysShowChapterTransition.collectAsState()
    val navigationMode by (if (webtoon) preferences.navigationModeWebtoon else preferences.navigationModePager)
        .collectAsState()
    val navigationInvert by (if (webtoon) preferences.webtoonNavInverted else preferences.pagerNavInverted)
        .collectAsState()
    val viewerSettings = ViewerSettings(TapNavigation(navigationMode, navigationInvert), alwaysShowTransition)
    val pageColorFilter = remember(grayscale, invertedColors) {
        readerColorMatrix(grayscale, invertedColors)?.let(ColorFilter::colorMatrix)
    }
    val latestAutoScrollSpeed by rememberUpdatedState(autoScrollSpeed)
    var autoScrollJob by remember { mutableStateOf<Job?>(null) }
    // The viewer's last turn, jump or scroll, which the automatic scrolling takes over from (End keeps retrying)
    var viewerJob by remember { mutableStateOf<Job?>(null) }
    var autoScrolling by remember { mutableStateOf(false) }
    val context = LocalContext.current
    // Asks the source, so once per chapter rather than on every recomposition
    val chapterUrl = remember(state.currentChapter, state.source, state.initError) { viewModel.getChapterUrl() }

    // The controls hide after 3 s without moving the mouse (spec 2a §4)
    var lastMouseMove by remember { mutableLongStateOf(0L) }
    LaunchedEffect(state.menuVisible, lastMouseMove) {
        if (state.menuVisible) {
            delay(3.seconds)
            viewModel.showMenus(false)
        }
    }

    fun showNotice(text: String) {
        notice = text to System.nanoTime()
    }

    fun adjust(action: ReaderAction) {
        val setting = when (action) {
            ReaderAction.ZoomIn, ReaderAction.ZoomOut -> WebtoonSetting.SidePadding
            ReaderAction.ScrollStepUp, ReaderAction.ScrollStepDown -> WebtoonSetting.ScrollStep
            else -> WebtoonSetting.AutoScrollSpeed
        }
        // Zooming in narrows the padding
        val up = action == ReaderAction.ZoomOut ||
            action == ReaderAction.ScrollStepUp ||
            action == ReaderAction.AutoScrollFaster
        // A manga with its own side padding keeps it to itself (spec 8e)
        val preference = if (setting == WebtoonSetting.SidePadding && ownPadding >= 0) {
            ownPaddingPreference
        } else {
            setting.preference(preferences)
        }
        val value = (preference.get() + (if (up) 1 else -1) * setting.step).coerceIn(setting.range)
        preference.set(value)
        showNotice("${context.stringResource(setting.title)}: $value ${setting.unit}")
    }

    fun zoom(action: ReaderAction) {
        scope.launch {
            val scale = controller?.zoom(action) ?: return@launch
            showNotice("${context.stringResource(MR.strings.desktop_zoom)}: ${(scale * 100).roundToInt()} %")
        }
    }

    fun stopAutoScroll() {
        autoScrollJob?.cancel()
        autoScrollJob = null
    }

    fun toggleAutoScroll() {
        if (autoScrolling) return stopAutoScroll()
        val viewer = controller ?: return
        viewerJob?.cancel()
        // Reading on: the controls go away rather than stopping it as soon as it starts
        viewModel.showMenus(false)
        autoScrollJob = scope.launch {
            autoScrolling = true
            try {
                viewer.autoScroll { latestAutoScrollSpeed / 100f }
            } finally {
                autoScrolling = false
            }
        }
    }

    fun perform(action: ReaderAction) {
        // Reading on by hand stops the scrolling by itself; changing a setting doesn't
        if (action !in KeepsAutoScroll) stopAutoScroll()
        when (action) {
            ReaderAction.ToggleMenu -> viewModel.showMenus(!state.menuVisible)
            ReaderAction.ToggleAutoScroll -> toggleAutoScroll()
            ReaderAction.ZoomIn, ReaderAction.ZoomOut, ReaderAction.ZoomReset ->
                if (mode.type == ReadingMode.ViewerType.Webtoon) adjust(action) else zoom(action)
            ReaderAction.ScrollStepUp, ReaderAction.ScrollStepDown,
            ReaderAction.AutoScrollFaster, ReaderAction.AutoScrollSlower,
            -> adjust(action)
            ReaderAction.NextChapter -> scope.launch { viewModel.loadNextChapter() }
            ReaderAction.PreviousChapter -> scope.launch { viewModel.loadPreviousChapter() }
            else -> viewerJob = scope.launch { controller?.perform(action) }
        }
    }

    // The controls, a dialog (quick settings, the keyboard help) or another viewer stop it too
    LaunchedEffect(state.menuVisible, ShortcutHelp.open) {
        if (state.menuVisible || ShortcutHelp.open) stopAutoScroll()
    }
    // The keyboard help shows this viewer's keys while the reader is open
    DisposableEffect(mode) {
        ShortcutHelp.readerViewer = mode.type
        onDispose {
            stopAutoScroll()
            ShortcutHelp.readerViewer = null
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(ReaderBackground.fromPreference(background).color())
            .testTag(READER_TAG)
            .onPointerEvent(PointerEventType.Move) { lastMouseMove = System.nanoTime() }
            // Before the webtoon list sees it, which would scroll
            .onPointerEvent(PointerEventType.Scroll, PointerEventPass.Initial) { event ->
                val delta = event.changes.first().scrollDelta.y
                if (event.keyboardModifiers.isCtrlPressed && mode.type == ReadingMode.ViewerType.Webtoon &&
                    delta != 0f
                ) {
                    adjust(if (delta < 0) ReaderAction.ZoomIn else ReaderAction.ZoomOut)
                    event.changes.forEach { it.consume() }
                }
            }
            // A clicked control would keep the focus, and the keys with it, until the controls hide and drop it
            .onPointerEvent(PointerEventType.Release) { focus.requestFocus() }
            .focusRequester(focus)
            .focusable()
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                val action =
                    readerActionFor(event.key, event.isShiftPressed, event.isCtrlPressed, event.isAltPressed, mode)
                        ?: return@onKeyEvent false
                perform(action)
                true
            },
    ) {
        // Grayscale and inverted colors on the pages only (spec 8b)
        CompositionLocalProvider(
            LocalPageColorFilter provides pageColorFilter,
            LocalDecodeOptions provides decodeOptions,
            LocalViewerSettings provides viewerSettings,
        ) {
            val chapters = state.viewerChapters
            when {
                state.initError != null -> {
                    val error = state.initError!!
                    val url = chapterUrl
                    EmptyScreen(
                        message = with(context) { error.formattedMessage },
                        actions = listOfNotNull(
                            EmptyScreenAction(MR.strings.action_retry, MaterialSymbols.Rounded.Refresh) {
                                viewModel.retryInit()
                            },
                            url?.let {
                                EmptyScreenAction(MR.strings.action_open_in_web_view, MaterialSymbols.Rounded.Public) {
                                    EmbeddedBrowser.open(context, it, (state.source as? HttpSource)?.headers)
                                }
                            },
                        ),
                    )
                }
                chapters == null -> LoadingScreen()
                // Not per chapter: the viewers go on from one chapter into the next (see viewerItems)
                else -> key(mode) {
                    if (mode.type == ReadingMode.ViewerType.Webtoon) {
                        val globalPadding by preferences.webtoonSidePadding.collectAsState()
                        val sidePadding = if (ownPadding >= 0) ownPadding else globalPadding
                        val scrollStep by preferences.webtoonScrollStep.collectAsState()
                        WebtoonViewer(
                            chapters = chapters,
                            gap = mode == ReadingMode.CONTINUOUS_VERTICAL,
                            sidePaddingPercent = sidePadding,
                            scrollStepPercent = scrollStep,
                            split = splitWebtoon,
                            splitInvert = splitWebtoonInvert,
                            cache = cache,
                            onPageSelected = viewModel::onPageSelected,
                            onReachedEnd = { scope.launch { viewModel.loadNextChapter(from = chapters.currChapter) } },
                            onReachedStart = {
                                scope.launch { viewModel.loadPreviousChapter(from = chapters.currChapter) }
                            },
                            onTap = ::perform,
                            onRetry = viewModel::retryPage,
                            onController = { controller = it },
                            jump = state.chapterJumps,
                            onSave = { page -> scope.launch { exportPage(context, state, page, copy = false) } },
                            onCopy = { page -> scope.launch { exportPage(context, state, page, copy = true) } },
                        )
                    } else {
                        PagerViewer(
                            chapters = chapters,
                            mode = mode,
                            dual = isDualPage(dualView),
                            shifted = shifted,
                            scale = ImageScale.fromPreference(scale),
                            split = splitPaged,
                            splitInvert = splitPagedInvert,
                            cache = cache,
                            onPageSelected = viewModel::onPageSelected,
                            onPastEnd = { forward ->
                                scope.launch {
                                    val from = chapters.currChapter
                                    if (forward) {
                                        viewModel.loadNextChapter(
                                            from,
                                        )
                                    } else {
                                        viewModel.loadPreviousChapter(from)
                                    }
                                }
                            },
                            onTap = ::perform,
                            onRetry = viewModel::retryPage,
                            onController = { controller = it },
                            jump = state.chapterJumps,
                            onSave = { page -> scope.launch { exportPage(context, state, page, copy = false) } },
                            onCopy = { page -> scope.launch { exportPage(context, state, page, copy = true) } },
                        )
                    }
                }
            }
        }
        ReaderContentOverlay(
            brightness = if (customBrightness) customBrightnessValue.coerceAtMost(0) else 0,
            color = colorFilterValue.takeIf { colorFilter },
            colorBlendMode = ReaderPreferences.ColorFilterMode.getOrNull(colorFilterMode)?.second,
        )
        ReaderControls(
            state = state,
            mode = mode,
            onBack = onClose,
            onToggleBookmark = viewModel::toggleChapterBookmark,
            onOpenInWebView = chapterUrl?.let { url ->
                { EmbeddedBrowser.open(context, url, (state.source as? HttpSource)?.headers) }
            },
            onOpenInBrowser = chapterUrl?.let { url -> { context.openInBrowser(url) } },
            onPreviousChapter = { scope.launch { viewModel.loadPreviousChapter() } },
            onNextChapter = { scope.launch { viewModel.loadNextChapter() } },
            onPageIndexChange = { index -> scope.launch { controller?.goToPage(index) } },
            onOpenSettings = { showSettings = true },
            isFullscreen = window?.isFullscreen,
            onToggleFullscreen = { window?.toggleFullscreen() },
            showPageNumber = showPageNumber,
        )
        if (autoScrolling) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.inverseSurface,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 80.dp, end = 16.dp).testTag(AUTOSCROLL_TAG),
            ) {
                Icon(
                    MaterialSymbols.RoundedFilled.PlayArrow,
                    contentDescription = stringResource(MR.strings.desktop_autoscroll),
                    tint = MaterialTheme.colorScheme.inverseOnSurface,
                    modifier = Modifier.padding(8.dp),
                )
            }
        }
        notice?.let { (text, at) ->
            LaunchedEffect(at) {
                delay(1.5.seconds)
                notice = null
            }
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.inverseSurface,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 80.dp),
            ) {
                Text(
                    text,
                    color = MaterialTheme.colorScheme.inverseOnSurface,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
        if (showSettings) {
            ReaderQuickSettings(
                preferences = preferences,
                mode = mode,
                shifted = shifted,
                onModeChange = viewModel::setMangaReadingMode,
                onShiftChange = { shifted = it },
                onDismissRequest = { showSettings = false },
                mangaId = state.manga?.id,
            )
        }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
}

private suspend fun exportPage(context: Context, state: ReaderViewModel.State, page: ReaderPage, copy: Boolean) {
    val open = page.stream
    if (open == null) {
        context.toast(MR.strings.desktop_missing_page)
        return
    }
    try {
        if (copy) {
            withContext(Dispatchers.IO) { PageActions.copyImage(open().use { it.readBytes() }) }
            context.toast(MR.strings.desktop_image_copied)
        } else {
            val extension = withContext(Dispatchers.IO) { PageActions.extensionOf(open().use { it.readNBytes(16) }) }
            val name = listOfNotNull(state.manga?.title, page.chapter.chapter.name, page.number.toString())
                .joinToString(" - ")
                .replace(Regex("""[\\/:*?"<>|]"""), "_")
            val file =
                FileDialogs.saveFile(context.stringResource(MR.strings.action_save), "$name.$extension") ?: return
            withContext(Dispatchers.IO) { PageActions.save(file, open) }
            context.toast(MR.strings.picture_saved)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: java.io.FileNotFoundException) {
        context.toast(MR.strings.desktop_missing_page)
    } catch (_: Exception) {
        context.toast(if (copy) MR.strings.desktop_copy_failed else MR.strings.desktop_save_failed)
    }
}

/** Mihon's dualPageView: never, always, or when the window is wider than tall. */
@Composable
private fun isDualPage(view: ReaderPreferences.DualPageView): Boolean = when (view) {
    ReaderPreferences.DualPageView.NEVER -> false
    ReaderPreferences.DualPageView.ALWAYS -> true
    ReaderPreferences.DualPageView.WIDE -> LocalWindowInfo.current.containerSize.let { it.width > it.height }
}

const val AUTOSCROLL_TAG = "autoscroll on"

private val KeepsAutoScroll = setOf(
    ReaderAction.ToggleAutoScroll,
    ReaderAction.AutoScrollFaster,
    ReaderAction.AutoScrollSlower,
    ReaderAction.ZoomIn,
    ReaderAction.ZoomOut,
    ReaderAction.ZoomReset,
    ReaderAction.ScrollStepUp,
    ReaderAction.ScrollStepDown,
)

/** The webtoon settings the reader's Ctrl keys change in place, with the note that says the new value. */
private enum class WebtoonSetting(val title: StringResource, val range: IntRange, val step: Int, val unit: String) {
    SidePadding(
        MR.strings.pref_webtoon_side_padding,
        ReaderPreferences.WEBTOON_PADDING_MIN..ReaderPreferences.WEBTOON_PADDING_MAX,
        ReaderPreferences.WEBTOON_KEY_STEP,
        "%",
    ),
    ScrollStep(
        MR.strings.desktop_webtoon_scroll_step,
        ReaderPreferences.WEBTOON_SCROLL_STEP_MIN..ReaderPreferences.WEBTOON_SCROLL_STEP_MAX,
        ReaderPreferences.WEBTOON_KEY_STEP,
        "%",
    ),
    AutoScrollSpeed(
        MR.strings.desktop_autoscroll,
        ReaderPreferences.WEBTOON_AUTOSCROLL_MIN..ReaderPreferences.WEBTOON_AUTOSCROLL_MAX,
        ReaderPreferences.WEBTOON_AUTOSCROLL_STEP,
        "%/s",
    ),
    ;

    fun preference(preferences: ReaderPreferences) = when (this) {
        SidePadding -> preferences.webtoonSidePadding
        ScrollStep -> preferences.webtoonScrollStep
        AutoScrollSpeed -> preferences.webtoonAutoScrollSpeed
    }
}
