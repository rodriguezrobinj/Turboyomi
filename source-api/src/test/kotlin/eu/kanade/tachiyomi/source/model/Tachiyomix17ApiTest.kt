package eu.kanade.tachiyomi.source.model

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import kotlin.time.Instant

class Tachiyomix17ApiTest {

    @Test
    fun `SManga supports ContentRating and copies tachiyomix 1_7 fields`() {
        val manga = SManga.create().apply {
            url = "/manga/1"
            title = "Example"
            altTitles = listOf("Alt 1", "Alt 2")
            banner = "https://example.org/banner.jpg"
            language = "es"
            originalLanguage = "ja"
            contentRating = SManga.ContentRating.Mature
            rating = SManga.Rating(score = 87, votes = 42)
            genres = listOf("Action", "Drama")
            externalLinks = listOf(SManga.ExternalLink("Official", "https://example.org", "es"))
            extraInfo = listOf(SManga.ExtraInfo("Serialization", "Weekly"))
            trackers = mapOf(SManga.Tracker.AniList to "12345")
            stats = SManga.Stats(views = 1000, likes = 50, followers = 200)
            readingMode = SManga.ReadingMode.LongStrip
            status = SManga.DROPPED
        }

        val copied = manga.copy()
        copied.contentRating shouldBe SManga.ContentRating.Mature
        copied.altTitles shouldBe listOf("Alt 1", "Alt 2")
        copied.banner shouldBe "https://example.org/banner.jpg"
        copied.language shouldBe "es"
        copied.originalLanguage shouldBe "ja"
        copied.rating?.score shouldBe 87
        copied.rating?.votes shouldBe 42
        copied.genres shouldBe listOf("Action", "Drama")
        @Suppress("DEPRECATION")
        copied.genre shouldBe "Action, Drama"
        copied.externalLinks.single().url shouldBe "https://example.org"
        copied.extraInfo.single().value shouldBe "Weekly"
        copied.trackers shouldBe mapOf(SManga.Tracker.AniList to "12345")
        copied.stats shouldBe SManga.Stats(views = 1000, likes = 50, followers = 200)
        copied.readingMode shouldBe SManga.ReadingMode.LongStrip
        copied.status shouldBe SManga.DROPPED
    }

    @Test
    fun `SManga legacy genre and genres stay in sync`() {
        val manga = SManga.create()
        @Suppress("DEPRECATION")
        manga.genre = "Action, Comedy, Action"
        manga.genres shouldBe listOf("Action", "Comedy")

        manga.genres = listOf("Horror", "Mystery")
        @Suppress("DEPRECATION")
        manga.genre shouldBe "Horror, Mystery"
    }

    @Test
    fun `SMangaImpl defaults title to empty string`() {
        val manga = SManga.create()
        manga.title shouldBe ""
    }

    @Test
    fun `SChapter bridges number and scanlators with legacy properties`() {
        val chapter = SChapter.create().apply {
            url = "/ch/1"
            name = "Chapter 12a"
            number = "12a"
            scanlators = listOf("Scan A", "Scan B")
            volume = "2"
            language = "es"
            contentAccess = SChapter.ContentAccess.Scheduled(Instant.fromEpochSeconds(1_700_000_000))
            note = "Free tomorrow"
            stats = SChapter.Stats(views = 10, likes = 5)
            hasMusic = true
            thumbnail = SChapter.Thumbnail("https://example.org/thumb.jpg", 1.5)
        }

        @Suppress("DEPRECATION")
        chapter.chapter_number shouldBe 12.1f
        @Suppress("DEPRECATION")
        chapter.scanlator shouldBe "Scan A, Scan B"

        val copied = SChapter.create().apply { copyFrom(chapter) }
        copied.number shouldBe "12a"
        copied.scanlators shouldBe listOf("Scan A", "Scan B")
        copied.volume shouldBe "2"
        copied.hasMusic shouldBe true
        copied.thumbnail?.url shouldBe "https://example.org/thumb.jpg"
    }

    @Test
    fun `Page supports tachiyomix 1_7 constructor and legacy constructor`() {
        val v17Page = Page(url = "https://example.org/p1", imageUrl = "https://example.org/1.png", musicKey = "bgm-1")
        v17Page.url shouldBe "https://example.org/p1"
        v17Page.imageUrl shouldBe "https://example.org/1.png"
        v17Page.musicKey shouldBe "bgm-1"

        @Suppress("DEPRECATION")
        val legacyPage = Page(index = 2, url = "u", imageUrl = "i")
        @Suppress("DEPRECATION")
        legacyPage.index shouldBe 2
    }

    @Test
    fun `SMangaUpdate supports both value and suspend constructors`() = runBlocking {
        val manga = SManga.create().apply {
            url = "/m"
            title = "T"
        }
        val chapter = SChapter.create().apply {
            url = "/c"
            name = "C"
        }

        val valueUpdate = SMangaUpdate(manga, listOf(chapter), listOf(manga))
        valueUpdate.manga() shouldBe manga
        valueUpdate.chapters() shouldBe listOf(chapter)
        valueUpdate.related?.invoke() shouldBe listOf(manga)

        val suspendUpdate = SMangaUpdate(manga = { manga }, chapters = { listOf(chapter) })
        suspendUpdate.manga() shouldBe manga
        suspendUpdate.chapters() shouldBe listOf(chapter)
    }
}
