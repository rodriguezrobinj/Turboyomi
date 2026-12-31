import android.os.shadows.ShadowPausedMessageQueue
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Test
import java.time.Duration

class ShadowPausedMessageQueueTest {
    // A message posted between the looper seeing its queue empty and going to sleep: missing it stopped android-main,
    // and with it every WebView and extension, until the app restarted
    @Test
    fun `a wake that comes just before the wait isn't lost`() {
        val queue = ShadowPausedMessageQueue.nativeInit()

        ShadowPausedMessageQueue.nativeWake(queue)

        assertTimeoutPreemptively(Duration.ofSeconds(5)) { ShadowPausedMessageQueue.nativePollOnce(queue, -1) }
    }
}
