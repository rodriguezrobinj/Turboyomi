package mihon.desktop.app.image

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.await
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import logcat.LogPriority
import okhttp3.CacheControl
import okhttp3.Request
import tachiyomi.core.common.util.system.logcat
import tachiyomi.data.Database
import tachiyomi.data.subscribeToList
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import java.io.File

/**
 * Ensures every library entry has its cover persisted in [CoverCache] for offline display.
 *
 * 1. Immediately promotes covers already present in Coil's [DiskCache] (e.g. just browsed before favoriting),
 *    working with zero network traffic even offline.
 * 2. Gently downloads any remaining missing library covers in the background once their source is loaded,
 *    without decoding bitmaps or competing with the UI's image loader.
 */
@Inject
@SingleIn(AppScope::class)
class LibraryCoverSync(
    private val database: Database,
    private val coverCache: CoverCache,
    private val sourceManager: SourceManager,
    private val networkHelper: NetworkHelper,
) {
    private val downloadSemaphore = Semaphore(MAX_BACKGROUND_DOWNLOADS)

    fun start(
        scope: CoroutineScope,
        imageLoader: () -> ImageLoader = { SingletonImageLoader.get(PlatformContext.INSTANCE) },
    ): Job = scope.launch(Dispatchers.IO) {
        combine(
            database.mangaQueries.libraryCovers { id, source, url, modified ->
                CoverTarget(id, source, url, modified?.toString())
            }.subscribeToList().distinctUntilChanged(),
            sourceManager.sources
                .map { sources -> sources.filterIsInstance<HttpSource>().associateBy { it.id } }
                .distinctUntilChanged(),
        ) { targets, httpSources -> targets to httpSources }
            .collectLatest { (targets, httpSources) ->
                syncMissing(targets, httpSources, imageLoader().diskCache)
            }
    }

    internal suspend fun syncMissing(
        targets: List<CoverTarget>,
        httpSources: Map<Long, HttpSource>,
        diskCache: DiskCache?,
    ) = coroutineScope {
        val pendingDownload = linkedMapOf<String, Pair<CoverTarget, File>>()

        for (target in targets) {
            val url = target.url ?: continue
            if (!url.startsWith("http", ignoreCase = true)) continue
            if (coverCache.hasCustomCover(target.mangaId)) continue
            val cacheFile = coverCache.getCoverFile(url) ?: continue
            if (coverCache.isUsable(cacheFile)) continue

            // Pass 1: instant offline promotion from Coil's DiskCache (covers recently viewed in Browse/Search)
            if (promoteFromDiskCache(diskCache, target, url, cacheFile)) continue

            // Pass 2: queue for gentle background download once its source is loaded
            if (target.sourceId in httpSources) {
                pendingDownload.putIfAbsent(url, target to cacheFile)
            }
        }

        // Only the two workers own requests. Cancelling this batch leaves no reservations behind.
        val work = pendingDownload.entries.iterator()
        repeat(minOf(MAX_BACKGROUND_DOWNLOADS, pendingDownload.size)) {
            launch {
                while (true) {
                    val (url, entry) = synchronized(work) {
                        if (work.hasNext()) work.next() else null
                    } ?: break
                    val (target, file) = entry
                    downloadSemaphore.withPermit {
                        if (!coverCache.isUsable(file)) {
                            downloadToCoverCache(url, httpSources.getValue(target.sourceId), file)
                        }
                    }
                }
            }
        }
    }

    private fun promoteFromDiskCache(
        diskCache: DiskCache?,
        target: CoverTarget,
        url: String,
        cacheFile: File,
    ): Boolean {
        if (diskCache == null) return false
        val key = "$url;${target.lastModified}"
        val snapshot = diskCache.openSnapshot(key) ?: return false
        return try {
            diskCache.fileSystem.source(snapshot.data).use { input ->
                coverCache.writeCover(cacheFile, input)
            }
            snapshot.close()
            diskCache.remove(key)
            cacheFile.exists() && cacheFile.length() > 0L
        } catch (e: Exception) {
            runCatching { snapshot.close() }
            runCatching { diskCache.remove(key) }
            logcat(LogPriority.WARN, e) { "Failed to promote cover $key to CoverCache" }
            false
        }
    }

    private suspend fun downloadToCoverCache(url: String, source: HttpSource, cacheFile: File) {
        try {
            val request = Request.Builder()
                .url(url)
                .headers(source.headers)
                .cacheControl(CACHE_CONTROL_NO_STORE)
                .build()
            val client = runCatching { source.client }.getOrDefault(networkHelper.client)
            client.newCall(request).await().use { response ->
                if (!response.isSuccessful) return
                coverCache.writeCover(cacheFile, response.body.source())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.DEBUG, e) { "Background library cover download failed for $url" }
        }
    }

    internal data class CoverTarget(
        val mangaId: Long,
        val sourceId: Long,
        val url: String?,
        val lastModified: String?,
    ) {
        companion object {
            fun from(manga: Manga) = CoverTarget(
                mangaId = manga.id,
                sourceId = manga.source,
                url = manga.thumbnailUrl,
                lastModified = manga.coverLastModified?.toString(),
            )
        }
    }

    private companion object {
        const val MAX_BACKGROUND_DOWNLOADS = 2
        val CACHE_CONTROL_NO_STORE = CacheControl.Builder().noStore().build()
    }
}
