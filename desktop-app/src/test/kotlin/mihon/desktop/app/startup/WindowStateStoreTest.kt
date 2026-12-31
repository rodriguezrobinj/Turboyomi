package mihon.desktop.app.startup

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.awt.Dimension
import java.awt.Rectangle

class WindowStateStoreTest {
    private val primary = Rectangle(0, 0, 1920, 1080)
    private val secondary = Rectangle(1920, 0, 2560, 1440)

    @Test
    fun `a window that fits on a screen keeps its place`() {
        val saved = SavedWindow(x = 2000, y = 100, width = 1400, height = 900, maximized = true)
        placeOnScreens(saved, listOf(primary, secondary)) shouldBe saved
    }

    @Test
    fun `a window on a monitor left of or above the primary one keeps its place`() {
        val left = Rectangle(-1536, 120, 1536, 824)
        val above = Rectangle(200, -1440, 2560, 1400)
        val screens = listOf(primary, left, above)
        val onLeft = SavedWindow(x = -1500, y = 150, width = 1000, height = 700, maximized = false)
        val onAbove = SavedWindow(x = 300, y = -1400, width = 1400, height = 900, maximized = true)

        placeOnScreens(onLeft, screens) shouldBe onLeft
        placeOnScreens(onAbove, screens) shouldBe onAbove
    }

    @Test
    fun `a window across two monitors opens whole on the one that holds its center`() {
        val saved = SavedWindow(x = 1800, y = 100, width = 1000, height = 700, maximized = false)
        placeOnScreens(saved, listOf(primary, secondary)) shouldBe saved.copy(x = 1920)
    }

    @Test
    fun `a maximized window with Windows negative border overhang stays maximized on its screen`() {
        val laptop = Rectangle(0, 0, 1366, 728)
        val saved = SavedWindow(x = -8, y = -8, width = 1382, height = 744, maximized = true)
        placeOnScreens(saved, listOf(laptop)) shouldBe SavedWindow(0, 0, 1366, 728, true)
    }

    @Test
    fun `a window on a screen that was unplugged moves to the primary one maximized`() {
        val saved = SavedWindow(x = 2000, y = 100, width = 1400, height = 900, maximized = false)
        placeOnScreens(saved, listOf(primary)) shouldBe SavedWindow(320, 140, 1280, 800, true)
    }

    @Test
    fun `nothing saved opens maximized with centered floating fallback bounds`() {
        placeOnScreens(null, listOf(primary)) shouldBe SavedWindow(320, 140, 1280, 800, true)
    }

    @Test
    fun `a window smaller than the minimum grows to it`() {
        val saved = SavedWindow(x = 10, y = 10, width = 300, height = 200, maximized = false)
        placeOnScreens(saved, listOf(primary)) shouldBe SavedWindow(10, 10, 800, 600, false)
    }

    @Test
    fun `the default size shrinks to fit a small screen`() {
        val laptop = Rectangle(0, 0, 1366, 768)
        placeOnScreens(null, listOf(laptop)) shouldBe SavedWindow(43, 0, 1280, 768, true)
    }

    @Test
    fun `a saved window taller than its screen's work area shrinks to it`() {
        val workArea = Rectangle(0, 0, 1280, 728)
        val saved = SavedWindow(x = 0, y = 0, width = 1280, height = 768, maximized = false)
        placeOnScreens(saved, listOf(workArea)) shouldBe SavedWindow(0, 0, 1280, 728, false)
    }

    @Test
    fun `on a screen smaller than the minimum size the window shrinks to it`() {
        // 1366×768 at 150 %, without the taskbar
        val scaled = Rectangle(0, 0, 910, 485)
        val saved = SavedWindow(x = 16, y = 0, width = 800, height = 600, maximized = false)
        placeOnScreens(saved, listOf(scaled)) shouldBe SavedWindow(16, 0, 800, 485, false)
        minimumWindowSize(listOf(primary, scaled)) shouldBe Dimension(800, 485)
        minimumWindowSize(listOf(primary)) shouldBe Dimension(MIN_WIDTH, MIN_HEIGHT)
    }
}
