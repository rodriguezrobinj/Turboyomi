package mihon.desktop.app.startup

import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import java.awt.Dimension
import java.awt.GraphicsEnvironment
import java.awt.Rectangle
import java.awt.Toolkit

data class SavedWindow(val x: Int, val y: Int, val width: Int, val height: Int, val maximized: Boolean)

const val MIN_WIDTH = 800
const val MIN_HEIGHT = 600
private const val DEFAULT_WIDTH = 1280
private const val DEFAULT_HEIGHT = 800

/**
 * Where the window opens: on the screen that holds its center (or overlaps it most, since a maximized window on
 * Windows hangs a few pixels outside its monitor's work area), else centered on the primary screen at the default
 * floating size, starting maximized. Never below the minimum size, unless the screen itself is.
 */
fun placeOnScreens(saved: SavedWindow?, screens: List<Rectangle>): SavedWindow {
    val screen = saved?.let { s ->
        val cx = s.x + s.width / 2
        val cy = s.y + s.height / 2
        screens.find { it.contains(cx, cy) }
            ?: screens.maxByOrNull { intersectionArea(it, s) }
                ?.takeIf { intersectionArea(it, s) > 0L }
    }
    if (saved != null && screen != null) {
        // No smaller than the minimum, no bigger than the screen it is on
        val width = saved.width.coerceAtLeast(MIN_WIDTH).coerceAtMost(screen.width)
        val height = saved.height.coerceAtLeast(MIN_HEIGHT).coerceAtMost(screen.height)
        // Keep the floating/restored origin inside the matched screen (maximized frames on Windows report negative x/y)
        val x = saved.x.coerceIn(screen.x, (screen.x + screen.width - width).coerceAtLeast(screen.x))
        val y = saved.y.coerceIn(screen.y, (screen.y + screen.height - height).coerceAtLeast(screen.y))
        return SavedWindow(x = x, y = y, width = width, height = height, maximized = saved.maximized)
    }
    val primary = screens.first()
    // A laptop screen can be smaller than the default size: keep the title bar on it
    val width = DEFAULT_WIDTH.coerceAtMost(primary.width)
    val height = DEFAULT_HEIGHT.coerceAtMost(primary.height)
    return SavedWindow(
        x = primary.x + (primary.width - width) / 2,
        y = primary.y + (primary.height - height) / 2,
        width = width,
        height = height,
        maximized = true,
    )
}

/** Each screen's work area, the primary one first: its bounds without the taskbar, so no window hides under it. */
fun screenWorkAreas(): List<Rectangle> {
    val environment = GraphicsEnvironment.getLocalGraphicsEnvironment()
    // Windows lists them in its own order, whichever is the primary one
    return environment.screenDevices.sortedByDescending { it == environment.defaultScreenDevice }.map { device ->
        val config = device.defaultConfiguration
        val insets = Toolkit.getDefaultToolkit().getScreenInsets(config)
        config.bounds.run {
            Rectangle(
                x + insets.left,
                y + insets.top,
                width - insets.left - insets.right,
                height - insets.top - insets.bottom,
            )
        }
    }
}

/** The minimum size, or less on a small screen scaled up (1366×768 at 150 % is 910×485): the window must fit on it. */
fun minimumWindowSize(screens: List<Rectangle>) = Dimension(
    MIN_WIDTH.coerceAtMost(screens.minOf { it.width }),
    MIN_HEIGHT.coerceAtMost(screens.minOf { it.height }),
)

private fun intersectionArea(screen: Rectangle, saved: SavedWindow): Long {
    val left = maxOf(screen.x, saved.x)
    val top = maxOf(screen.y, saved.y)
    val right = minOf(screen.x + screen.width, saved.x + saved.width)
    val bottom = minOf(screen.y + screen.height, saved.y + saved.height)
    return if (right > left && bottom > top) (right - left).toLong() * (bottom - top).toLong() else 0L
}

/** The window's last bounds, kept in the app preferences as "x,y,width,height,maximized". */
class WindowStateStore(store: PreferenceStore) {
    // v2 resets profiles previously stuck with maximized=false when Windows' (-8, -8) maximized origin missed contains()
    private val pref = store.getString(Preference.appStateKey("window_bounds_v2"), "")

    fun load(): SavedWindow? {
        val parts = pref.get().split(',')
        if (parts.size != 5) return null
        val (x, y, w, h) = parts.take(4).map { it.toIntOrNull() ?: return null }
        return SavedWindow(x, y, w, h, parts[4].toBooleanStrictOrNull() ?: return null)
    }

    fun save(window: SavedWindow) {
        pref.set("${window.x},${window.y},${window.width},${window.height},${window.maximized}")
    }
}
