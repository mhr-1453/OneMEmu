package com.onememu.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

object ThumbnailStore {
    private const val BASE_URL = "https://raw.githubusercontent.com/libretro/libretro-thumbnails/master/"
    private const val MISSING_CACHE_MILLIS = 6L * 60L * 60L * 1000L

    private val memoryCache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val downloadSemaphore = Semaphore(4)
    private val requests = ConcurrentHashMap<String, Deferred<Bitmap?>>()
    private val missing = ConcurrentHashMap<String, Long>()

    suspend fun load(context: Context, game: GameEntry): Bitmap? = withContext(Dispatchers.IO) {
        val key = "${game.platform.name}:${game.title}"
        memoryGet(key)?.let { return@withContext it }

        val cacheFile = cacheFile(context, key)
        val missingFile = missingFile(cacheFile)
        if (cacheFile.isFile) {
            val bitmap = BitmapFactory.decodeFile(cacheFile.absolutePath)
            if (bitmap != null) {
                memoryPut(key, bitmap)
                missing.remove(key)
                missingFile.delete()
                return@withContext bitmap
            }
        }

        val missingAt = missing[key] ?: if (missingFile.isFile) missingFile.lastModified() else 0L
        if (missingAt > 0L && System.currentTimeMillis() - missingAt < MISSING_CACHE_MILLIS) {
            return@withContext null
        }

        val request = requests[key] ?: scope.async {
            download(key, cacheFile, game)
        }.also { requests[key] = it }
        try {
            return@withContext request.await()
        } finally {
            requests.remove(key, request)
        }
    }

    private suspend fun download(key: String, cacheFile: File, game: GameEntry): Bitmap? =
        downloadSemaphore.withPermit {
            val missingFile = missingFile(cacheFile)
            var result: Bitmap? = null
            for (url in thumbnailUrls(game)) {
                result = fetch(url, cacheFile)
                if (result != null) break
            }
            if (result == null) {
                val fallbackUrl = runCatching { FetchartStore.findImageUrl(game) }.getOrNull()
                if (fallbackUrl != null) result = fetch(fallbackUrl, cacheFile)
            }
            val loaded = result
            if (loaded != null) {
                missing.remove(key)
                missingFile.delete()
                memoryPut(key, loaded)
            } else {
                val now = System.currentTimeMillis()
                missing[key] = now
                runCatching { missingFile.writeText(now.toString()) }
                cacheFile.delete()
            }
            loaded
        }

    private fun fetch(url: String, cacheFile: File): Bitmap? {
        val connection = try {
            URL(url).openConnection() as HttpURLConnection
        } catch (_: Exception) {
            return null
        }
        try {
            connection.connectTimeout = 4_000
            connection.readTimeout = 6_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", "OneMEmu/1.0")
            if (connection.responseCode !in 200..299) return null

            val temp = File.createTempFile("thumb", ".tmp", cacheFile.parentFile)
            try {
                connection.inputStream.use { input ->
                    temp.outputStream().use { output -> input.copyTo(output) }
                }
                if (cacheFile.exists() && !cacheFile.delete()) return null
                if (!temp.renameTo(cacheFile)) return null
            } finally {
                temp.delete()
            }
            val bitmap = BitmapFactory.decodeFile(cacheFile.absolutePath)
            if (bitmap == null) cacheFile.delete()
            return bitmap
        } catch (_: Exception) {
            return null
        } finally {
            connection.disconnect()
        }
    }

    private fun thumbnailUrls(game: GameEntry): List<String> {
        val system = when (game.platform) {
            Platform.NES -> "Nintendo - Nintendo Entertainment System"
            Platform.SNES -> "Nintendo - Super Nintendo Entertainment System"
            Platform.GB -> "Nintendo - Game Boy"
            Platform.GBC -> "Nintendo - Game Boy Color"
            Platform.GBA -> "Nintendo - Game Boy Advance"
        }
        val shortName = game.title.substringBefore('(').trim()
        val names = listOf(
            game.title,
            shortName,
            game.title.replace(" ", "_"),
            shortName.replace(" ", "_")
        ).distinct().filter { it.isNotBlank() }
        return names.take(3).map { name ->
            val fileName = sanitize(name) + ".png"
            "$BASE_URL${encode(system)}/Named_Boxarts/${encode(fileName)}"
        }
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun sanitize(name: String): String = name.map {
        if (it in "&*/:<>?\\|") '_' else it
    }.joinToString("")

    private fun memoryGet(key: String): Bitmap? = synchronized(memoryCache) {
        memoryCache.get(key)
    }

    private fun memoryPut(key: String, bitmap: Bitmap) {
        synchronized(memoryCache) {
            memoryCache.put(key, bitmap)
        }
    }

    private fun cacheFile(context: Context, key: String): File {
        val directory = File(context.filesDir, "thumbnails").apply { mkdirs() }
        val file = File(directory, cacheKey(key) + ".img")
        if (!file.isFile) {
            val legacy = File(
                File(context.cacheDir, "libretro-thumbnails"),
                Integer.toHexString(key.hashCode()) + ".img"
            )
            if (legacy.isFile) {
                runCatching { legacy.copyTo(file, overwrite = true) }
            }
        }
        return file
    }

    private fun missingFile(cacheFile: File): File =
        File(cacheFile.parentFile, cacheFile.name + ".missing")

    private fun cacheKey(key: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}
