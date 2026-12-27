package com.onememu.app.data

import org.json.JSONArray
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

object CheatDatabase {
    data class CheatItem(val description: String, val code: String)

    private data class RemoteFile(val name: String, val downloadUrl: String)

    private val indexCache = ConcurrentHashMap<String, List<RemoteFile>>()
    private val contentCache = ConcurrentHashMap<String, String>()

    private val folders = mapOf(
        Platform.NES to "Nintendo - Nintendo Entertainment System",
        Platform.SNES to "Nintendo - Super Nintendo Entertainment System",
        Platform.GB to "Nintendo - Game Boy",
        Platform.GBC to "Nintendo - Game Boy Color",
        Platform.GBA to "Nintendo - Game Boy Advance"
    )

    fun findCheats(platform: Platform, title: String): List<CheatItem> {
        val folder = folders[platform] ?: return emptyList()
        val files = indexCache[folder] ?: fetchIndex(folder).also { indexCache[folder] = it }
        return files.mapNotNull { file ->
            val score = score(file.name, title) ?: return@mapNotNull null
            score to file
        }
            .sortedByDescending { it.first }
            .take(3)
            .flatMap { (_, file) ->
                val content = contentCache[file.downloadUrl]
                    ?: fetchText(file.downloadUrl).also { contentCache[file.downloadUrl] = it }
                parseCheats(content)
            }
            .distinctBy { it.description to it.code }
    }

    private fun fetchIndex(folder: String): List<RemoteFile> {
        val url = "https://api.github.com/repos/libretro/libretro-database/contents/cht/" +
            encodePath(folder)
        val array = JSONArray(fetchText(url, api = true))
        return (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            if (item.optString("type") != "file") return@mapNotNull null
            val name = item.optString("name")
            val downloadUrl = item.optString("download_url")
            if (name.endsWith(".cht") && downloadUrl.isNotBlank()) {
                RemoteFile(name, downloadUrl)
            } else {
                null
            }
        }
    }

    private fun fetchText(url: String, api: Boolean = false): String {
        val connection = try {
            URL(url).openConnection() as HttpURLConnection
        } catch (_: Exception) {
            throw IOException("Cheat veritabanına bağlanılamadı")
        }
        try {
            connection.connectTimeout = 8_000
            connection.readTimeout = 10_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", "OneMEmu")
            if (api) connection.setRequestProperty("Accept", "application/vnd.github+json")
            if (connection.responseCode !in 200..299) {
                throw IOException("Cheat veritabanı hatası: ${connection.responseCode}")
            }
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun score(fileName: String, title: String): Int? {
        val fileKey = normalize(fileName.removeSuffix(".cht"))
        val titleKey = normalize(title)
        val fileShort = normalize(fileName.removeSuffix(".cht").substringBefore('('))
        val titleShort = normalize(title.substringBefore('('))
        return when {
            fileKey == titleKey -> 100
            fileShort == titleShort && titleShort.isNotEmpty() -> 90
            fileKey.startsWith(titleKey + " ") -> 80
            titleKey.startsWith(fileKey + " ") -> 80
            fileShort == titleKey || fileKey == titleShort -> 70
            titleShort.length >= 4 && fileShort.contains(titleShort) -> 40
            else -> null
        }
    }

    private fun normalize(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")
        .lowercase(Locale.ROOT)
        .replace('_', ' ')
        .replace(Regex("[^a-z0-9]+"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun parseCheats(content: String): List<CheatItem> {
        val entries = mutableMapOf<Int, MutableMap<String, String>>()
        val pattern = Regex("^cheat(\\d+)_(desc|code|enable)\\s*=\\s*(.*)$")
        content.lineSequence().forEach { line ->
            val match = pattern.matchEntire(line.trim()) ?: return@forEach
            val index = match.groupValues[1].toInt()
            val key = match.groupValues[2]
            val value = match.groupValues[3].trim().removeSurrounding("\"")
            entries.getOrPut(index) { mutableMapOf() }[key] = value
        }
        return entries.toSortedMap().mapNotNull { (_, values) ->
            val description = values["desc"]?.trim().orEmpty()
            val code = values["code"]?.trim().orEmpty()
            if (description.isBlank() || code.isBlank()) null else CheatItem(description, code)
        }
    }

    private fun encodePath(value: String): String = value.split('/').joinToString("/") { part ->
        URLEncoder.encode(part, "UTF-8").replace("+", "%20")
    }
}
