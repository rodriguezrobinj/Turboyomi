package eu.kanade.tachiyomi.data.download

import com.hippo.unifile.UniFile
import java.io.IOException
import java.util.UUID

/** UniFile keeps its old path after a successful move. Never reuse it for a second move. */
internal fun UniFile.moveDownload(name: String): UniFile {
    val parent = parentFile ?: throw IOException("Missing parent for $filePath")
    if (name == this.name) return this
    if (this.name.equals(name, ignoreCase = true)) {
        val temporary = moveDownload(UUID.randomUUID().toString() + Downloader.TMP_DIR_SUFFIX)
        try {
            return temporary.moveDownload(name)
        } catch (failure: IOException) {
            if (!temporary.renameTo(requireNotNull(this.name))) {
                failure.addSuppressed(IOException("Could not restore ${temporary.filePath}"))
            }
            throw failure
        }
    }
    val destination = parent.subFile(name)
    if (destination.exists() || !renameTo(name) || !destination.exists()) {
        throw IOException("Could not move $filePath to ${destination.filePath}")
    }
    return destination
}
