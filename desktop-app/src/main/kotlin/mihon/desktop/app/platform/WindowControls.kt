package mihon.desktop.app.platform

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import java.awt.Frame

/** The whole app's fullscreen (F11, the rail's button and the reader's). */
class WindowControls(
    private val state: WindowState,
    initialFloatingPosition: WindowPosition = state.position,
    initialFloatingSize: DpSize = state.size,
) {
    /** The app's window, once it shows; without one (tests) fullscreen is only this flag. */
    var window: Frame? = null

    private var saved: BorderlessFullscreen.Saved? = null
    private var placementBefore = state.placement
    private var lastFloatingPosition = initialFloatingPosition
    private var lastFloatingSize = initialFloatingSize

    var isFullscreen: Boolean by mutableStateOf(false)
        private set

    /** Tracks the last non-maximized, non-fullscreen bounds so un-maximizing restores a sensible floating window. */
    fun rememberFloatingBounds() {
        if (!isFullscreen && state.placement == WindowPlacement.Floating) {
            lastFloatingPosition = state.position
            lastFloatingSize = state.size
        }
    }

    fun toggleFullscreen() {
        if (isFullscreen) {
            window?.let { w -> saved?.let { BorderlessFullscreen.exit(w, it) } }
            saved = null
        } else {
            placementBefore = state.placement
            rememberFloatingBounds()
            saved = window?.let(BorderlessFullscreen::enter)
        }
        isFullscreen = !isFullscreen
    }

    /** What to remember when the window closes: never fullscreen, the window opens normal next time. */
    val placementToSave: WindowPlacement
        get() = if (isFullscreen) placementBefore else state.placement

    /** Always the floating bounds, never fullscreen or Windows' (-8, -8) maximized frame overhang. */
    val positionToSave: WindowPosition
        get() = if (placementToSave == WindowPlacement.Floating && !isFullscreen) {
            state.position
        } else {
            lastFloatingPosition
        }

    val sizeToSave: DpSize
        get() = if (placementToSave == WindowPlacement.Floating && !isFullscreen) {
            state.size
        } else {
            lastFloatingSize
        }
}

/** Null outside a window (previews and tests that don't need fullscreen). */
val LocalWindowControls: ProvidableCompositionLocal<WindowControls?> = staticCompositionLocalOf { null }
