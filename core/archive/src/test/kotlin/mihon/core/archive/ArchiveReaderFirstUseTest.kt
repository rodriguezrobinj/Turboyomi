package mihon.core.archive

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import kotlin.system.exitProcess

/**
 * 7-Zip loads itself the first time an archive is opened, once per process, so the test opens them in a process of its
 * own: in this one another test may have loaded it already.
 */
class ArchiveReaderFirstUseTest {
    @Test
    fun `the first archives open even when several threads ask at once`() {
        val archive = File(javaClass.getResource("/archives/paginas.7z")!!.toURI())
        val process = ProcessBuilder(
            File(System.getProperty("java.home"), "bin/java").path,
            "-cp",
            System.getProperty("java.class.path"),
            OpenAtOnce::class.java.name,
            archive.path,
        ).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()

        (process.waitFor() to output.trim()) shouldBe (0 to "")
    }
}

object OpenAtOnce {
    private const val THREADS = 8

    @JvmStatic
    fun main(args: Array<String>) {
        val start = CyclicBarrier(THREADS)
        val pool = Executors.newFixedThreadPool(THREADS)
        val failures = pool.invokeAll(
            List(THREADS) {
                Callable {
                    start.await()
                    runCatching { ArchiveReader(File(args[0])).close() }.exceptionOrNull()
                }
            },
        ).mapNotNull { it.get() }
        failures.forEach(::println)
        exitProcess(failures.size)
    }
}
