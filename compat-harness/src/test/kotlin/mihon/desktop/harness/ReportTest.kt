package mihon.desktop.harness

import eu.kanade.tachiyomi.network.HttpException
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.seconds

class ReportTest {
    @Test
    fun `blocked extensions are left out of the pass rate`() {
        val report = Report(
            listOf(
                ExtensionResult("a", Outcome.PASS, ""),
                ExtensionResult("b", Outcome.PASS, ""),
                ExtensionResult("c", Outcome.ERROR, "x"),
                ExtensionResult("d", Outcome.BLOCKED, "cloudflare"),
            ),
        )
        report.passRate shouldBe 2.0 / 3.0
        report.toMarkdown() shouldContain "66.7%"
    }

    @Test
    fun `the same baseline lists missing and newly failing packages`() {
        val before = Report(listOf(ExtensionResult("a", Outcome.PASS, ""), ExtensionResult("b", Outcome.PASS, "")))
        val baseline = readBaseline(before.toMarkdown().lines())
        val now = Report(listOf(ExtensionResult("a", Outcome.TIMEOUT, "")), baseline)
        now.toMarkdown() shouldContain "a: TIMEOUT"
        now.toMarkdown() shouldContain "b: UNAVAILABLE"
        OutcomeClassifier.classify(java.net.UnknownHostException()) shouldBe Outcome.NETWORK_ERROR
    }

    @Test
    fun `empty report fails`() {
        Report(emptyList()).passRate shouldBe 0.0
    }

    @Test
    fun `classifies the failures the threshold depends on`() {
        OutcomeClassifier.classify(HttpException(403)) shouldBe Outcome.BLOCKED
        OutcomeClassifier.classify(HttpException(503)) shouldBe Outcome.BLOCKED
        OutcomeClassifier.classify(CloudflareBypassException()) shouldBe Outcome.BLOCKED
        // A setup error that merely mentions Cloudflare is a real failure, not a blocked site
        OutcomeClassifier.classify(
            IllegalStateException("CloudflareInterceptor must be present in default client"),
        ) shouldBe
            Outcome.ERROR
        OutcomeClassifier.classify(NoClassDefFoundError("android/graphics/Picture")) shouldBe
            Outcome.MISSING_ANDROID_API
        OutcomeClassifier.classify(RuntimeException("x", RuntimeException("Stub!"))) shouldBe
            Outcome.MISSING_ANDROID_API
        OutcomeClassifier.classify(HttpException(500)) shouldBe Outcome.ERROR
        val timeout = runCatching { runBlocking { withTimeout(1) { delay(1_000) } } }.exceptionOrNull()
        (timeout is TimeoutCancellationException) shouldBe true
        OutcomeClassifier.classify(timeout!!) shouldBe Outcome.TIMEOUT
        OutcomeClassifier.classify(ProbeTimeout(30.seconds)) shouldBe Outcome.TIMEOUT
    }
}

/** Same simple name as the exception Mihon's CloudflareInterceptor throws when it cannot solve a challenge. */
private class CloudflareBypassException : Exception()
