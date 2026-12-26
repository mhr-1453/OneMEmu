package com.onememu.app.data

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale

object FetchartStore {
    private const val SEARCH_URL = "https://gamesdb-api.launchbox-app.com/api/search/"
    private const val IMAGE_URL = "https://images.launchbox-app.com/"

    private val platformQueries = mapOf(
        Platform.NES to "Nintendo Entertainment System",
        Platform.SNES to "Super Nintendo Entertainment System",
        Platform.GB to "Nintendo Game Boy",
        Platform.GBC to "Nintendo Game Boy Color",
        Platform.GBA to "Nintendo Game Boy Advance"
    )

    private val platformAliases = mapOf(
        Platform.NES to setOf(
            "nintendo entertainment system", "nintendo famicom", "famicom", "nes"
        ),
        Platform.SNES to setOf(
            "super nintendo entertainment system", "super famicom", "snes"
        ),
        Platform.GB to setOf("nintendo game boy", "game boy", "gb"),
        Platform.GBC to setOf("nintendo game boy color", "game boy color", "gbc"),
        Platform.GBA to setOf("nintendo game boy advance", "game boy advance", "gba")
    )

    fun findImageUrl(game: GameEntry): String? {
        val platform = game.platform
        val queryPlatform = platformQueries[platform] ?: return null
        val aliases = platformAliases[platform] ?: return null
        val shortName = game.title.substringBefore('(').trim()
        if (shortName.isBlank()) return null
        val names = linkedSetOf<String>()
        names.add(shortName)
        if (game.title != shortName) names.add(game.title)
        val accentedName = shortName.replace("Pokemon", "Pokémon").replace("pokemon", "pokémon")
        val theName = if (shortName.startsWith("The ")) shortName else "The $shortName"
        val periodName = if (shortName.endsWith(".")) shortName else "$shortName."
        when {
            shortName.contains("Pokemon", ignoreCase = true) -> {
                names.add(accentedName)
                names.add(periodName)
                names.add(theName)
            }
            shortName.startsWith("Legend of", ignoreCase = true) -> {
                names.add(theName)
                names.add(periodName)
                names.add(accentedName)
            }
            else -> {
                names.add(periodName)
                names.add(theName)
                names.add(accentedName)
            }
        }

        for (name in names.take(4)) {
            val imageUrl = search(name, queryPlatform, aliases) ?: continue
            return imageUrl
        }
        return null
    }

    private fun search(name: String, platform: String, aliases: Set<String>): String? {
        val connection = try {
            val url = SEARCH_URL + encode(name) + "?platform=" + encode(platform)
            URL(url).openConnection() as HttpURLConnection
        } catch (_: Exception) {
            return null
        }
        try {
            connection.connectTimeout = 8_000
            connection.readTimeout = 10_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", "OneMEmu/1.0")
            connection.setRequestProperty("Accept", "application/json")
            if (connection.responseCode !in 200..299) return null
            val response = connection.inputStream.bufferedReader().use { it.readText() }
            val items = JSONObject(response).optJSONArray("data") ?: return null
            for (index in 0 until items.length()) {
                val item = items.optJSONObject(index) ?: continue
                val candidatePlatform = normalize(item.optString("platformName"))
                if (candidatePlatform !in aliases) continue
                val candidateName = item.optString("name")
                if (!isLikelyOfficial(candidateName) || !matchesTitle(name, candidateName)) continue
                val thumbName = item.optString("thumbName", "")
                if (thumbName.isBlank() || thumbName == "null") continue
                return IMAGE_URL + encode(thumbName)
            }
        } catch (_: Exception) {
            return null
        } finally {
            connection.disconnect()
        }
        return null
    }

    private fun matchesTitle(query: String, candidate: String): Boolean {
        val candidateKeys = titleKeys(candidate)
        return titleKeys(query).any { it in candidateKeys }
    }

    private fun titleKeys(value: String): Set<String> {
        val normalized = normalize(value)
        var withoutSuffix = normalized
        repeat(3) {
            withoutSuffix = withoutSuffix.replace(
                Regex("\\s+(usa|europe|world|japan|rev\\d+|version)$"),
                ""
            )
        }
        return setOf(
            normalized,
            normalized.removePrefix("the "),
            withoutSuffix,
            withoutSuffix.removePrefix("the ")
        ).filter { it.isNotBlank() }.toSet()
    }

    private fun isLikelyOfficial(name: String): Boolean {
        if (name.contains("++")) return false
        val normalized = normalize(name)
        val rejected = listOf("hack", "kaizo", "homebrew", "unofficial", "fan translation", "rom hack")
        return rejected.none { normalized.contains(it) }
    }

    private fun normalize(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()

    private fun encode(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")
}
