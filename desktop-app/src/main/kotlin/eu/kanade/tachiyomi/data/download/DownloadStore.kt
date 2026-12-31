package eu.kanade.tachiyomi.data.download

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import tachiyomi.domain.chapter.interactor.GetChapter
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager

/**
 * This class is used to persist active downloads across application restarts.
 */
@Inject
@SingleIn(AppScope::class)
class DownloadStore(
    context: Context,
    private val sourceManager: SourceManager,
    private val json: Json,
    private val getManga: GetManga,
    private val getChapter: GetChapter,
) {

    /**
     * Preference file where active downloads are stored.
     */
    private val preferences by lazy { context.getSharedPreferences("active_downloads", Context.MODE_PRIVATE) }

    /** Pending chapters whose source is unavailable. They stay in the persistent queue. */
    private val _waiting = MutableStateFlow<List<String>>(emptyList())
    val waiting = _waiting.asStateFlow()

    private fun records() = preferences.all.values.mapNotNull { (it as? String)?.let(::deserialize) }
        .sortedBy { it.order }

    private val nextOrder by lazy {
        java.util.concurrent.atomic.AtomicInteger((records().maxOfOrNull { it.order } ?: -1) + 1)
    }

    /**
     * Adds a list of downloads to the store.
     *
     * @param downloads the list of downloads to add.
     */
    fun addAll(downloads: List<Download>) {
        // desktop: no androidx.core's edit {}
        preferences.edit().apply {
            downloads.forEach { putString(getKey(it), serialize(it)) }
        }.apply()
    }

    /**
     * Removes a download from the store.
     *
     * @param download the download to remove.
     */
    fun remove(download: Download) {
        preferences.edit().apply {
            remove(getKey(download))
        }.apply()
    }

    /**
     * Removes a list of downloads from the store.
     *
     * @param downloads the download to remove.
     */
    fun removeAll(downloads: List<Download>) {
        preferences.edit().apply {
            downloads.forEach { remove(getKey(it)) }
        }.apply()
    }

    /**
     * Removes all the downloads from the store.
     */
    fun clear() {
        _waiting.value = emptyList()
        preferences.edit().apply {
            clear()
        }.apply()
    }

    /**
     * Returns the preference's key for the given download.
     *
     * @param download the download.
     */
    private fun getKey(download: Download): String {
        return download.chapter.id.toString()
    }

    /**
     * Returns the list of downloads to restore. It should be called in a background thread.
     */
    suspend fun restore(): List<Download> {
        val downloads = mutableListOf<Download>()
        val waiting = mutableListOf<String>()
        val cachedManga = mutableMapOf<Long, Manga?>()
        for ((mangaId, chapterId) in records()) {
            val manga = cachedManga.getOrPut(mangaId) { getManga.await(mangaId) }
            val chapter = getChapter.await(chapterId)
            if (manga == null || chapter == null) {
                preferences.edit().remove(chapterId.toString()).apply()
                continue
            }
            val source = sourceManager.get(manga.source) as? HttpSource
            if (source == null) {
                waiting += manga.title
            } else {
                downloads.add(Download(source, manga, chapter))
            }
        }
        _waiting.value = waiting
        return downloads
    }

    /** Reordering the visible queue must not discard entries whose extension is still loading. */
    fun replaceVisible(old: List<Download>, downloads: List<Download>) {
        preferences.edit().apply {
            old.forEach { remove(getKey(it)) }
            downloads.forEach { putString(getKey(it), serialize(it)) }
        }.apply()
    }

    /**
     * Converts a download to a string.
     *
     * @param download the download to serialize.
     */
    private fun serialize(download: Download): String {
        val obj = DownloadObject(download.manga.id, download.chapter.id, nextOrder.getAndIncrement())
        return json.encodeToString(obj)
    }

    /**
     * Restore a download from a string.
     *
     * @param string the download as string.
     */
    private fun deserialize(string: String): DownloadObject? {
        return try {
            json.decodeFromString<DownloadObject>(string)
        } catch (e: Exception) {
            null
        }
    }
}

/**
 * Class used for download serialization
 *
 * @param mangaId the id of the manga.
 * @param chapterId the id of the chapter.
 * @param order the order of the download in the queue.
 */
@Serializable
private data class DownloadObject(val mangaId: Long, val chapterId: Long, val order: Int)
