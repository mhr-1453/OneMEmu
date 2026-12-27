package com.onememu.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.math.min
import kotlin.math.sqrt

private const val RENDER_MAX_DIMENSION = 1280
private const val RENDER_MAX_PIXELS = 2_000_000L

data class CustomSkinMetadata(
    val id: String,
    val name: String,
    val author: String,
    val platform: Platform? = null
)

class CustomSkin(
    val metadata: CustomSkinMetadata,
    val defaultOverlay: File,
    val portraitOverlay: File?,
    val landscapeOverlay: File?
) {
    private val bitmapCache = HashMap<String, Bitmap>()

    fun overlayFor(portrait: Boolean): File? =
        if (portrait) portraitOverlay ?: defaultOverlay else landscapeOverlay ?: defaultOverlay

    fun overlayBitmap(portrait: Boolean): Bitmap? {
        val file = overlayFor(portrait) ?: return null
        val key = file.absolutePath
        bitmapCache[key]?.let { return it }
        val bitmap = decodeRenderBitmap(file) ?: return null
        bitmapCache[key] = bitmap
        return bitmap
    }

    private fun decodeRenderBitmap(file: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sampleSize = 1
        while (needsRenderDownsampling(bounds.outWidth, bounds.outHeight, sampleSize)) {
            sampleSize *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        var bitmap = BitmapFactory.decodeFile(file.absolutePath, options) ?: return null
        val largestDimension = maxOf(bitmap.width, bitmap.height)
        val pixels = bitmap.width.toLong() * bitmap.height
        if (largestDimension > RENDER_MAX_DIMENSION ||
            pixels > RENDER_MAX_PIXELS
        ) {
            val scale = min(
                min(
                    RENDER_MAX_DIMENSION.toFloat() / bitmap.width,
                    RENDER_MAX_DIMENSION.toFloat() / bitmap.height
                ),
                sqrt(RENDER_MAX_PIXELS.toDouble() / pixels).toFloat()
            ).coerceAtMost(1f)
            val scaled = Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true
            )
            if (scaled !== bitmap) bitmap.recycle()
            bitmap = scaled
        }
        return bitmap
    }

    private fun needsRenderDownsampling(width: Int, height: Int, sampleSize: Int): Boolean {
        val divisor = sampleSize.toLong() * sampleSize
        val pixels = width.toLong() * height / divisor
        val largestDimension = maxOf(width, height) / sampleSize
        return largestDimension > RENDER_MAX_DIMENSION ||
            pixels > RENDER_MAX_PIXELS
    }
}

class CustomSkinStore(context: Context) {
    private val appContext = context.applicationContext
    private val root = File(appContext.filesDir, "custom_skins").apply { mkdirs() }
    private val exportRoot = File(appContext.cacheDir, "skin_exports").apply { mkdirs() }

    fun list(): List<CustomSkinMetadata> {
        val directories = root.listFiles() ?: return emptyList()
        return directories
            .filter { it.isDirectory && !it.name.startsWith(".") }
            .mapNotNull { directory -> readSkin(directory, directory.name)?.metadata }
            .sortedBy { it.name.lowercase() }
    }

    fun load(id: String): CustomSkin? = directoryFor(id)?.let { readSkin(it, id) }

    fun importPackage(uri: Uri): CustomSkinMetadata {
        val input = appContext.contentResolver.openInputStream(uri)
            ?: throw IOException("Skin dosyası açılamadı")
        val temporary = File(root, ".import-${UUID.randomUUID()}")
        if (!temporary.mkdirs()) throw IOException("Geçici klasör oluşturulamadı")
        var installed: File? = null
        try {
            input.use { stream ->
                ZipInputStream(stream).use { zip ->
                    val imageExtensions = setOf("png", "webp")
                    val seen = mutableSetOf<String>()
                    var entryCount = 0
                    var totalBytes = 0
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        entryCount += 1
                        if (entryCount > MAX_ENTRIES) throw IOException("Paket çok fazla dosya içeriyor")
                        if (entry.isDirectory) continue
                        val rawName = entry.name
                        if (rawName.contains('\\') || rawName.startsWith("/") || rawName.contains("..")) {
                            continue
                        }
                        val pathParts = rawName.split('/')
                        val name = if (pathParts.size == 2 && pathParts[0].isNotBlank() &&
                            pathParts[0] != "." && pathParts[0] != ".."
                        ) {
                            pathParts[1]
                        } else {
                            rawName
                        }
                        val isMetadata = name == "skin.json"
                        val isImage = (name.substringAfterLast('.', "").lowercase() in imageExtensions) &&
                            !name.contains('/') && !name.contains('\\') && !name.contains("..")
                        if (!isMetadata && !isImage) continue
                        if (!seen.add(name)) throw IOException("Paket içinde tekrar eden dosya var")
                        val destination = File(temporary, name)
                        var entryBytes = 0
                        destination.outputStream().use { output ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                val count = zip.read(buffer)
                                if (count < 0) break
                                entryBytes += count
                                totalBytes += count
                                if (entryBytes > MAX_FILE_BYTES || totalBytes > MAX_PACKAGE_BYTES) {
                                    throw IOException("Skin paketi çok büyük")
                                }
                                output.write(buffer, 0, count)
                            }
                        }
                    }
                }
            }
            readSkin(temporary, temporary.name)
                ?: throw IOException("Geçerli skin.json ve PNG/WebP dosyaları gerekli")
            val finalDirectory = File(root, UUID.randomUUID().toString())
            installed = finalDirectory
            if (!temporary.renameTo(finalDirectory)) {
                throw IOException("Skin paketi saklanamadı")
            }
            return readSkin(finalDirectory, finalDirectory.name)?.metadata
                ?: throw IOException("Skin paketi doğrulanamadı")
        } catch (error: Exception) {
            temporary.deleteRecursively()
            installed?.deleteRecursively()
            if (error is IOException) throw error
            throw IOException("Skin paketi okunamadı", error)
        }
    }

    fun createFromImage(
        uri: Uri,
        platform: Platform? = null,
        aspectRatio: SkinAspectRatio? = null
    ): CustomSkinMetadata {
        val temporary = File(root, ".create-${UUID.randomUUID()}")
        if (!temporary.mkdirs()) throw IOException("Geçici klasör oluşturulamadı")
        var installed: File? = null
        val bitmaps = mutableListOf<Bitmap>()
        try {
            val decoded = decodeForOverlay(uri)
            bitmaps += decoded
            val json = JSONObject()
            json.put("format", 1)
            json.put("name", displayName(uri))
            json.put("author", "")
            if (aspectRatio == null) {
                json.put("overlay", "overlay.png")
                writePngWithSizeLimit(temporary, "overlay.png", decoded, bitmaps)
            } else {
                val portrait = composeOverlay(decoded, aspectRatio, true)
                bitmaps += portrait
                val landscape = composeOverlay(decoded, aspectRatio, false)
                bitmaps += landscape
                json.put("overlay", "overlay.png")
                json.put("portrait", "portrait.png")
                json.put("landscape", "landscape.png")
                val defaultBitmap = if (aspectRatio.width < aspectRatio.height) portrait else landscape
                writePngWithSizeLimit(temporary, "overlay.png", defaultBitmap, bitmaps)
                writePngWithSizeLimit(temporary, "portrait.png", portrait, bitmaps)
                writePngWithSizeLimit(temporary, "landscape.png", landscape, bitmaps)
            }
            platform?.let { json.put("platform", it.name) }
            File(temporary, "skin.json").writeText(json.toString())
            readSkin(temporary, temporary.name)
                ?: throw IOException("Oluşturulan skin doğrulanamadı")
            val finalDirectory = File(root, UUID.randomUUID().toString())
            installed = finalDirectory
            if (!temporary.renameTo(finalDirectory)) {
                throw IOException("Skin paketi saklanamadı")
            }
            return readSkin(finalDirectory, finalDirectory.name)?.metadata
                ?: throw IOException("Skin paketi doğrulanamadı")
        } catch (error: Exception) {
            temporary.deleteRecursively()
            installed?.deleteRecursively()
            if (error is IOException) throw error
            throw IOException("Görsel skin oluşturulamadı", error)
        } finally {
            bitmaps.forEach { it.recycle() }
        }
    }

    fun exportPackage(id: String): File {
        val skin = load(id) ?: throw IllegalArgumentException("Skin bulunamadı")
        val overlayName = imageEntryName("overlay", skin.defaultOverlay)
        val portraitName = skin.portraitOverlay?.let { imageEntryName("portrait", it) }
        val landscapeName = skin.landscapeOverlay?.let { imageEntryName("landscape", it) }
        val json = JSONObject()
        json.put("format", 1)
        json.put("name", skin.metadata.name)
        json.put("author", skin.metadata.author)
        skin.metadata.platform?.let { json.put("platform", it.name) }
        json.put("overlay", overlayName)
        if (portraitName != null) json.put("portrait", portraitName)
        if (landscapeName != null) json.put("landscape", landscapeName)
        val output = File(exportRoot, "skin-${skin.metadata.id}.onememu-skin")
        output.delete()
        output.outputStream().use { fileOutput ->
            ZipOutputStream(fileOutput).use { zip ->
                zip.putNextEntry(ZipEntry("skin.json"))
                zip.write(json.toString().toByteArray())
                zip.closeEntry()
                writeEntry(zip, overlayName, skin.defaultOverlay)
                skin.portraitOverlay?.let { writeEntry(zip, portraitName!!, it) }
                skin.landscapeOverlay?.let { writeEntry(zip, landscapeName!!, it) }
            }
        }
        return output
    }

    fun deletePackage(id: String) {
        directoryFor(id)?.deleteRecursively()
    }

    private fun composeOverlay(
        source: Bitmap,
        ratio: SkinAspectRatio,
        portrait: Boolean
    ): Bitmap {
        val width = if (portrait) 576 else 1024
        val height = if (portrait) 1024 else 576
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        output.eraseColor(0)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val sourceRect = compositionCrop(
            source.width,
            source.height,
            ratio.width / ratio.height,
            width.toFloat() / height
        )
        canvas.drawBitmap(source, sourceRect, Rect(0, 0, width, height), paint)
        return output
    }

    private fun compositionCrop(
        sourceWidth: Int,
        sourceHeight: Int,
        compositionRatio: Float,
        canvasRatio: Float
    ): Rect {
        var left = 0
        var top = 0
        var width = sourceWidth
        var height = sourceHeight
        val sourceRatio = sourceWidth.toFloat() / sourceHeight
        if (sourceRatio > compositionRatio) {
            width = (height * compositionRatio).toInt().coerceIn(1, sourceWidth)
            left = (sourceWidth - width) / 2
        } else {
            height = (width / compositionRatio).toInt().coerceIn(1, sourceHeight)
            top = (sourceHeight - height) / 2
        }
        val composedRatio = width.toFloat() / height
        if (composedRatio > canvasRatio) {
            val croppedWidth = (height * canvasRatio).toInt().coerceIn(1, width)
            left += (width - croppedWidth) / 2
            width = croppedWidth
        } else {
            val croppedHeight = (width / canvasRatio).toInt().coerceIn(1, height)
            top += (height - croppedHeight) / 2
            height = croppedHeight
        }
        return Rect(left, top, left + width, top + height)
    }

    private fun writePngWithSizeLimit(
        directory: File,
        name: String,
        source: Bitmap,
        bitmaps: MutableList<Bitmap>
    ) {
        var current = source
        while (true) {
            val bytes = encodePng(current)
            if (bytes.size <= MAX_FILE_BYTES) {
                File(directory, name).writeBytes(bytes)
                return
            }
            if (maxOf(current.width, current.height) <= 512) {
                throw IOException("Görsel PNG boyutu çok büyük")
            }
            val scaled = Bitmap.createScaledBitmap(
                current,
                (current.width * 0.75f).toInt().coerceAtLeast(1),
                (current.height * 0.75f).toInt().coerceAtLeast(1),
                true
            )
            if (scaled === current) throw IOException("Görsel PNG boyutu çok büyük")
            bitmaps += scaled
            current = scaled
        }
    }

    private fun encodePng(bitmap: Bitmap): ByteArray {
        val output = ByteArrayOutputStream()
        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) {
            throw IOException("Görsel PNG’ye çevrilemedi")
        }
        return output.toByteArray()
    }

    private fun decodeForOverlay(uri: Uri): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        appContext.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        } ?: throw IOException("Görsel açılamadı")
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw IOException("Geçersiz görsel")
        }
        var sampleSize = 1
        while (needsDownsampling(bounds.outWidth, bounds.outHeight, sampleSize)) {
            sampleSize *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        var bitmap = appContext.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: throw IOException("Görsel okunamadı")
        val largestDimension = maxOf(bitmap.width, bitmap.height)
        val pixels = bitmap.width.toLong() * bitmap.height
        if (largestDimension > MAX_IMAGE_DIMENSION || pixels > MAX_IMAGE_PIXELS) {
            val scale = min(
                min(
                    MAX_IMAGE_DIMENSION.toFloat() / bitmap.width,
                    MAX_IMAGE_DIMENSION.toFloat() / bitmap.height
                ),
                sqrt(MAX_IMAGE_PIXELS.toDouble() / pixels).toFloat()
            ).coerceAtMost(1f)
            val scaled = Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true
            )
            if (scaled !== bitmap) bitmap.recycle()
            bitmap = scaled
        }
        return bitmap
    }

    private fun needsDownsampling(width: Int, height: Int, sampleSize: Int): Boolean {
        val divisor = sampleSize.toLong() * sampleSize
        val pixels = width.toLong() * height / divisor
        val largestDimension = maxOf(width, height) / sampleSize
        return largestDimension > MAX_IMAGE_DIMENSION || pixels > MAX_IMAGE_PIXELS
    }

    private fun displayName(uri: Uri): String {
        var name: String? = null
        appContext.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) name = cursor.getString(0)
        }
        return name?.substringBeforeLast('.')
            ?.filter { !it.isISOControl() }
            ?.trim()
            ?.take(80)
            ?.ifBlank { "Benim Skinim" }
            ?: "Benim Skinim"
    }

    private fun readSkin(directory: File, id: String): CustomSkin? {
        return try {
            val json = JSONObject(File(directory, "skin.json").readText())
            if (json.optInt("format") != 1) return null
            val name = json.optString("name", "Özel Skin")
                .filter { !it.isISOControl() }.trim().take(80).ifBlank { "Özel Skin" }
            val author = json.optString("author", "")
                .filter { !it.isISOControl() }.trim().take(80)
            val platformName = json.optString("platform", "").uppercase()
            val platform = Platform.entries.firstOrNull { it.name == platformName }
            val defaultFile = imageFile(directory, json.optString("overlay", "overlay.png")) ?: return null
            val portraitName = json.optString("portrait", "")
            val portraitFile = if (portraitName.isBlank()) {
                null
            } else {
                imageFile(directory, portraitName)
            }
            val landscapeName = json.optString("landscape", "")
            val landscapeFile = if (landscapeName.isBlank()) {
                null
            } else {
                imageFile(directory, landscapeName)
            }
            CustomSkin(
                CustomSkinMetadata(id, name, author, platform),
                defaultFile,
                portraitFile,
                landscapeFile
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun imageFile(directory: File, name: String): File? {
        if (name.isBlank() || name.contains("..") || name.contains('/') || name.contains('\\')) {
            return null
        }
        val canonicalDirectory = directory.canonicalFile
        val file = File(canonicalDirectory, name).canonicalFile
        if (file.parentFile != canonicalDirectory ||
            (file.extension.lowercase() != "png" && file.extension.lowercase() != "webp") || !file.isFile ||
            file.length() > MAX_FILE_BYTES
        ) {
            return null
        }
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, options)
        if (options.outWidth <= 0 || options.outHeight <= 0 ||
            (options.outMimeType != "image/png" && options.outMimeType != "image/webp")
        ) {
            return null
        }
        if (options.outWidth > MAX_IMAGE_DIMENSION || options.outHeight > MAX_IMAGE_DIMENSION ||
            options.outWidth.toLong() * options.outHeight > MAX_IMAGE_PIXELS
        ) {
            return null
        }
        return file
    }

    private fun directoryFor(id: String): File? {
        if (!ID_PATTERN.matches(id)) return null
        val canonicalRoot = root.canonicalFile
        val directory = File(canonicalRoot, id).canonicalFile
        return if (directory.parentFile == canonicalRoot) directory else null
    }

    private fun imageEntryName(base: String, file: File): String =
        "$base.${file.extension.lowercase()}"

    private fun writeEntry(zip: ZipOutputStream, name: String, file: File) {
        zip.putNextEntry(ZipEntry(name))
        file.inputStream().use { it.copyTo(zip) }
        zip.closeEntry()
    }

    private companion object {
        const val MAX_ENTRIES = 32
        const val MAX_FILE_BYTES = 8 * 1024 * 1024
        const val MAX_PACKAGE_BYTES = 32 * 1024 * 1024
        const val MAX_IMAGE_DIMENSION = 2048
        const val MAX_IMAGE_PIXELS = 4_000_000L
        val ID_PATTERN = Regex("[A-Za-z0-9_-]{1,80}")
    }
}
