package com.onememu.app.view

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.onememu.app.data.Platform
import kotlin.math.max
import kotlin.math.min

internal data class OneMEmuRegion(
    val circle: Boolean,
    val cx: Float,
    val cy: Float,
    val radius: Float,
    val rect: RectF?,
    val ids: IntArray
)

internal data class OneMEmuLayout(
    val dpadCx: Float,
    val dpadCy: Float,
    val dpadR: Float,
    val regions: List<OneMEmuRegion>
)

internal class OneMEmuSkinRenderer(context: Context) {
    private val assetManager = context.assets
    private val bitmapCache = HashMap<String, Bitmap>()
    private val destination = RectF()
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val overlayPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private var viewWidth = 0
    private var viewHeight = 0
    private var scale = 1f
    private var currentSpec: SkinSpec? = null
    private var currentBitmap: Bitmap? = null
    var customOverlay: Bitmap? = null
    private var currentDpad: OneMEmuRegion? = null
    private var currentRegions: List<OneMEmuRegion> = emptyList()

    @Volatile
    var isActive: Boolean = false
        private set

    @Volatile
    var screenRect: RectF? = null
        private set

    fun update(width: Int, height: Int, platform: Platform?): OneMEmuLayout? {
        clear()
        if (width <= 0 || height <= 0) return null
        val selected = specFor(platform, height > width) ?: return null
        val decoded = loadBitmap(selected.asset) ?: return null

        viewWidth = width
        viewHeight = height
        scale = min(width.toFloat() / selected.width, height.toFloat() / selected.height)
        val drawnWidth = selected.width * scale
        val drawnHeight = selected.height * scale
        destination.set(
            (width - drawnWidth) / 2f,
            (height - drawnHeight) / 2f,
            (width + drawnWidth) / 2f,
            (height + drawnHeight) / 2f
        )
        currentSpec = selected
        currentBitmap = decoded
        screenRect = mapRect(selected.screen)
        currentDpad = mapRegion(selected.dpad)
        currentRegions = selected.regions.map(::mapRegion)
        val dpad = currentDpad ?: return null
        isActive = true
        return OneMEmuLayout(dpad.cx, dpad.cy, dpad.radius, currentRegions)
    }

    fun clear() {
        isActive = false
        screenRect = null
        currentSpec = null
        currentBitmap = null
        currentDpad = null
        currentRegions = emptyList()
        destination.setEmpty()
    }

    fun draw(canvas: Canvas, pressedIds: Set<Int>) {
        val spec = currentSpec ?: return
        val bitmap = currentBitmap ?: return
        drawBackgroundBars(canvas, spec.background)
        canvas.drawBitmap(bitmap, null, destination, bitmapPaint)
        customOverlay?.let { drawCustomOverlay(canvas, it) }

        val dpad = currentDpad
        if (dpad != null && pressedIds.any { it in BTN_UP..BTN_RIGHT }) {
            overlayPaint.color = 0x33FFFFFF
            val halfThickness = dpad.radius * 0.36f
            canvas.drawRect(
                dpad.cx - dpad.radius, dpad.cy - halfThickness,
                dpad.cx + dpad.radius, dpad.cy + halfThickness, overlayPaint
            )
            canvas.drawRect(
                dpad.cx - halfThickness, dpad.cy - dpad.radius,
                dpad.cx + halfThickness, dpad.cy + dpad.radius, overlayPaint
            )
        }
        currentRegions.forEach { region ->
            if (region.ids.any { pressedIds.contains(it) }) drawPressed(canvas, region)
        }
    }

    private fun drawCustomOverlay(canvas: Canvas, overlay: Bitmap) {
        if (overlay.width <= 0 || overlay.height <= 0 || destination.isEmpty()) return
        val overlayScale = max(
            destination.width() / overlay.width,
            destination.height() / overlay.height
        )
        val drawnWidth = overlay.width * overlayScale
        val drawnHeight = overlay.height * overlayScale
        val overlayDestination = RectF(
            destination.centerX() - drawnWidth / 2f,
            destination.centerY() - drawnHeight / 2f,
            destination.centerX() + drawnWidth / 2f,
            destination.centerY() + drawnHeight / 2f
        )
        val saveCount = canvas.save()
        canvas.clipRect(destination)
        val gameScreen = screenRect
        if (gameScreen != null && !gameScreen.isEmpty()) canvas.clipOutRect(gameScreen)
        canvas.drawBitmap(overlay, null, overlayDestination, bitmapPaint)
        canvas.restoreToCount(saveCount)
    }

    private fun drawBackgroundBars(canvas: Canvas, color: Int) {
        fillPaint.color = color
        if (destination.top > 0f) {
            canvas.drawRect(0f, 0f, viewWidth.toFloat(), destination.top, fillPaint)
        }
        if (destination.bottom < viewHeight.toFloat()) {
            canvas.drawRect(0f, destination.bottom, viewWidth.toFloat(), viewHeight.toFloat(), fillPaint)
        }
        if (destination.left > 0f) {
            canvas.drawRect(0f, destination.top, destination.left, destination.bottom, fillPaint)
        }
        if (destination.right < viewWidth.toFloat()) {
            canvas.drawRect(destination.right, destination.top, viewWidth.toFloat(), destination.bottom, fillPaint)
        }
    }

    private fun drawPressed(canvas: Canvas, region: OneMEmuRegion) {
        overlayPaint.color = 0x66FFFFFF
        val rect = region.rect
        if (region.circle || rect == null) {
            canvas.drawCircle(region.cx, region.cy, region.radius, overlayPaint)
        } else {
            canvas.drawRoundRect(rect, rect.height() / 2f, rect.height() / 2f, overlayPaint)
        }
    }

    private fun loadBitmap(asset: String): Bitmap? {
        bitmapCache[asset]?.let { return it }
        val decoded = assetManager.open(asset).use { BitmapFactory.decodeStream(it) } ?: return null
        bitmapCache[asset] = decoded
        return decoded
    }

    private fun mapRect(source: RectF) = RectF(
        destination.left + source.left * scale,
        destination.top + source.top * scale,
        destination.left + source.right * scale,
        destination.top + source.bottom * scale
    )

    private fun mapRegion(source: OneMEmuRegion): OneMEmuRegion {
        if (!source.circle) {
            return source.copy(rect = source.rect?.let(::mapRect))
        }
        return source.copy(
            cx = destination.left + source.cx * scale,
            cy = destination.top + source.cy * scale,
            radius = source.radius * scale
        )
    }

    private data class SkinSpec(
        val asset: String,
        val width: Int,
        val height: Int,
        val background: Int,
        val screen: RectF,
        val dpad: OneMEmuRegion,
        val regions: List<OneMEmuRegion>
    )

    private companion object {
        const val BTN_B = 0
        const val BTN_Y = 1
        const val BTN_SELECT = 2
        const val BTN_START = 3
        const val BTN_UP = 4
        const val BTN_RIGHT = 7
        const val BTN_A = 8
        const val BTN_X = 9
        const val BTN_L = 10
        const val BTN_R = 11

        fun box(left: Int, top: Int, right: Int, bottom: Int) =
            RectF(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())

        fun circle(id: Int, cx: Int, cy: Int, radius: Int) =
            OneMEmuRegion(true, cx.toFloat(), cy.toFloat(), radius.toFloat(), null, intArrayOf(id))

        fun rect(id: Int, left: Int, top: Int, right: Int, bottom: Int) =
            OneMEmuRegion(false, 0f, 0f, 0f, box(left, top, right, bottom), intArrayOf(id))

        fun spec(
            asset: String,
            width: Int,
            height: Int,
            background: Int,
            screen: RectF,
            dpad: OneMEmuRegion,
            regions: List<OneMEmuRegion>
        ) = SkinSpec(asset, width, height, background, screen, dpad, regions)

        val specs = listOf(
            spec(
                "skins/onememu/snes_portrait.png", 576, 1024,
                Color.rgb(216, 216, 220),
                box(23, 45, 553, 532), circle(-1, 134, 747, 84),
                listOf(
                    circle(BTN_X, 432, 680, 42), circle(BTN_Y, 366, 747, 42),
                    circle(BTN_A, 499, 747, 42), circle(BTN_B, 432, 814, 42),
                    rect(BTN_SELECT, 192, 931, 261, 979), rect(BTN_START, 315, 932, 384, 979),
                    rect(BTN_L, 30, 566, 195, 608), rect(BTN_R, 382, 566, 547, 608)
                )
            ),
            spec(
                "skins/onememu/snes_landscape.png", 1024, 576,
                Color.rgb(216, 216, 220),
                box(258, 26, 767, 425), circle(-1, 126, 288, 82),
                listOf(
                    circle(BTN_X, 899, 222, 42), circle(BTN_Y, 833, 289, 42),
                    circle(BTN_A, 966, 288, 42), circle(BTN_B, 899, 355, 42),
                    rect(BTN_SELECT, 416, 494, 485, 541), rect(BTN_START, 539, 494, 608, 541),
                    rect(BTN_L, 25, 35, 199, 74), rect(BTN_R, 825, 35, 999, 74)
                )
            ),
            spec(
                "skins/onememu/nes_portrait.png", 576, 1024,
                Color.rgb(212, 212, 206),
                box(23, 45, 553, 532), circle(-1, 133, 747, 85),
                listOf(
                    circle(BTN_A, 489, 747, 48), circle(BTN_B, 377, 747, 48),
                    rect(BTN_SELECT, 180, 941, 275, 969), rect(BTN_START, 302, 941, 397, 968)
                )
            ),
            spec(
                "skins/onememu/nes_landscape.png", 1024, 576,
                Color.rgb(212, 212, 206),
                box(258, 26, 767, 425), circle(-1, 126, 288, 82),
                listOf(
                    circle(BTN_A, 955, 289, 48), circle(BTN_B, 843, 289, 48),
                    rect(BTN_SELECT, 404, 504, 499, 531), rect(BTN_START, 526, 505, 621, 531)
                )
            ),
            spec(
                "skins/onememu/gb_portrait.png", 576, 1024,
                Color.rgb(222, 222, 214),
                box(26, 39, 551, 559), circle(-1, 134, 747, 84),
                listOf(
                    circle(BTN_A, 483, 723, 48), circle(BTN_B, 381, 771, 48),
                    rect(BTN_SELECT, 187, 936, 267, 963), rect(BTN_START, 309, 936, 390, 964)
                )
            ),
            spec(
                "skins/onememu/gb_landscape.png", 1024, 576,
                Color.rgb(222, 222, 214),
                box(277, 21, 748, 465), circle(-1, 126, 288, 82),
                listOf(
                    circle(BTN_A, 950, 264, 48), circle(BTN_B, 848, 312, 48),
                    rect(BTN_SELECT, 411, 499, 491, 526), rect(BTN_START, 533, 499, 613, 526)
                )
            ),
            spec(
                "skins/onememu/gbc_portrait.png", 576, 1024,
                Color.rgb(0, 152, 168),
                box(63, 39, 529, 559), circle(-1, 134, 747, 84),
                listOf(
                    circle(BTN_A, 483, 718, 48), circle(BTN_B, 382, 776, 48),
                    rect(BTN_SELECT, 189, 936, 264, 963), rect(BTN_START, 313, 936, 387, 963)
                )
            ),
            spec(
                "skins/onememu/gbc_landscape.png", 1024, 576,
                Color.rgb(0, 152, 168),
                box(298, 21, 759, 465), circle(-1, 126, 288, 82),
                listOf(
                    circle(BTN_A, 949, 259, 48), circle(BTN_B, 848, 318, 48),
                    rect(BTN_SELECT, 413, 499, 487, 525), rect(BTN_START, 536, 499, 611, 525)
                )
            ),
            spec(
                "skins/onememu/gba_portrait.png", 576, 1024,
                Color.rgb(106, 84, 196),
                box(23, 50, 553, 505), circle(-1, 134, 747, 84),
                listOf(
                    circle(BTN_A, 488, 747, 48), circle(BTN_B, 376, 747, 48),
                    circle(BTN_SELECT, 99, 885, 28), circle(BTN_START, 99, 955, 28),
                    rect(BTN_L, 30, 566, 195, 608), rect(BTN_R, 382, 566, 547, 608)
                )
            ),
            spec(
                "skins/onememu/gba_landscape.png", 1024, 576,
                Color.rgb(106, 84, 196),
                box(239, 21, 780, 481), circle(-1, 126, 288, 82),
                listOf(
                    circle(BTN_A, 955, 289, 48), circle(BTN_B, 845, 289, 48),
                    circle(BTN_SELECT, 91, 437, 28), circle(BTN_START, 91, 507, 28),
                    rect(BTN_L, 25, 36, 199, 74), rect(BTN_R, 825, 36, 999, 74)
                )
            )
        )

        fun specFor(platform: Platform?, portrait: Boolean): SkinSpec? {
            if (platform == null) return null
            return specs.firstOrNull { spec ->
                val portraitAsset = spec.asset.endsWith("_portrait.png")
                portraitAsset == portrait && spec.asset.contains("/${platform.name.lowercase()}_")
            }
        }
    }
}
