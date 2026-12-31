package mihon.desktop.harness

import eu.kanade.tachiyomi.network.HttpException
import kotlinx.coroutines.TimeoutCancellationException
import java.util.Locale

enum class Outcome {
    PASS,
    BLOCKED,
    INSTALL_FAILED,
    LOAD_FAILED,
    MISSING_ANDROID_API,
    TIMEOUT,
    NETWORK_ERROR,
    UNAVAILABLE,
    ERROR,
}

data class ExtensionResult(val pkgName: String, val outcome: Outcome, val detail: String)

data class Report(
    val results: List<ExtensionResult>,
    val baseline: Map<String, String> = emptyMap(),
) {
    /** A blocked site or an absent package cannot measure runtime compatibility. */
    private val considered get() = results.filter { it.outcome != Outcome.BLOCKED && it.outcome != Outcome.UNAVAILABLE }

    val passRate: Double
        get() = if (considered.isEmpty()) {
            0.0
        } else {
            considered.count { it.outcome == Outcome.PASS }.toDouble() /
                considered.size
        }

    fun toMarkdown(): String = buildString {
        val passed = considered.count { it.outcome == Outcome.PASS }
        val rate = "%.1f".format(Locale.ROOT, passRate * 100)
        appendLine("# Extension compatibility")
        appendLine()
        appendLine(
            "Pass rate: **$rate%** ($passed/${considered.size}, ${results.size - considered.size} excluded)",
        )
        appendLine()
        Outcome.entries.forEach { outcome -> appendLine("- $outcome: ${results.count { it.outcome == outcome }}") }
        appendLine()
        if (baseline.isNotEmpty()) {
            val current = results.associateBy { it.pkgName }
            val previousPasses = baseline.filterValues { it == "PASS" }.keys
            val regressions = previousPasses.filter { current[it]?.outcome != Outcome.PASS }
            appendLine("Baseline packages: ${baseline.size}")
            appendLine("Previously passing, now unsuccessful or unavailable: ${regressions.size}")
            regressions.forEach { appendLine("- $it: ${current[it]?.outcome ?: Outcome.UNAVAILABLE}") }
            appendLine()
        }
        appendLine("| Package | Outcome | Detail |")
        appendLine("|---|---|---|")
        results.forEach {
            val detail = it.detail.lineSequence().first().take(120).replace("|", "\\|")
            appendLine("| ${it.pkgName} | ${it.outcome} | $detail |")
        }
    }
}

object OutcomeClassifier {
    fun classify(error: Throwable): Outcome {
        val chain = generateSequence(error) { it.cause }.toList()
        return when {
            chain.any { it is TimeoutCancellationException || it is ProbeTimeout } -> Outcome.TIMEOUT
            chain.any {
                it is NoClassDefFoundError || it is AbstractMethodError || it.message == "Stub!"
            } -> Outcome.MISSING_ANDROID_API
            chain.any { it is HttpException && it.code in setOf(403, 503) } -> Outcome.BLOCKED
            chain.any { it.javaClass.simpleName == "CloudflareBypassException" } -> Outcome.BLOCKED
            chain.any { it is java.net.SocketTimeoutException } -> Outcome.TIMEOUT
            chain.any { it is java.net.ConnectException || it is java.net.UnknownHostException } ->
                Outcome.NETWORK_ERROR
            else -> Outcome.ERROR
        }
    }
}

/** Read only the table produced by this harness, never arbitrary URLs or commands from the report. */
fun readBaseline(lines: List<String>): Map<String, String> = lines.mapNotNull { line ->
    val columns = line.split('|').map(String::trim)
    if (columns.size < 5 || columns[2] !in Outcome.entries.map { it.name }) return@mapNotNull null
    if (!columns[1].matches(Regex("[A-Za-z0-9_.]+"))) return@mapNotNull null
    columns[1] to columns[2]
}.toMap().also { require(it.isNotEmpty()) { "No compatibility results in baseline" } }
