package com.onememu.app.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import com.onememu.app.data.GamepadSkin
import com.onememu.app.data.Platform
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Console-specific touch controller layouts with diagonal D-pad support,
 * START/SELECT pills and platform-specific face buttons and shoulders.
 * Reports the libretro joypad bitmask through [onMaskChange].
 */
class TouchControllerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private companion object {
        // RETRO_DEVICE_ID_JOYPAD_* values
        const val BTN_B = 0
        const val BTN_Y = 1
        const val BTN_SELECT = 2
        const val BTN_START = 3
        const val BTN_UP = 4
        const val BTN_DOWN = 5
        const val BTN_LEFT = 6
        const val BTN_RIGHT = 7
        const val BTN_A = 8
        const val BTN_X = 9
        const val BTN_L = 10
        const val BTN_R = 11
    }

    var onMaskChange: ((Int) -> Unit)? = null

    /** Set from the Settings screen; false disables button haptics. */
    var hapticsEnabled = true

    var platform: Platform? = null
        set(value) {
            if (field != value) {
                field = value
                updateLayout()
            }
        }

    var skin: GamepadSkin = GamepadSkin.AUTO
        set(value) {
            if (field != value) {
                field = value
                updateLayout()
            }
        }

    private val oneMEmuRenderer = OneMEmuSkinRenderer(context)

    fun currentScreenRect(): RectF? =
        if (skin == GamepadSkin.ONEMEMU && oneMEmuRenderer.isActive) {
            oneMEmuRenderer.screenRect?.let { RectF(it) }
        } else {
            null
        }

    private enum class FaceLayout { DIAMOND, NES, GAMEBOY, GBC, GBA }

    private data class FaceButton(
        val label: String,
        val id: Int,
        val cx: Float,
        val cy: Float,
        val color: Int
    )

    private var faceButtons: List<FaceButton> = emptyList()
    private var viewWidth = 0
    private var viewHeight = 0

    private val automaticSkin: Boolean
        get() = skin == GamepadSkin.AUTO ||
            (skin == GamepadSkin.ONEMEMU && !oneMEmuRenderer.isActive)

    private val faceLayout: FaceLayout
        get() = when {
            !automaticSkin -> FaceLayout.DIAMOND
            platform == Platform.NES -> FaceLayout.NES
            platform == Platform.GB -> FaceLayout.GAMEBOY
            platform == Platform.GBC -> FaceLayout.GBC
            platform == Platform.GBA -> FaceLayout.GBA
            else -> FaceLayout.DIAMOND
        }

    private val showShoulders: Boolean
        get() = faceLayout == FaceLayout.DIAMOND || faceLayout == FaceLayout.GBA

    private val neon: Boolean
        get() = when (skin) {
            GamepadSkin.NEON -> true
            GamepadSkin.CLASSIC -> false
            GamepadSkin.ONEMEMU -> automaticSkin
            GamepadSkin.AUTO -> platform == null || platform == Platform.SNES || platform == Platform.GBA
        }

    private val accentColor: Int
        get() = when {
            skin == GamepadSkin.CLASSIC -> 0x99FFFFFF.toInt()
            skin == GamepadSkin.NEON -> 0xFF8B78FF.toInt()
            else -> when (platform) {
                Platform.NES -> 0xFFE4573C.toInt()
                Platform.SNES -> 0xFF9F8CFF.toInt()
                Platform.GB -> 0xFF92C83E.toInt()
                Platform.GBC -> 0xFF9F8CFF.toInt()
                Platform.GBA -> 0xFF4A90D9.toInt()
                null -> 0xFF8B78FF.toInt()
            }
        }

    private var mask = 0
    private val pressedIds = HashSet<Int>()

    // Geometry
    private var dpadCx = 0f
    private var dpadCy = 0f
    private var dpadR = 0f
    private var dpadThick = 0f
    private var abxyCx = 0f
    private var abxyCy = 0f
    private var abxyR = 0f
    private var abxyOff = 0f
    private val shoulderL = RectF()
    private val shoulderR = RectF()
    private val pillSelect = RectF()
    private val pillStart = RectF()
    private val dpadHorizontal = RectF()
    private val dpadVertical = RectF()
    private val arrowPath = Path()

    // Paints
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private class Region(
        val circle: Boolean,
        val cx: Float,
        val cy: Float,
        val radius: Float,
        val rect: RectF?,
        val ids: IntArray
    )

    // Regions are only built in onSizeChanged; every entry point below guards
    // against touches/draws arriving before the first layout pass.
    private lateinit var regions: List<Region>
    private lateinit var dpadRegion: Region
    private val pointerRegions = HashMap<Int, Region?>()
    private val pointerDpadIds = HashMap<Int, IntArray>()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        viewWidth = w
        viewHeight = h
        updateLayout()
    }

    private fun updateLayout() {
        if (viewWidth <= 0 || viewHeight <= 0) return
        if (skin == GamepadSkin.ONEMEMU) {
            val layout = oneMEmuRenderer.update(viewWidth, viewHeight, platform)
            if (layout != null) {
                dpadCx = layout.dpadCx
                dpadCy = layout.dpadCy
                dpadR = layout.dpadR
                dpadRegion = Region(true, dpadCx, dpadCy, dpadR * 1.22f, null, IntArray(0))
                regions = mutableListOf<Region>().apply {
                    add(dpadRegion)
                    layout.regions.forEach { region ->
                        add(Region(region.circle, region.cx, region.cy, region.radius, region.rect, region.ids))
                    }
                }
                return
            }
        } else {
            oneMEmuRenderer.clear()
        }
        val fw = viewWidth.toFloat()
        val fh = viewHeight.toFloat()
        val u = minOf(fw, fh) / 360f

        val portrait = fh > fw
        val bottomOffset = if (portrait) 70f * u else 30f * u
        val sideOffset = if (portrait) 20f * u else 42f * u
        val dpadMargin = if (portrait) 30f * u else 42f * u

        dpadR = 64f * u
        dpadThick = 30f * u
        dpadCx = dpadR + dpadMargin
        dpadCy = fh - dpadR - bottomOffset

        abxyR = 32f * u
        abxyOff = if (portrait) 48f * u else 58f * u
        abxyCx = fw - abxyR - abxyOff - sideOffset
        abxyCy = fh - abxyR - abxyOff - bottomOffset

        val shoulderW = 132f * u
        val shoulderH = 30f * u
        val shoulderY = 12f * u
        val shoulderX = 18f * u
        shoulderL.set(shoulderX, shoulderY, shoulderX + shoulderW, shoulderY + shoulderH)
        shoulderR.set(fw - shoulderX - shoulderW, shoulderY, fw - shoulderX, shoulderY + shoulderH)

        val pillW = 76f * u
        val pillH = 26f * u
        val pillY = fh - pillH - 14f * u
        val gap = 22f * u
        pillSelect.set(fw / 2f - gap - pillW, pillY, fw / 2f - gap, pillY + pillH)
        pillStart.set(fw / 2f + gap, pillY, fw / 2f + gap + pillW, pillY + pillH)

        val half = dpadThick / 2f
        dpadHorizontal.set(dpadCx - dpadR, dpadCy - half, dpadCx + dpadR, dpadCy + half)
        dpadVertical.set(dpadCx - half, dpadCy - dpadR, dpadCx + half, dpadCy + dpadR)
        textPaint.textSize = 10f * u
        strokePaint.strokeWidth = 3f * u

        faceButtons = when (faceLayout) {
            FaceLayout.DIAMOND -> listOf(
                FaceButton("A", BTN_A, abxyCx + abxyOff, abxyCy, buttonColor("A", 0xFFFF5A52.toInt())),
                FaceButton("B", BTN_B, abxyCx, abxyCy + abxyOff, buttonColor("B", 0xFFFFC93C.toInt())),
                FaceButton("X", BTN_X, abxyCx, abxyCy - abxyOff, buttonColor("X", 0xFF5B9BFF.toInt())),
                FaceButton("Y", BTN_Y, abxyCx - abxyOff, abxyCy, buttonColor("Y", 0xFF54D176.toInt()))
            )
            FaceLayout.NES -> listOf(
                FaceButton("B", BTN_B, abxyCx - abxyOff * 0.55f, abxyCy + abxyOff * 0.35f, buttonColor("B", 0xFFF2F4FA.toInt())),
                FaceButton("A", BTN_A, abxyCx + abxyOff * 0.55f, abxyCy - abxyOff * 0.35f, buttonColor("A", 0xFFE4573C.toInt()))
            )
            FaceLayout.GAMEBOY -> listOf(
                FaceButton("B", BTN_B, abxyCx - abxyOff * 0.45f, abxyCy + abxyOff * 0.45f, buttonColor("B", 0xFF35B5AC.toInt())),
                FaceButton("A", BTN_A, abxyCx + abxyOff * 0.45f, abxyCy - abxyOff * 0.45f, buttonColor("A", 0xFF92C83E.toInt()))
            )
            FaceLayout.GBC -> listOf(
                FaceButton("B", BTN_B, abxyCx - abxyOff * 0.55f, abxyCy + abxyOff * 0.45f, buttonColor("B", 0xFF5B9BFF.toInt())),
                FaceButton("A", BTN_A, abxyCx + abxyOff * 0.55f, abxyCy - abxyOff * 0.45f, buttonColor("A", 0xFF9F8CFF.toInt()))
            )
            FaceLayout.GBA -> listOf(
                FaceButton("B", BTN_B, abxyCx - abxyOff * 0.35f, abxyCy + abxyOff * 0.60f, buttonColor("B", 0xFFFF5A52.toInt())),
                FaceButton("A", BTN_A, abxyCx + abxyOff * 0.35f, abxyCy - abxyOff * 0.60f, buttonColor("A", 0xFF9F8CFF.toInt()))
            )
        }

        dpadRegion = Region(true, dpadCx, dpadCy, dpadR * 1.22f, null, IntArray(0))
        val nextRegions = mutableListOf<Region>()
        nextRegions += dpadRegion
        faceButtons.forEach { button ->
            nextRegions += Region(true, button.cx, button.cy, abxyR, null, intArrayOf(button.id))
        }
        nextRegions += Region(false, 0f, 0f, 0f, pillSelect, intArrayOf(BTN_SELECT))
        nextRegions += Region(false, 0f, 0f, 0f, pillStart, intArrayOf(BTN_START))
        if (showShoulders) {
            nextRegions += Region(false, 0f, 0f, 0f, shoulderL, intArrayOf(BTN_L))
            nextRegions += Region(false, 0f, 0f, 0f, shoulderR, intArrayOf(BTN_R))
        }
        regions = nextRegions
    }

    private fun buttonColor(label: String, fallback: Int): Int {
        if (!automaticSkin) return fallback
        return when (platform) {
            Platform.NES -> if (label == "A") 0xFFE4573C.toInt() else 0xFFF2F4FA.toInt()
            Platform.SNES -> when (label) {
                "A" -> 0xFF9F8CFF.toInt()
                "B" -> 0xFFFF5A52.toInt()
                "X" -> 0xFF5B9BFF.toInt()
                else -> 0xFF54D176.toInt()
            }
            Platform.GB -> if (label == "A") 0xFF92C83E.toInt() else 0xFF35B5AC.toInt()
            Platform.GBC -> if (label == "A") 0xFF9F8CFF.toInt() else 0xFF5B9BFF.toInt()
            Platform.GBA -> if (label == "A") 0xFF9F8CFF.toInt() else 0xFFFF5A52.toInt()
            null -> fallback
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!::regions.isInitialized) return
        if (skin == GamepadSkin.ONEMEMU && oneMEmuRenderer.isActive) {
            oneMEmuRenderer.draw(canvas, pressedIds)
            return
        }
        if (showShoulders) {
            drawShoulder(canvas, shoulderL, "L", BTN_L)
            drawShoulder(canvas, shoulderR, "R", BTN_R)
        }
        drawPill(canvas, pillSelect, "SELECT", BTN_SELECT)
        drawPill(canvas, pillStart, "START", BTN_START)
        drawDpad(canvas)
        faceButtons.forEach { button ->
            drawRoundButton(canvas, button.cx, button.cy, button.label, button.color, button.id)
        }
    }

    private fun drawDpad(canvas: Canvas) {
        if (automaticSkin) {
            drawDeltaDpad(canvas)
            return
        }
        val half = dpadThick / 2f
        val rr = half * 0.9f
        val styled = neon || automaticSkin
        fillPaint.color = if (styled) 0xB3111827.toInt() else TRANSLUCENT_FILL.toInt()
        canvas.drawRoundRect(dpadHorizontal, rr, rr, fillPaint)
        canvas.drawRoundRect(dpadVertical, rr, rr, fillPaint)
        strokePaint.color = if (styled || automaticSkin) accentColor else 0x99FFFFFF.toInt()
        canvas.drawRoundRect(dpadHorizontal, rr, rr, strokePaint)
        canvas.drawRoundRect(dpadVertical, rr, rr, strokePaint)
        drawArrow(canvas, 0f, -1f, BTN_UP)
        drawArrow(canvas, 0f, 1f, BTN_DOWN)
        drawArrow(canvas, -1f, 0f, BTN_LEFT)
        drawArrow(canvas, 1f, 0f, BTN_RIGHT)
        if (styled || automaticSkin) {
            fillPaint.color = accentColor
            canvas.drawCircle(dpadCx, dpadCy, dpadThick * 0.22f, fillPaint)
        }
    }

    private fun drawDeltaDpad(canvas: Canvas) {
        drawDeltaArrow(canvas, 0f, -1f, BTN_UP)
        drawDeltaArrow(canvas, 0f, 1f, BTN_DOWN)
        drawDeltaArrow(canvas, -1f, 0f, BTN_LEFT)
        drawDeltaArrow(canvas, 1f, 0f, BTN_RIGHT)
    }

    private fun drawDeltaArrow(canvas: Canvas, dx: Float, dy: Float, id: Int) {
        val tipX = dpadCx + dx * dpadR * 0.82f
        val tipY = dpadCy + dy * dpadR * 0.82f
        val baseX = dpadCx + dx * dpadR * 0.20f
        val baseY = dpadCy + dy * dpadR * 0.20f
        val backX = dpadCx + dx * dpadR * 0.12f
        val backY = dpadCy + dy * dpadR * 0.12f
        val px = -dy * dpadThick * 0.48f
        val py = dx * dpadThick * 0.48f
        arrowPath.reset()
        arrowPath.moveTo(tipX, tipY)
        arrowPath.lineTo(baseX + px, baseY + py)
        arrowPath.lineTo(backX + px * 0.65f, backY + py * 0.65f)
        arrowPath.lineTo(backX - px * 0.65f, backY - py * 0.65f)
        arrowPath.lineTo(baseX - px, baseY - py)
        arrowPath.close()
        val pressed = id in pressedIds
        fillPaint.color = if (pressed) accentColor else 0x66FFFFFF.toInt()
        canvas.drawPath(arrowPath, fillPaint)
        strokePaint.color = if (pressed) Color.WHITE else 0x66000000.toInt()
        canvas.drawPath(arrowPath, strokePaint)
    }

    private fun drawArrow(canvas: Canvas, dx: Float, dy: Float, id: Int) {
        val tipX = dpadCx + dx * dpadR * 0.66f
        val tipY = dpadCy + dy * dpadR * 0.66f
        val baseX = dpadCx + dx * dpadR * 0.28f
        val baseY = dpadCy + dy * dpadR * 0.28f
        val px = -dy * dpadThick * 0.26f
        val py = dx * dpadThick * 0.26f
        arrowPath.reset()
        arrowPath.moveTo(tipX, tipY)
        arrowPath.lineTo(baseX + px, baseY + py)
        arrowPath.lineTo(baseX - px, baseY - py)
        arrowPath.close()
        val styled = neon || automaticSkin
        fillPaint.color = when {
            id in pressedIds && styled -> accentColor
            id in pressedIds -> 0xAAFFFFFF.toInt()
            styled || automaticSkin -> 0xFFB8C3D6.toInt()
            else -> 0x66FFFFFF.toInt()
        }
        canvas.drawPath(arrowPath, fillPaint)
    }

    private fun drawRoundButton(canvas: Canvas, cx: Float, cy: Float, label: String, color: Int, id: Int) {
        val pressed = id in pressedIds
        if (automaticSkin) {
            fillPaint.color = if (pressed) color else 0x66FFFFFF.toInt()
            canvas.drawCircle(cx, cy, abxyR, fillPaint)
            strokePaint.color = if (pressed) Color.WHITE else 0x66000000.toInt()
            canvas.drawCircle(cx, cy, abxyR, strokePaint)
            textPaint.color = 0xFF222222.toInt()
            val ty = cy - (textPaint.ascent() + textPaint.descent()) / 2f
            canvas.drawText(label, cx, ty, textPaint)
            return
        }
        if (neon) {
            fillPaint.color = if (pressed) color else 0x334D4D6B.toInt()
            canvas.drawCircle(cx, cy, abxyR + abxyR * 0.14f, fillPaint)
        }
        fillPaint.color = when {
            pressed && neon -> color
            pressed -> 0xB3FFFFFF.toInt()
            neon -> 0xB3111827.toInt()
            else -> TRANSLUCENT_FILL.toInt()
        }
        canvas.drawCircle(cx, cy, abxyR, fillPaint)
        strokePaint.color = when {
            pressed -> Color.WHITE
            neon -> color
            else -> 0x99FFFFFF.toInt()
        }
        canvas.drawCircle(cx, cy, abxyR, strokePaint)
        textPaint.color = when {
            pressed -> 0xFF16161E.toInt()
            neon -> Color.WHITE
            else -> color
        }
        val ty = cy - (textPaint.ascent() + textPaint.descent()) / 2f
        canvas.drawText(label, cx, ty, textPaint)
    }

    private fun drawDeltaPill(canvas: Canvas, rect: RectF, label: String, id: Int) {
        val pressed = id in pressedIds
        val rr = rect.height() / 2f
        fillPaint.color = if (pressed) accentColor else 0x66FFFFFF.toInt()
        canvas.drawRoundRect(rect, rr, rr, fillPaint)
        strokePaint.color = if (pressed) Color.WHITE else 0x66000000.toInt()
        canvas.drawRoundRect(rect, rr, rr, strokePaint)
        textPaint.color = 0xFF222222.toInt()
        val ty = rect.centerY() - (textPaint.ascent() + textPaint.descent()) / 2f
        canvas.drawText(label, rect.centerX(), ty, textPaint)
    }

    private fun drawDeltaShoulder(canvas: Canvas, rect: RectF, label: String, id: Int) {
        val pressed = id in pressedIds
        val radius = rect.height() * 0.65f
        fillPaint.color = if (pressed) accentColor else 0x66FFFFFF.toInt()
        canvas.drawCircle(rect.centerX(), rect.centerY(), radius, fillPaint)
        strokePaint.color = if (pressed) Color.WHITE else 0x66000000.toInt()
        canvas.drawCircle(rect.centerX(), rect.centerY(), radius, strokePaint)
        textPaint.color = 0xFF222222.toInt()
        val ty = rect.centerY() - (textPaint.ascent() + textPaint.descent()) / 2f
        canvas.drawText(label, rect.centerX(), ty, textPaint)
    }

    private fun drawShoulder(canvas: Canvas, rect: RectF, label: String, id: Int) {
        if (automaticSkin) {
            drawDeltaShoulder(canvas, rect, label, id)
            return
        }
        val pressed = id in pressedIds
        val rr = rect.height() / 2f
        fillPaint.color = when {
            pressed && (neon || automaticSkin) -> accentColor
            pressed -> 0xB3FFFFFF.toInt()
            neon || automaticSkin -> 0xB3111827.toInt()
            else -> 0x40000000.toInt()
        }
        canvas.drawRoundRect(rect, rr, rr, fillPaint)
        strokePaint.color = if (neon || automaticSkin) accentColor else 0x99FFFFFF.toInt()
        canvas.drawRoundRect(rect, rr, rr, strokePaint)
        textPaint.color = if (pressed) 0xFF16161E.toInt() else Color.WHITE
        val ty = rect.centerY() - (textPaint.ascent() + textPaint.descent()) / 2f
        canvas.drawText(label, rect.centerX(), ty, textPaint)
    }

    private fun drawPill(canvas: Canvas, rect: RectF, label: String, id: Int) {
        if (automaticSkin) {
            drawDeltaPill(canvas, rect, label, id)
            return
        }
        val pressed = id in pressedIds
        val rr = rect.height() / 2f
        fillPaint.color = when {
            pressed && (neon || automaticSkin) -> accentColor
            pressed -> 0xB3FFFFFF.toInt()
            neon || automaticSkin -> 0xB3111827.toInt()
            else -> 0x40000000.toInt()
        }
        canvas.drawRoundRect(rect, rr, rr, fillPaint)
        strokePaint.color = if (neon || automaticSkin) accentColor else 0x99FFFFFF.toInt()
        canvas.drawRoundRect(rect, rr, rr, strokePaint)
        textPaint.color = if (pressed) 0xFF16161E.toInt() else Color.WHITE
        val ty = rect.centerY() - (textPaint.ascent() + textPaint.descent()) / 2f
        canvas.drawText(label, rect.centerX(), ty, textPaint)
    }

    @Suppress("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val previousMask = mask
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = event.actionIndex
                assign(event.getPointerId(i), event.getX(i), event.getY(i))
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    assign(event.getPointerId(i), event.getX(i), event.getY(i))
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                unassign(event.getPointerId(event.actionIndex))
            }
            MotionEvent.ACTION_CANCEL -> {
                for (id in pointerRegions.keys.toList()) unassign(id)
            }
        }
        if (mask != previousMask) invalidate()
        return true
    }

    private fun regionAt(x: Float, y: Float): Region? {
        if (!::regions.isInitialized) return null
        for (region in regions) {
            val rect = region.rect
            if (rect != null && rect.contains(x, y)) return region
        }
        for (region in regions) {
            if (region.circle && hypot(x - region.cx, y - region.cy) <= region.radius * 1.2f) return region
        }
        return null
    }

    private fun assign(pointerId: Int, x: Float, y: Float) {
        // dpadRegion is read below even when nothing is hit; touch events can
        // (in theory) arrive before onSizeChanged ran, and reading an
        // uninitialized lateinit property would crash the app.
        if (!::regions.isInitialized || !::dpadRegion.isInitialized) return
        val region = regionAt(x, y)
        val ids: IntArray = when {
            region == null -> IntArray(0)
            region === dpadRegion -> dpadIdsFor(x, y)
            else -> region.ids
        }
        val prev = pointerRegions[pointerId]
        if (prev === region && region !== dpadRegion) return
        if (prev === region && region === dpadRegion) {
            val prevIds = pointerDpadIds[pointerId] ?: IntArray(0)
            if (prevIds.contentEquals(ids)) return
            prevIds.forEach(::release)
            pointerDpadIds[pointerId] = ids
            ids.forEach(::press)
            return
        }
        if (prev != null) {
            val prevIds = if (prev === dpadRegion) {
                pointerDpadIds.remove(pointerId) ?: IntArray(0)
            } else {
                prev.ids
            }
            prevIds.forEach(::release)
        }
        pointerRegions[pointerId] = region
        if (region === dpadRegion) pointerDpadIds[pointerId] = ids
        ids.forEach(::press)
    }

    private fun unassign(pointerId: Int) {
        val prev = pointerRegions.remove(pointerId) ?: return
        if (!::dpadRegion.isInitialized) return
        val ids = if (prev === dpadRegion) {
            pointerDpadIds.remove(pointerId) ?: IntArray(0)
        } else {
            prev.ids
        }
        ids.forEach(::release)
    }

    /** 8-way D-pad with generous diagonal sectors, like Delta. */
    private fun dpadIdsFor(x: Float, y: Float): IntArray {
        val dx = x - dpadCx
        val dy = y - dpadCy
        if (hypot(dx, dy) < dpadR * 0.22f) return IntArray(0)
        val deg = (Math.toDegrees(atan2(-dy.toDouble(), dx.toDouble())) + 360.0 + 22.5) % 360.0
        return when ((deg / 45.0).toInt() % 8) {
            0 -> intArrayOf(BTN_RIGHT)
            1 -> intArrayOf(BTN_UP, BTN_RIGHT)
            2 -> intArrayOf(BTN_UP)
            3 -> intArrayOf(BTN_UP, BTN_LEFT)
            4 -> intArrayOf(BTN_LEFT)
            5 -> intArrayOf(BTN_DOWN, BTN_LEFT)
            6 -> intArrayOf(BTN_DOWN)
            else -> intArrayOf(BTN_DOWN, BTN_RIGHT)
        }
    }

    private fun press(id: Int) {
        if (pressedIds.add(id)) {
            mask = mask or (1 shl id)
            onMaskChange?.invoke(mask)
            if (hapticsEnabled) {
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            }
        }
    }

    private fun release(id: Int) {
        if (pressedIds.remove(id)) {
            mask = mask and (1 shl id).inv()
            onMaskChange?.invoke(mask)
        }
    }

    private val TRANSLUCENT_FILL = 0x4D000000
}
