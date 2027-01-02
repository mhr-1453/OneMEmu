package com.onememu.app.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Region as AndroidRegion
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import com.onememu.app.data.GamepadSkin
import com.onememu.app.data.Platform
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Console-specific touch controller layouts with a cross-shaped D-pad,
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
                invalidate()
            }
        }

    var skin: GamepadSkin = GamepadSkin.ONEMEMU
        set(value) {
            if (field != value) {
                field = value
                updateLayout()
                invalidate()
            }
        }

    var tvMode: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                updateLayout()
                invalidate()
            }
        }

    private val oneMEmuRenderer = OneMEmuSkinRenderer(context)

    fun currentScreenRect(): RectF? {
        if (skin == GamepadSkin.ONEMEMU && oneMEmuRenderer.isActive) {
            return oneMEmuRenderer.screenRect?.let { RectF(it) }
        }
        if (tvMode && viewWidth > 0 && viewHeight > 0 && viewWidth >= viewHeight) {
            val width = minOf(viewWidth.toFloat(), viewHeight.toFloat() * 16f / 9f)
            val height = width * 9f / 16f
            val left = (viewWidth - width) / 2f
            val top = (viewHeight - height) / 2f
            return RectF(left, top, left + width, top + height)
        }
        if (skin == GamepadSkin.CLASSIC && viewWidth > 0 && viewHeight > viewWidth) {
            val u = minOf(viewWidth.toFloat(), viewHeight.toFloat()) / 360f
            val bottomReserve = 260f * u
            return RectF(
                0f,
                0f,
                viewWidth.toFloat(),
                (viewHeight - bottomReserve).coerceAtLeast(viewWidth.toFloat())
            )
        }
        return null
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
    private val density = resources.displayMetrics.density

    private val faceLayout: FaceLayout
        get() = when (platform) {
            Platform.NES -> FaceLayout.NES
            Platform.GB -> FaceLayout.GAMEBOY
            Platform.GBC -> FaceLayout.GBC
            Platform.GBA -> FaceLayout.GBA
            else -> FaceLayout.DIAMOND
        }

    private val showShoulders: Boolean
        get() = faceLayout == FaceLayout.DIAMOND || faceLayout == FaceLayout.GBA

    private val neon: Boolean
        get() = skin == GamepadSkin.NEON

    private val classic: Boolean
        get() = skin == GamepadSkin.CLASSIC

    private val squareDpad: Boolean
        get() = classic && !tvMode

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
    private val dpadUp = RectF()
    private val dpadDown = RectF()
    private val dpadLeft = RectF()
    private val dpadRight = RectF()
    private val dpadUpPath = Path()
    private val dpadDownPath = Path()
    private val dpadLeftPath = Path()
    private val dpadRightPath = Path()
    private val dpadUpHit = AndroidRegion()
    private val dpadDownHit = AndroidRegion()
    private val dpadLeftHit = AndroidRegion()
    private val dpadRightHit = AndroidRegion()
    private val dpadHitClip = AndroidRegion()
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
                dpadThick = dpadR * 0.72f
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
        val classicPortrait = portrait && classic
        val classicPortraitShift = if (classicPortrait) 40f * u else 0f
        val bottomOffset = (if (portrait) 70f * u else 30f * u) + classicPortraitShift
        val sideOffset = when {
            classicPortrait -> 12f * u
            portrait -> 20f * u
            else -> 42f * u
        }
        val dpadMargin = when {
            classicPortrait -> 24f * u
            portrait -> 30f * u
            else -> 42f * u
        }

        dpadR = when {
            classicPortrait -> 68f * u
            classic -> 68f * u
            else -> 64f * u
        }
        dpadThick = when {
            classicPortrait -> 38f * u
            classic -> 34f * u
            else -> 30f * u
        }
        dpadCx = dpadR + dpadMargin
        dpadCy = fh - dpadR - bottomOffset

        abxyR = when {
            classicPortrait -> 30f * u
            classic -> 35f * u
            else -> 32f * u
        }
        abxyOff = when {
            classicPortrait -> 50f * u
            classic -> 62f * u
            portrait -> 48f * u
            else -> 58f * u
        }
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
        val pillY = fh - pillH - 14f * u - classicPortraitShift
        val gap = 22f * u
        pillSelect.set(fw / 2f - gap - pillW, pillY, fw / 2f - gap, pillY + pillH)
        pillStart.set(fw / 2f + gap, pillY, fw / 2f + gap + pillW, pillY + pillH)

        val half = dpadThick / 2f
        dpadHorizontal.set(dpadCx - dpadR, dpadCy - half, dpadCx + dpadR, dpadCy + half)
        dpadVertical.set(dpadCx - half, dpadCy - dpadR, dpadCx + half, dpadCy + dpadR)
        val innerGap = dpadThick * 0.20f
        val pointDepth = dpadThick * 0.42f
        dpadUp.set(dpadCx - half, dpadCy - dpadR, dpadCx + half, dpadCy - innerGap)
        dpadDown.set(dpadCx - half, dpadCy + innerGap, dpadCx + half, dpadCy + dpadR)
        dpadLeft.set(dpadCx - dpadR, dpadCy - half, dpadCx - innerGap, dpadCy + half)
        dpadRight.set(dpadCx + innerGap, dpadCy - half, dpadCx + dpadR, dpadCy + half)
        dpadHitClip.set(0, 0, viewWidth, viewHeight)
        setDpadButton(
            dpadUpPath, dpadUpHit, dpadHitClip,
            floatArrayOf(
                dpadCx - half, dpadCy - dpadR,
                dpadCx + half, dpadCy - dpadR,
                dpadCx + half, dpadCy - innerGap - pointDepth,
                dpadCx, dpadCy - innerGap,
                dpadCx - half, dpadCy - innerGap - pointDepth
            )
        )
        setDpadButton(
            dpadDownPath, dpadDownHit, dpadHitClip,
            floatArrayOf(
                dpadCx - half, dpadCy + dpadR,
                dpadCx + half, dpadCy + dpadR,
                dpadCx + half, dpadCy + innerGap + pointDepth,
                dpadCx, dpadCy + innerGap,
                dpadCx - half, dpadCy + innerGap + pointDepth
            )
        )
        setDpadButton(
            dpadLeftPath, dpadLeftHit, dpadHitClip,
            floatArrayOf(
                dpadCx - dpadR, dpadCy - half,
                dpadCx - dpadR, dpadCy + half,
                dpadCx - innerGap - pointDepth, dpadCy + half,
                dpadCx - innerGap, dpadCy,
                dpadCx - innerGap - pointDepth, dpadCy - half
            )
        )
        setDpadButton(
            dpadRightPath, dpadRightHit, dpadHitClip,
            floatArrayOf(
                dpadCx + dpadR, dpadCy - half,
                dpadCx + dpadR, dpadCy + half,
                dpadCx + innerGap + pointDepth, dpadCy + half,
                dpadCx + innerGap, dpadCy,
                dpadCx + innerGap + pointDepth, dpadCy - half
            )
        )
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
        if (skin != GamepadSkin.ONEMEMU) return fallback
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
        if (squareDpad) {
            drawSquareDpad(canvas)
            return
        }
        val half = dpadThick / 2f
        val rr = half * 0.9f
        val styled = neon
        if (!styled) {
            // Dark, readable pad so the D-pad stays visible on bright games.
            fillPaint.color = 0xCC0C0E14.toInt()
            canvas.drawCircle(dpadCx, dpadCy, dpadR * 1.04f, fillPaint)
            strokePaint.color = 0xCCFFFFFF.toInt()
            canvas.drawCircle(dpadCx, dpadCy, dpadR * 1.04f, strokePaint)
            fillPaint.color = 0xE61D2130.toInt()
            strokePaint.color = 0xF2FFFFFF.toInt()
            canvas.drawRoundRect(dpadHorizontal, rr, rr, strokePaint)
            canvas.drawRoundRect(dpadVertical, rr, rr, strokePaint)
            canvas.drawRoundRect(dpadHorizontal, rr, rr, fillPaint)
            canvas.drawRoundRect(dpadVertical, rr, rr, fillPaint)
            fillPaint.color = 0xFF30364A.toInt()
            canvas.drawCircle(dpadCx, dpadCy, dpadThick * 0.20f, fillPaint)
        } else {
            fillPaint.color = 0xB3111827.toInt()
            strokePaint.color = accentColor
            canvas.drawRoundRect(dpadHorizontal, rr, rr, strokePaint)
            canvas.drawRoundRect(dpadVertical, rr, rr, strokePaint)
            canvas.drawRoundRect(dpadHorizontal, rr, rr, fillPaint)
            canvas.drawRoundRect(dpadVertical, rr, rr, fillPaint)
            fillPaint.color = accentColor
            canvas.drawCircle(dpadCx, dpadCy, dpadThick * 0.22f, fillPaint)
        }
        drawArrow(canvas, 0f, -1f, BTN_UP)
        drawArrow(canvas, 0f, 1f, BTN_DOWN)
        drawArrow(canvas, -1f, 0f, BTN_LEFT)
        drawArrow(canvas, 1f, 0f, BTN_RIGHT)
    }

    private fun drawSquareDpad(canvas: Canvas) {
        drawSquareButton(canvas, dpadUp, dpadUpPath, 0f, -1f, BTN_UP)
        drawSquareButton(canvas, dpadDown, dpadDownPath, 0f, 1f, BTN_DOWN)
        drawSquareButton(canvas, dpadLeft, dpadLeftPath, -1f, 0f, BTN_LEFT)
        drawSquareButton(canvas, dpadRight, dpadRightPath, 1f, 0f, BTN_RIGHT)
    }

    private fun drawSquareButton(canvas: Canvas, rect: RectF, path: Path, dx: Float, dy: Float, id: Int) {
        val pressed = id in pressedIds
        fillPaint.color = if (pressed) 0xFFBFF736.toInt() else 0xE61D2130.toInt()
        canvas.drawPath(path, fillPaint)
        strokePaint.color = if (pressed) Color.WHITE else 0xF2FFFFFF.toInt()
        strokePaint.strokeWidth = 3f * density
        canvas.drawPath(path, strokePaint)

        val cx = rect.centerX()
        val cy = rect.centerY()
        val size = minOf(rect.width(), rect.height()) * 0.28f
        val tipX = cx + dx * size
        val tipY = cy + dy * size
        val baseX = cx - dx * size * 0.45f
        val baseY = cy - dy * size * 0.45f
        val px = -dy * size * 0.35f
        val py = dx * size * 0.35f
        arrowPath.reset()
        arrowPath.moveTo(tipX, tipY)
        arrowPath.lineTo(baseX + px, baseY + py)
        arrowPath.lineTo(baseX - px, baseY - py)
        arrowPath.close()
        fillPaint.color = if (pressed) 0xFF16161E.toInt() else Color.WHITE
        canvas.drawPath(arrowPath, fillPaint)
    }

    private fun drawArrow(canvas: Canvas, dx: Float, dy: Float, id: Int) {
        val tipX = dpadCx + dx * dpadR * 0.72f
        val tipY = dpadCy + dy * dpadR * 0.72f
        val baseX = dpadCx + dx * dpadR * 0.30f
        val baseY = dpadCy + dy * dpadR * 0.30f
        val px = -dy * dpadThick * 0.30f
        val py = dx * dpadThick * 0.30f
        val pressed = id in pressedIds
        if (pressed) {
            fillPaint.color = if (neon) 0x55BFF736.toInt() else 0x66BFF736.toInt()
            canvas.drawCircle(
                dpadCx + dx * dpadR * 0.62f,
                dpadCy + dy * dpadR * 0.62f,
                dpadThick * 0.62f,
                fillPaint
            )
        }
        arrowPath.reset()
        arrowPath.moveTo(tipX, tipY)
        arrowPath.lineTo(baseX + px, baseY + py)
        arrowPath.lineTo(baseX - px, baseY - py)
        arrowPath.close()
        fillPaint.color = when {
            pressed && neon -> accentColor
            pressed && classic -> 0xFFFFFFFF.toInt()
            pressed -> 0xFFBFF736.toInt()
            neon -> 0xFFB8C3D6.toInt()
            else -> 0xF2FFFFFF.toInt()
        }
        canvas.drawPath(arrowPath, fillPaint)
    }

    private fun drawRoundButton(canvas: Canvas, cx: Float, cy: Float, label: String, color: Int, id: Int) {
        val pressed = id in pressedIds
        if (neon) {
            fillPaint.color = if (pressed) color else 0x334D4D6B.toInt()
            canvas.drawCircle(cx, cy, abxyR + abxyR * 0.14f, fillPaint)
        }
        fillPaint.color = when {
            pressed -> color
            classic -> 0xB3111827.toInt()
            neon -> 0xB3111827.toInt()
            else -> 0xCC141824.toInt()
        }
        canvas.drawCircle(cx, cy, abxyR, fillPaint)
        strokePaint.color = when {
            pressed -> Color.WHITE
            classic -> 0xCCFFFFFF.toInt()
            else -> color
        }
        strokePaint.strokeWidth = 3.5f * density
        canvas.drawCircle(cx, cy, abxyR, strokePaint)
        strokePaint.strokeWidth = 3f * density
        textPaint.color = when {
            pressed -> 0xFF16161E.toInt()
            classic -> Color.WHITE
            else -> color
        }
        val ty = cy - (textPaint.ascent() + textPaint.descent()) / 2f
        canvas.drawText(label, cx, ty, textPaint)
    }

    private fun drawShoulder(canvas: Canvas, rect: RectF, label: String, id: Int) {
        val pressed = id in pressedIds
        val rr = rect.height() / 2f
        fillPaint.color = when {
            pressed && neon -> accentColor
            pressed -> 0xB3FFFFFF.toInt()
            neon -> 0xB3111827.toInt()
            else -> 0xB80C0E14.toInt()
        }
        canvas.drawRoundRect(rect, rr, rr, fillPaint)
        strokePaint.color = when {
            neon -> accentColor
            pressed -> 0xFFBFF736.toInt()
            else -> 0xCCFFFFFF.toInt()
        }
        canvas.drawRoundRect(rect, rr, rr, strokePaint)
        textPaint.color = if (pressed) 0xFF16161E.toInt() else Color.WHITE
        val ty = rect.centerY() - (textPaint.ascent() + textPaint.descent()) / 2f
        canvas.drawText(label, rect.centerX(), ty, textPaint)
    }

    private fun drawPill(canvas: Canvas, rect: RectF, label: String, id: Int) {
        val pressed = id in pressedIds
        val rr = rect.height() / 2f
        fillPaint.color = when {
            pressed && neon -> accentColor
            pressed -> 0xB3FFFFFF.toInt()
            neon -> 0xB3111827.toInt()
            else -> 0xB80C0E14.toInt()
        }
        canvas.drawRoundRect(rect, rr, rr, fillPaint)
        strokePaint.color = when {
            neon -> accentColor
            pressed -> 0xFFBFF736.toInt()
            else -> 0xCCFFFFFF.toInt()
        }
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
        if (!::regions.isInitialized || !::dpadRegion.isInitialized) return null
        for (region in regions) {
            val rect = region.rect
            if (rect != null && rect.contains(x, y)) return region
        }
        for (region in regions) {
            if (!region.circle) continue
            if (region === dpadRegion) {
                if (isDpadHit(x, y)) return region
            } else if (hypot(x - region.cx, y - region.cy) <= region.radius * (if (classic) 1.35f else 1.2f)) {
                return region
            }
        }
        return null
    }

    private fun setDpadButton(
        path: Path,
        hit: AndroidRegion,
        clip: AndroidRegion,
        points: FloatArray
    ) {
        path.reset()
        path.moveTo(points[0], points[1])
        var i = 2
        while (i < points.size) {
            path.lineTo(points[i], points[i + 1])
            i += 2
        }
        path.close()
        hit.setPath(path, clip)
    }

    private fun dpadDirectionAt(x: Float, y: Float): Int? {
        if (!squareDpad || x < 0f || y < 0f || x >= viewWidth || y >= viewHeight) return null
        val px = x.toInt()
        val py = y.toInt()
        return when {
            dpadUpHit.contains(px, py) -> BTN_UP
            dpadDownHit.contains(px, py) -> BTN_DOWN
            dpadLeftHit.contains(px, py) -> BTN_LEFT
            dpadRightHit.contains(px, py) -> BTN_RIGHT
            else -> null
        }
    }

    private fun isDpadHit(x: Float, y: Float): Boolean {
        if (squareDpad) return dpadDirectionAt(x, y) != null
        val dx = x - dpadCx
        val dy = y - dpadCy
        // The whole round pad is a hit target. Corners count as diagonal
        // presses, so the D-pad is forgiving and easy to use on a touchscreen.
        return hypot(dx, dy) <= dpadR * (if (classic) 1.15f else 1.06f)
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

    private fun dpadIdsFor(x: Float, y: Float): IntArray {
        if (squareDpad) {
            val id = dpadDirectionAt(x, y) ?: return IntArray(0)
            return intArrayOf(id)
        }
        val dx = x - dpadCx
        val dy = y - dpadCy
        if (!isDpadHit(x, y)) return IntArray(0)
        if (hypot(dx, dy) < dpadR * 0.16f) return IntArray(0)
        val ax = abs(dx)
        val ay = abs(dy)
        val ids = ArrayList<Int>(2)
        // Allow diagonal presses: near the cardinal axes only one direction
        // fires, at the corners two directions fire together.
        if (ax > ay * 0.45f) ids.add(if (dx > 0f) BTN_RIGHT else BTN_LEFT)
        if (ay > ax * 0.45f) ids.add(if (dy > 0f) BTN_DOWN else BTN_UP)
        return ids.toIntArray()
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
