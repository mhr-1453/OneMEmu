package com.onememu.app.data

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipInputStream

enum class Platform(val label: String, val color: Long) {
    NES("NES", 0xFFE4573C),
    SNES("SNES", 0xFF7C5CFF),
    GB("GB", 0xFF92C83E),
    GBC("GBC", 0xFF35B5AC),
    GBA("GBA", 0xFF4A90D9);

    companion object {
        fun fromExtension(ext: String): Platform? = when (ext) {
            "nes", "fds", "unf", "unif" -> NES
            "sfc", "smc" -> SNES
            "gb" -> GB
            "gbc" -> GBC
            "gba" -> GBA
            else -> null
        }
    }
}

data class GameEntry(
    val title: String,
    val path: String,
    val platform: Platform,
    val favorite: Boolean = false,
    val lastPlayed: Long = 0L
)

/**
 * Local game library persisted in SharedPreferences. ROM files are copied
 * into the app's private storage so no storage permission is required.
 */
object GameLibrary {

    private const val PREFS = "onememu_library"
    private const val KEY = "games"

    private val romExtensions = setOf("nes", "fds", "unf", "unif", "sfc", "smc", "gb", "gbc", "gba")

    fun load(context: Context): MutableList<GameEntry> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, null) ?: return mutableListOf()
        val out = mutableListOf<GameEntry>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                out.add(
                    GameEntry(
                        title = obj.getString("title"),
                        path = obj.getString("path"),
                        platform = Platform.valueOf(obj.getString("platform")),
                        // opt* keeps libraries saved by older builds readable.
                        favorite = obj.optBoolean("favorite", false),
                        lastPlayed = obj.optLong("lastPlayed", 0L)
                    )
                )
            }
        } catch (_: Exception) {
        }
        return out
    }

    fun save(context: Context, games: List<GameEntry>) {
        val arr = JSONArray()
        for (game in games) {
            val obj = JSONObject()
            obj.put("title", game.title)
            obj.put("path", game.path)
            obj.put("platform", game.platform.name)
            obj.put("favorite", game.favorite)
            obj.put("lastPlayed", game.lastPlayed)
            arr.put(obj)
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, arr.toString()).apply()
    }

    /** Copies every supported ROM found in the picked folder and its subfolders. */
    fun importFrom(context: Context, treeUri: Uri): Int {
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: return 0
        val romsDir = File(context.filesDir, "roms").apply { mkdirs() }
        val games = load(context)
        var added = 0
        val pending = ArrayDeque<Pair<DocumentFile, String>>()
        pending.addLast(root to "")

        while (pending.isNotEmpty()) {
            val (folder, folderPath) = pending.removeFirst()
            val children = try {
                folder.listFiles()
            } catch (_: Exception) {
                emptyArray<DocumentFile>()
            }
            for (doc in children) {
                val name = doc.name ?: continue
                val relativeName = if (folderPath.isEmpty()) name else "$folderPath/$name"
                if (doc.isDirectory) {
                    pending.addLast(doc to relativeName)
                    continue
                }
                val ext = name.substringAfterLast('.', "").lowercase()
                when (ext) {
                    in romExtensions -> {
                        val relativeFile = relativeName.split('/')
                            .joinToString(File.separator) { sanitize(it) }
                        val dest = File(romsDir, relativeFile)
                        dest.parentFile?.mkdirs()
                        val input = context.contentResolver.openInputStream(doc.uri)
                        if (input == null) continue
                        input.use { source ->
                            dest.outputStream().use { source.copyTo(it) }
                        }
                        if (addEntry(games, dest)) added++
                    }
                    "zip" -> {
                        val parentPath = relativeName.substringBeforeLast('/', "")
                        val destDir = if (parentPath.isEmpty()) {
                            romsDir
                        } else {
                            File(
                                romsDir,
                                parentPath.split('/').joinToString(File.separator) { sanitize(it) }
                            )
                        }
                        destDir.mkdirs()
                        val extracted = unzipFirstRom(context, doc.uri, destDir)
                        if (extracted != null && addEntry(games, extracted)) added++
                    }
                }
            }
        }
        if (added > 0) save(context, games)
        return added
    }

    fun remove(context: Context, entry: GameEntry) {
        save(context, load(context).filterNot { it.path == entry.path })
        try {
            File(entry.path).delete()
        } catch (_: Exception) {
        }
    }

    /** Toggles the favorite flag of a library entry and persists it. */
    fun setFavorite(context: Context, path: String, favorite: Boolean) {
        val games = load(context)
        var changed = false
        for (i in games.indices) {
            if (games[i].path == path) {
                games[i] = games[i].copy(favorite = favorite)
                changed = true
                break
            }
        }
        if (changed) save(context, games)
    }

    /** Records when a game was last started; the Home tab shows recents. */
    fun markPlayed(context: Context, path: String) {
        val games = load(context)
        var changed = false
        for (i in games.indices) {
            if (games[i].path == path) {
                games[i] = games[i].copy(lastPlayed = System.currentTimeMillis())
                changed = true
                break
            }
        }
        if (changed) save(context, games)
    }

    private fun addEntry(games: MutableList<GameEntry>, file: File): Boolean {
        val ext = file.extension.lowercase()
        val platform = Platform.fromExtension(ext) ?: return false
        // Entries already in the library keep their favorite/lastPlayed state.
        if (games.any { it.path == file.absolutePath }) return false
        games.add(GameEntry(file.nameWithoutExtension, file.absolutePath, platform))
        return true
    }

    private fun unzipFirstRom(context: Context, uri: Uri, destDir: File): File? {
        return try {
            val input = context.contentResolver.openInputStream(uri) ?: return null
            input.use { stream ->
                ZipInputStream(stream).use { zip ->
                    var entry = zip.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory) {
                            val name = entry.name.substringAfterLast('/')
                            val ext = name.substringAfterLast('.', "").lowercase()
                            if (Platform.fromExtension(ext) != null) {
                                val dest = File(destDir, sanitize(name))
                                dest.outputStream().use { zip.copyTo(it) }
                                return dest
                            }
                        }
                        entry = zip.nextEntry
                    }
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun sanitize(name: String): String {
        val clean = name.replace(Regex("[^A-Za-z0-9._ ()-]"), "_")
        return if (clean.endsWith(".zip")) clean.dropLast(4) else clean
    }
}
