package com.sairahul.watchmaps.shared

import java.io.File

/**
 * A small, thread-safe disk cache for map tiles, shared by phone and watch.
 *
 * Files are stored as <dir>/<z>/<x>/<y>.tile. Least recently used files are removed when
 * the cache grows over [maxBytes]. [clock] can be replaced in tests.
 */
class TileCache(
    private val dir: File,
    private val maxBytes: Long = 64L * 1024L * 1024L,
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxTileBytes: Int = 1_500_000
) {
    init {
        if (!dir.exists()) dir.mkdirs()
    }

    fun fileFor(key: TileKey): File = File(File(File(dir, key.z.toString()), key.x.toString()), "${key.y}.tile")

    @Synchronized
    fun contains(key: TileKey): Boolean = fileFor(key).isFile

    /** Returns tile bytes and marks the tile as recently used. Corrupt/empty files are removed. */
    @Synchronized
    fun get(key: TileKey): ByteArray? {
        val file = fileFor(key)
        if (!file.isFile) return null
        val bytes = runCatching { file.readBytes() }.getOrNull()
        if (bytes == null || bytes.isEmpty()) {
            file.delete()
            return null
        }
        file.setLastModified(clock())
        return bytes
    }

    /** Stores tile bytes. Too large or empty payloads are rejected. Returns true when stored. */
    @Synchronized
    fun put(key: TileKey, bytes: ByteArray): Boolean {
        if (bytes.isEmpty() || bytes.size > maxTileBytes) return false
        val file = fileFor(key)
        return runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeBytes(bytes)
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                file.writeBytes(bytes)
                tmp.delete()
            }
            file.setLastModified(clock())
            trimToSize(protectedFile = file)
            true
        }.getOrDefault(false)
    }

    @Synchronized
    fun totalBytes(): Long = allFiles().sumOf { it.length() }

    /** Removes least recently used tiles until the cache is at or below its size limit. */
    @Synchronized
    fun trimToSize(protectedFile: File? = null) {
        val files = allFiles().sortedBy { it.lastModified() }
        var total = files.sumOf { it.length() }
        for (file in files) {
            if (total <= maxBytes) break
            if (file == protectedFile) continue
            val len = file.length()
            if (file.delete()) total -= len
        }
        // If only the protected file is left and it alone is too big, remove it as a last resort.
        if (total > maxBytes) {
            for (file in allFiles()) {
                val len = file.length()
                if (file.delete()) total -= len
                if (total <= maxBytes) break
            }
        }
    }

    @Synchronized
    fun clear() {
        allFiles().forEach { it.delete() }
    }

    private fun allFiles(): List<File> {
        val result = ArrayList<File>()
        if (!dir.isDirectory) return result
        dir.walkTopDown().forEach { f ->
            if (f.isFile && f.name.endsWith(".tile")) result += f
        }
        return result
    }
}

/**
 * Small helper that enforces a minimum gap between calls that hit a public service.
 * The time of the next allowed call is reserved immediately, so concurrent callers queue up.
 */
class MinIntervalLimiter(
    private val minIntervalMs: Long,
    private val nowMs: () -> Long = System::currentTimeMillis
) {
    private var nextAllowedAtMs: Long = Long.MIN_VALUE

    /** Returns how many milliseconds the caller must wait before it may run. */
    @Synchronized
    fun reserveDelayMs(): Long {
        val now = nowMs()
        val scheduled = maxOf(now, nextAllowedAtMs)
        nextAllowedAtMs = scheduled + minIntervalMs
        return scheduled - now
    }
}
