package mihon.desktop.app.manga

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.data.download.DownloadManager
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import logcat.LogPriority
import mihon.desktop.core.AppDirs
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaRemoteUpdate
import tachiyomi.domain.manga.repository.MangaRepository
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

/**
 * The details the user edited on a library manga (spec 13 §4). Saved into the manga's own columns, so the whole app and
 * the backups show them with Mihon's schema, and kept in `manga-edits.json` so a refresh from the source can't undo
 * them. Keyed by source and url, which a restored backup keeps.
 */
@Inject
@SingleIn(AppScope::class)
class MangaEdits(
    appDirs: AppDirs,
    private val mangaRepository: MangaRepository,
    private val downloadManager: DownloadManager,
) {
    @Serializable
    data class Edit(
        val title: String,
        val author: String,
        val artist: String,
        val description: String,
        val genre: List<String>,
        val status: Long,
        /** The title before the first edit, which reset puts back: a refresh leaves a library manga's title alone. */
        val sourceTitle: String? = null,
    )

    private val file = appDirs.data.resolve("manga-edits.json")
    private val lock = Mutex()

    @Volatile private var snapshot: Map<String, Edit>? = null

    private fun edits(): Map<String, Edit> = snapshot ?: synchronized(this) {
        snapshot ?: load().also { snapshot = it }
    }

    fun get(manga: Manga): Edit? = edits()[key(manga)]

    suspend fun save(manga: Manga, changes: Edit) = lock.withLock {
        val edit = changes.copy(sourceTitle = get(manga)?.sourceTitle ?: manga.title)
        commit(manga, edit, titleUpdate(manga, edit.title).withEdit(edit))
        if (edit.title != manga.title) downloadManager.renameManga(manga, edit.title)
    }

    suspend fun clear(manga: Manga) = lock.withLock {
        val edit = get(manga) ?: return@withLock
        val title = edit.sourceTitle ?: manga.title
        commit(manga, null, titleUpdate(manga, title))
        if (title != manga.title) downloadManager.renameManga(manga, title)
    }

    /** Keep the previous snapshot until the new file is durable. Roll back if the database rejects it. */
    private suspend fun commit(manga: Manga, edit: Edit?, update: MangaRemoteUpdate) = withContext(NonCancellable) {
        val previous = edits()
        val next = if (edit == null) previous - key(manga) else previous + (key(manga) to edit)
        write(next)
        try {
            check(mangaRepository.updateRemote(update))
        } catch (e: Exception) {
            write(previous)
            throw e
        }
    }

    suspend fun restore(missing: Map<String, Edit>) = lock.withLock {
        if (missing.isNotEmpty()) {
            val previous = edits()
            val next = missing + previous
            if (next != previous) write(next)
        }
    }

    /** The manga as it is, but [title]: null details and cover are left alone. */
    private fun titleUpdate(manga: Manga, title: String) = MangaRemoteUpdate(
        id = manga.id,
        title = title,
        author = null,
        artist = null,
        description = null,
        genre = null,
        status = manga.status,
        thumbnailUrl = null,
        updateStrategy = manga.updateStrategy,
        memo = manga.memo,
        initialized = manga.initialized,
        coverLastModified = null,
    )

    private fun load(): Map<String, Edit> {
        if (!file.exists()) return emptyMap()
        val raw = file.readText()
        return try {
            json.decodeFromString<Map<String, Edit>>(raw)
        } catch (e: kotlinx.serialization.SerializationException) {
            // Preserve unreadable bytes before allowing any new edits.
            val backup = Files.createTempFile(file.parent, "manga-edits-", ".invalid")
            Files.copy(file, backup, StandardCopyOption.REPLACE_EXISTING)
            logcat(LogPriority.ERROR, e) { "Unreadable edits preserved at $backup" }
            emptyMap()
        }
    }

    private fun write(next: Map<String, Edit>) {
        val part = Files.createTempFile(file.parent, "manga-edits-", ".part")
        try {
            part.writeText(json.encodeToString(next))
            try {
                Files.move(part, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(part, file, StandardCopyOption.REPLACE_EXISTING)
            }
            snapshot = next
        } finally {
            Files.deleteIfExists(part)
        }
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun key(manga: Manga) = "${manga.source}:${manga.url}"
    }
}

/**
 * The source's details with the user's edit on top. The title stays as it is in the database, which already holds the
 * edited one: a null title is left alone, and no downloads folder gets renamed.
 */
fun MangaRemoteUpdate.withEdit(edit: MangaEdits.Edit?): MangaRemoteUpdate = if (edit == null) {
    this
} else {
    copy(
        title = if (title == edit.title) title else null,
        author = edit.author,
        artist = edit.artist,
        description = edit.description,
        genre = edit.genre,
        status = edit.status,
    )
}
