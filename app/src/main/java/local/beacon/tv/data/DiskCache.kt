package local.beacon.tv.data

import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Keeps the provider's raw catalog replies on disk so the app opens straight into the
 * channel list instead of waiting on the server, and still has a list when the server
 * is slow or down. A big provider's full channel list runs to tens of megabytes.
 */
class DiskCache(private val dir: File, private val maxAgeMs: Long) {

    private fun file(key: String): File {
        val digest = MessageDigest.getInstance("SHA-1").digest(key.toByteArray())
        return File(dir, digest.joinToString("") { "%02x".format(it) } + ".json")
    }

    /**
     * Returns the parsed value for [key]: from disk while it is fresh, otherwise from
     * [download], which must write the reply into the file it is given. A reply is only
     * kept once [parse] accepts it and [keep] approves the result. When the download
     * fails, an out-of-date copy is better than nothing.
     */
    fun <T> get(key: String, download: (File) -> Unit, parse: (File) -> T, keep: (T) -> Boolean): T {
        val cached = file(key)
        val fresh = cached.isFile && System.currentTimeMillis() - cached.lastModified() < maxAgeMs
        if (fresh) {
            try {
                return parse(cached)
            } catch (e: IOException) {
                cached.delete()
            }
        }
        dir.mkdirs()
        val incoming = File(dir, cached.name + ".part")
        try {
            download(incoming)
            val value = parse(incoming)
            if (keep(value)) {
                cached.delete()
                if (!incoming.renameTo(cached)) incoming.delete()
            } else {
                incoming.delete()
            }
            return value
        } catch (e: IOException) {
            incoming.delete()
            if (cached.isFile) {
                try {
                    return parse(cached)
                } catch (ignored: IOException) {
                    cached.delete()
                }
            }
            throw e
        }
    }

    fun clear() {
        dir.listFiles()?.forEach { it.delete() }
    }
}
