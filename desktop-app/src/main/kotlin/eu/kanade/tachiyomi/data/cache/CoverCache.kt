package eu.kanade.tachiyomi.data.cache

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.util.storage.DiskUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import mihon.core.metro.AppCoroutineScope
import mihon.desktop.core.AppDirs
import okio.Source
import okio.buffer
import okio.sink
import org.jetbrains.skia.Image
import tachiyomi.domain.manga.model.Manga
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap

/**
 * Class used to create cover cache.
 * It is used to store the covers of the library.
 * Names of files are created with the md5 of the thumbnail URL.
 *
 * @param appDirs where the app keeps its local data.
 * @constructor creates an instance of the cover cache.
 */
@Inject
@SingleIn(AppScope::class)
class CoverCache(
    @AppCoroutineScope private val scope: CoroutineScope,
    private val appDirs: AppDirs, // desktop: no Android Context
) {

    companion object {
        private const val COVERS_DIR = "covers"
        private const val CUSTOM_COVERS_DIR = "covers/custom"
    }

    /**
     * Cache directory used for cache management.
     */
    private val cacheDir by lazy { getCacheDir(COVERS_DIR) }

    private val customCoverCacheDir by lazy { getCacheDir(CUSTOM_COVERS_DIR) }

    private val customCoverNames = mutableSetOf<String>()

    // Deleted while the directory was being listed, so the listing may still contain them
    private val deletedWhileIndexing = mutableSetOf<String>()

    @Volatile
    private var customCoversIndexed = false

    init {
        scope.launch {
            val names = customCoverCacheDir.list().orEmpty()
            synchronized(customCoverNames) {
                names.filterNotTo(customCoverNames) { it in deletedWhileIndexing }
                deletedWhileIndexing.clear()
                customCoversIndexed = true
            }
        }
    }

    /**
     * Returns the cover from cache.
     *
     * @param mangaThumbnailUrl thumbnail url for the manga.
     * @return cover image.
     */
    fun getCoverFile(mangaThumbnailUrl: String?): File? {
        return mangaThumbnailUrl?.let {
            File(cacheDir, DiskUtil.hashKeyForDisk(it))
        }
    }

    /**
     * Returns the custom cover from cache.
     *
     * @param mangaId the manga id.
     * @return cover image.
     */
    fun getCustomCoverFile(mangaId: Long?): File {
        return File(customCoverCacheDir, DiskUtil.hashKeyForDisk(mangaId.toString()))
    }

    fun hasCustomCover(mangaId: Long?): Boolean {
        val file = getCustomCoverFile(mangaId)
        if (!customCoversIndexed) return file.exists()
        return synchronized(customCoverNames) { file.name in customCoverNames }
    }

    /**
     * Saves the given stream as the manga's custom cover to cache.
     *
     * @param manga the manga.
     * @param inputStream the stream to copy.
     * @throws IOException if there's any error.
     */
    @Throws(IOException::class)
    fun setCustomCoverToCache(manga: Manga, inputStream: InputStream) {
        val file = getCustomCoverFile(manga.id)
        file.outputStream().use {
            inputStream.copyTo(it)
        }
        synchronized(customCoverNames) {
            customCoverNames.add(file.name)
            deletedWhileIndexing.remove(file.name)
        }
    }

    /**
     * Delete the cover files of the manga from the cache.
     *
     * @param manga the manga.
     * @param deleteCustomCover whether the custom cover should be deleted.
     * @return number of files that were deleted.
     */
    fun deleteFromCache(manga: Manga, deleteCustomCover: Boolean = false): Int {
        var deleted = 0

        getCoverFile(manga.thumbnailUrl)?.let {
            if (it.exists() && it.delete()) ++deleted
        }

        if (deleteCustomCover) {
            if (deleteCustomCover(manga.id)) ++deleted
        }

        return deleted
    }

    /**
     * Delete custom cover of the manga from the cache
     *
     * @param mangaId the manga id.
     * @return whether the cover was deleted.
     */
    fun deleteCustomCover(mangaId: Long?): Boolean {
        val file = getCustomCoverFile(mangaId)
        val deleted = file.exists() && file.delete()
        synchronized(customCoverNames) {
            customCoverNames.remove(file.name)
            if (!customCoversIndexed) deletedWhileIndexing.add(file.name)
        }
        return deleted
    }

    private val validated = ConcurrentHashMap<File, Pair<Long, Long>>()

    /** Older versions may have saved an HTML response under an image URL. Check each revision once. */
    fun isUsable(file: File): Boolean {
        if (!file.isFile) return false
        val version = file.length() to file.lastModified()
        if (validated[file] == version) return true
        if (!isCover(file)) return false
        validated[file] = version
        return true
    }

    private fun isCover(file: File): Boolean = try {
        val bytes = file.readBytes()
        Image.makeFromEncoded(bytes).use { image ->
            image.width > 0 && image.height > 0 &&
                when {
                    bytes[0] == 0x89.toByte() ->
                        bytes.size >= 12 &&
                            bytes.copyOfRange(bytes.size - 8, bytes.size - 4).decodeToString() == "IEND"
                    bytes[0] == 0xff.toByte() -> (bytes.lastIndex downTo 1).any { index ->
                        bytes[index - 1] == 0xff.toByte() && bytes[index] == 0xd9.toByte()
                    }
                    else -> true
                }
        }
    } catch (_: Exception) {
        false
    }

    /**
     * Atomically writes [input] into [cacheFile] via a sibling temp file so concurrent readers never see partial bytes.
     */
    @Throws(IOException::class)
    fun writeCover(cacheFile: File, input: Source) {
        val dir = cacheFile.parentFile?.also { it.mkdirs() }
            ?: throw IOException("Cover cache file has no parent directory: $cacheFile")
        val tmp = File.createTempFile("${cacheFile.name}.", ".tmp", dir)
        try {
            tmp.sink().buffer().use { output ->
                output.writeAll(input)
            }
            if (!isCover(tmp)) {
                throw IOException("Invalid cover response for ${cacheFile.name}")
            }
            try {
                Files.move(
                    tmp.toPath(),
                    cacheFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: IOException) {
                Files.move(tmp.toPath(), cacheFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            validated[cacheFile] = cacheFile.length() to cacheFile.lastModified()
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
    }

    // desktop: library covers persist next to the other local data, not in a cache Windows may clear
    private fun getCacheDir(dir: String): File = appDirs.local.resolve(dir).toFile().also { it.mkdirs() }
}
