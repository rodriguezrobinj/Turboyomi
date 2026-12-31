package mihon.desktop.app.image

import coil3.PlatformContext
import coil3.decode.DataSource
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import eu.kanade.tachiyomi.source.online.HttpSource
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mihon.desktop.app.testing.TestAppGraph
import mihon.desktop.app.testing.startTestApp
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import tachiyomi.domain.manga.model.MangaCover
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DesktopImageLoaderTest {
    private lateinit var graph: TestAppGraph

    @BeforeAll
    fun start() {
        graph = startTestApp()
    }

    private fun png(): ByteArray = ByteArrayOutputStream().also {
        ImageIO.write(BufferedImage(4, 6, BufferedImage.TYPE_INT_RGB), "png", it)
    }.toByteArray()

    @Test
    fun `a manga cover from a source is downloaded and decoded`(): Unit = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setHeader("Content-Type", "image/png").setBody(Buffer().write(png())))
        server.start()

        val cover = MangaCover(
            mangaId = 1,
            sourceId = 1,
            isMangaFavorite = false,
            url = server.url("/cover.png").toString(),
            lastModified = null,
        )
        val result = DesktopImageLoader.create(graph).execute(
            ImageRequest.Builder(PlatformContext.INSTANCE).data(cover).build(),
        )

        result.shouldBeInstanceOf<SuccessResult>()
        server.shutdown()
    }

    @Test
    fun `a browse cover reloads from disk cache without hitting the network again`(): Unit = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setHeader("Content-Type", "image/png").setBody(Buffer().write(png())))
        server.start()

        val cover = MangaCover(
            mangaId = 10,
            sourceId = 1,
            isMangaFavorite = false,
            url = server.url("/browse-cover.png").toString(),
            lastModified = null,
        )
        val loader = DesktopImageLoader.create(graph)
        loader.execute(ImageRequest.Builder(PlatformContext.INSTANCE).data(cover).build())
            .shouldBeInstanceOf<SuccessResult>()
        server.requestCount shouldBe 1

        // Bypass memory cache (simulating leaving and re-entering Browse/Search or restarting the app)
        val cached = loader.execute(
            ImageRequest.Builder(PlatformContext.INSTANCE)
                .data(cover)
                .memoryCachePolicy(CachePolicy.DISABLED)
                .build(),
        ).shouldBeInstanceOf<SuccessResult>()
        cached.dataSource shouldBe DataSource.DISK
        server.requestCount shouldBe 1

        server.shutdown()
    }

    @Test
    fun `a library cover persists in CoverCache and still loads offline`(): Unit = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setHeader("Content-Type", "image/png").setBody(Buffer().write(png())))
        server.start()

        val url = server.url("/library-cover.png").toString()
        val cover = MangaCover(
            mangaId = 11,
            sourceId = 1,
            isMangaFavorite = true,
            url = url,
            lastModified = null,
        )
        val loader = DesktopImageLoader.create(graph)
        loader.execute(ImageRequest.Builder(PlatformContext.INSTANCE).data(cover).build())
            .shouldBeInstanceOf<SuccessResult>()
        server.shutdown()

        // Cover file must exist in CoverCache and load offline without memory cache
        graph.coverCache.getCoverFile(url)!!.exists() shouldBe true
        val offline = loader.execute(
            ImageRequest.Builder(PlatformContext.INSTANCE)
                .data(cover)
                .memoryCachePolicy(CachePolicy.DISABLED)
                .build(),
        ).shouldBeInstanceOf<SuccessResult>()
        offline.dataSource shouldBe DataSource.DISK
    }

    @Test
    fun `LibraryCoverSync promotes browse covers from DiskCache offline and downloads missing ones`(): Unit =
        runBlocking {
            val server = MockWebServer()
            server.enqueue(MockResponse().setHeader("Content-Type", "image/png").setBody(Buffer().write(png())))
            server.enqueue(MockResponse().setHeader("Content-Type", "image/png").setBody(Buffer().write(png())))
            server.start()

            val loader = DesktopImageLoader.create(graph)
            val browsedUrl = server.url("/promoted.png").toString()
            // Simulate browsing before adding to library: populates Coil's DiskCache, not CoverCache
            loader.execute(
                ImageRequest.Builder(PlatformContext.INSTANCE)
                    .data(MangaCover(20, 1, false, browsedUrl, null))
                    .build(),
            ).shouldBeInstanceOf<SuccessResult>()
            graph.coverCache.getCoverFile(browsedUrl)!!.exists() shouldBe false

            val uncachedUrl = server.url("/background.png").toString()
            val fakeSource = object : HttpSource() {
                override val name = "Fake"
                override val lang = "es"
                override val baseUrl = server.url("/").toString().trimEnd('/')
                override val supportsLatest = false
                override val client = graph.networkHelper.client
            }

            graph.libraryCoverSync.syncMissing(
                targets = listOf(
                    LibraryCoverSync.CoverTarget(20, fakeSource.id, browsedUrl, null),
                    LibraryCoverSync.CoverTarget(21, fakeSource.id, uncachedUrl, null),
                ),
                httpSources = mapOf(fakeSource.id to fakeSource),
                diskCache = loader.diskCache,
            )

            graph.coverCache.getCoverFile(browsedUrl)!!.exists() shouldBe true
            graph.coverCache.getCoverFile(uncachedUrl)!!.exists() shouldBe true
            // Promoted cover used DiskCache (0 extra HTTP calls); uncached cover used 1 HTTP call
            server.requestCount shouldBe 2
            server.shutdown()
        }

    @Test
    fun `cancelled cover batches leave no skipped URLs`(): Unit = runBlocking {
        val server = MockWebServer()
        repeat(2) { server.enqueue(MockResponse().setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.NO_RESPONSE)) }
        repeat(10) { server.enqueue(MockResponse().setBody(Buffer().write(png()))) }
        server.start()
        try {
            val source = object : HttpSource() {
                override val name = "Queue"
                override val lang = "es"
                override val baseUrl = server.url("/").toString().trimEnd('/')
                override val supportsLatest = false
                override val client = graph.networkHelper.client
            }
            val targets = (1L..10L).map {
                LibraryCoverSync.CoverTarget(100 + it, source.id, server.url("/$it.png").toString(), null)
            }
            val sources = mapOf(source.id to source)
            val first = launch { graph.libraryCoverSync.syncMissing(targets, sources, null) }
            withTimeout(15_000) { while (server.requestCount < 2) delay(50) }
            first.cancelAndJoin()
            graph.libraryCoverSync.syncMissing(targets, sources, null)
            targets.forEach { graph.coverCache.getCoverFile(it.url!!)!!.exists() shouldBe true }
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `an invalid response cannot replace a valid cover`() {
        val file = graph.coverCache.getCoverFile("https://example.org/valid.png")!!
        val valid = png()
        graph.coverCache.writeCover(file, Buffer().write(valid))
        for (bad in listOf("<html>error</html>".encodeToByteArray(), valid.copyOf(valid.size - 8), byteArrayOf())) {
            io.kotest.assertions.throwables.shouldThrow<java.io.IOException> {
                graph.coverCache.writeCover(file, Buffer().write(bad))
            }
            file.readBytes().contentEquals(valid) shouldBe true
        }
    }

    @Test
    fun `a local cover file with spaces, signs and accents in its path loads`(): Unit = runBlocking {
        val folder = kotlin.io.path.createTempDirectory("Tomo #1 & 50% José").toFile()
        val cover = java.io.File(folder, "cover.jpg").apply { writeBytes(png()) }

        val result = DesktopImageLoader.create(graph).execute(
            ImageRequest.Builder(PlatformContext.INSTANCE).data(
                MangaCover(
                    mangaId = 2,
                    sourceId = 0,
                    isMangaFavorite = true,
                    url = cover.toURI().toString(),
                    lastModified = null,
                ),
            ).build(),
        )

        result.shouldBeInstanceOf<SuccessResult>()
    }
}
