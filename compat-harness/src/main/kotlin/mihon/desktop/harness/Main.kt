package mihon.desktop.harness

import eu.kanade.tachiyomi.extension.model.Extension
import kotlinx.coroutines.runBlocking
import mihon.desktop.core.AppDirs
import mihon.desktop.core.ContentWarningPrefs
import mihon.desktop.core.Platform
import mihon.desktop.core.cef.CefInstaller
import mihon.desktop.core.cef.CefRuntime
import mihon.domain.extension.model.ContentWarning
import kotlin.io.path.Path
import kotlin.io.path.createTempDirectory
import kotlin.io.path.exists
import kotlin.io.path.readLines
import kotlin.io.path.writeText
import kotlin.system.exitProcess
import kotlin.time.Duration.Companion.seconds

private fun Array<String>.option(name: String): String? = indexOf(name).takeIf { it >= 0 }?.let { getOrNull(it + 1) }

fun main(args: Array<String>) {
    val repo = args.option("--repo") ?: run {
        System.err.println(
            "Usage: --repo <index url> [--limit 100] [--threshold 0.8] [--out compat-report.md] " +
                "[--packages file] [--baseline report] [--cef dir]",
        )
        exitProcess(2)
    }
    val limit = args.option("--limit")?.toInt() ?: 100
    val threshold = args.option("--threshold")?.toDouble() ?: 0.8
    val out = Path(args.option("--out") ?: "compat-report.md")
    val baseline = args.option("--baseline")?.let { readBaseline(Path(it).readLines()) }.orEmpty()
    val packages = baseline.keys.toList().takeIf { it.isNotEmpty() }
        ?: Path(args.option("--packages") ?: "extensions.txt").takeIf { it.exists() }
            ?.readLines()?.map { it.trim() }?.filter { it.isNotEmpty() && !it.startsWith("#") }

    val home = createTempDirectory("compat-harness")
    val graph = Platform.start(AppDirs(home.resolve("data"), home.resolve("local")))
    // With the embedded browser, Cloudflare and WebView extensions are measured too (spec 2b §5). It's installed
    // into [dir] once and reused by later runs
    args.option("--cef")?.let { dir ->
        val installer = CefInstaller(Path(dir))
        if (!installer.isInstalled()) runBlocking { installer.install() }
        CefRuntime.start(Path(dir), home.resolve("cef-cache"))
        check(CefRuntime.isRunning) { "The embedded browser didn't start" }
    }
    // The harness measures whether extensions run, so every content warning is allowed here
    ContentWarningPrefs.enabled(graph.preferenceStore).set(ContentWarning.entries.toSet())
    val manager = graph.extensionManager

    val report = runBlocking {
        manager.addStore(repo).getOrThrow()
        val targets = selectPackages(manager.available(), packages, limit)
        val selected = targets.mapTo(mutableSetOf()) { it.pkgName }
        val unavailable = packages.orEmpty().distinct().take(limit).filterNot { it in selected }.map {
            ExtensionResult(it, Outcome.UNAVAILABLE, "Not in the repository")
        }
        Report(
            targets.map { available ->
                val installed = runCatching { manager.install(available) }.getOrElse {
                    System.err.println("${available.pkgName} install failed: ${it.stackTraceToString()}")
                    return@map ExtensionResult(available.pkgName, Outcome.INSTALL_FAILED, it.toString())
                }
                if (installed !is Extension.Loaded) {
                    val reason = (installed as Extension.NotLoaded).reason
                    val outcome = (reason as? Extension.NotLoaded.Reason.Failed)
                        ?.let {
                            if ("NoClassDefFoundError" in it.stackTrace ||
                                "Stub!" in it.stackTrace
                            ) {
                                Outcome.MISSING_ANDROID_API
                            } else {
                                null
                            }
                        }
                        ?: Outcome.LOAD_FAILED
                    return@map ExtensionResult(available.pkgName, outcome, reason.toString())
                }
                if (installed.sources.isEmpty()) {
                    return@map ExtensionResult(available.pkgName, Outcome.LOAD_FAILED, "No sources")
                }
                val errors = installed.sources.map { probe(it, 30.seconds) }
                if (errors.any { it == null }) {
                    ExtensionResult(available.pkgName, Outcome.PASS, "")
                } else {
                    val first = errors.filterNotNull().first()
                    System.err.println("${available.pkgName} probe failed: ${first.stackTraceToString()}")
                    ExtensionResult(available.pkgName, OutcomeClassifier.classify(first), first.toString())
                }
            } + unavailable,
            baseline.filterKeys { it in packages.orEmpty().take(limit) },
        )
    }

    out.writeText(report.toMarkdown())
    println(report.toMarkdown())
    exitProcess(if (report.passRate >= threshold) 0 else 1)
}
