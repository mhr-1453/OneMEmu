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
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Delta-inspired translucent touch controller: D-pad with diagonal support,
 * colored A/B/X/Y diamond, START/SELECT pills and L/R shoulders.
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

    var skin: GamepadSkin = GamepadSkin.NEON
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val neon: Boolean
        get() = skin == GamepadSkin.NEON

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
        if (w <= 0 || h <= 0) return
        val fw = w.toFloat()
        val fh = h.toFloat()
        val u = minOf(fw, fh) / 360f

        dpadR = 64f * u
        dpadThick = 30f * u
        dpadCx = dpadR + 42f * u
        dpadCy = fh - dpadR - 30f * u

        abxyR = 32f * u
        abxyOff = 58f * u
        abxyCx = fw - abxyR - abxyOff - 42f * u
        abxyCy = fh - abxyR - abxyOff - 30f * u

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

        textPaint.textSize = 10f * u
        strokePaint.strokeWidth = 3f * u

        dpadRegion = Region(true, dpadCx, dpadCy, dpadR * 1.22f, null, IntArray(0))
        regions = listOf(
            dpadRegion,
            Region(true, abxyCx + abxyOff, abxyCy, abxyR, null, intArrayOf(BTN_A)),
            Region(true, abxyCx, abxyCy + abxyOff, abxyR, null, intArrayOf(BTN_B)),
            Region(true, abxyCx, abxyCy - abxyOff, abxyR, null, intArrayOf(BTN_X)),
            Region(true, abxyCx - abxyOff, abxyCy, abxyR, null, intArrayOf(BTN_Y)),
            Region(false, 0f, 0f, 0f, pillSelect, intArrayOf(BTN_SELECT)),
            Region(false, 0f, 0f, 0f, pillStart, intArrayOf(BTN_START)),
            Region(false, 0f, 0f, 0f, shoulderL, intArrayOf(BTN_L)),
            Region(false, 0f, 0f, 0f, shoulderR, intArrayOf(BTN_R))
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!::regions.isInitialized) return
        drawShoulder(canvas, shoulderL, "L", BTN_L)
        drawShoulder(canvas, shoulderR, "R", BTN_R)
        drawPill(canvas, pillSelect, "SELECT", BTN_SELECT)
        drawPill(canvas, pillStart, "START", BTN_START)
        drawDpad(canvas)
        drawRoundButton(canvas, abxyCx + abxyOff, abxyCy, "A", 0xFFFF5A52.toInt(), BTN_A)
        drawRoundButton(canvas, abxyCx, abxyCy + abxyOff, "B", 0xFFFFC93C.toInt(), BTN_B)
        drawRoundButton(canvas, abxyCx, abxyCy - abxyOff, "X", 0xFF5B9BFF.toInt(), BTN_X)
        drawRoundButton(canvas, abxyCx - abxyOff, abxyCy, "Y", 0xFF54D176.toInt(), BTN_Y)
    }

    private fun drawDpad(canvas: Canvas) {
        val half = dpadThick / 2f
        val horiz = RectF(dpadCx - dpadR, dpadCy - half, dpadCx + dpadR, dpadCy + half)
        val vert = RectF(dpadCx - half, dpadCy - dpadR, dpadCx + half, dpadCy + dpadR)
        val rr = half * 0.9f
        fillPaint.color = if (neon) 0xB3111827.toInt() else TRANSLUCENT_FILL.toInt()
        canvas.drawRoundRect(horiz, rr, rr, fillPaint)
        canvas.drawRoundRect(vert, rr, rr, fillPaint)
        strokePaint.color = if (neon) 0xFF8B78FF.toInt() else 0x99FFFFFF.toInt()
        canvas.drawRoundRect(horiz, rr, rr, strokePaint)
        canvas.drawRoundRect(vert, rr, rr, strokePaint)
        drawArrow(canvas, 0f, -1f, BTN_UP)
        drawArrow(canvas, 0f, 1f, BTN_DOWN)
        drawArrow(canvas, -1f, 0f, BTN_LEFT)
        drawArrow(canvas, 1f, 0f, BTN_RIGHT)
        if (neon) {
            fillPaint.color = 0xFF8B78FF.toInt()
            canvas.drawCircle(dpadCx, dpadCy, dpadThick * 0.22f, fillPaint)
        }
    }

    private fun drawArrow(canvas: Canvas, dx: Float, dy: Float, id: Int) {
        val tipX = dpadCx + dx * dpadR * 0.66f
        val tipY = dpadCy + dy * dpadR * 0.66f
        val baseX = dpadCx + dx * dpadR * 0.28f
        val baseY = dpadCy + dy * dpadR * 0.28f
        val px = -dy * dpadThick * 0.26f
        val py = dx * dpadThick * 0.26f
        val path = Path()
        path.moveTo(tipX, tipY)
        path.lineTo(baseX + px, baseY + py)
        path.lineTo(baseX - px, baseY - py)
        path.close()
        fillPaint.color = when {
            id in pressedIds && neon -> 0xFF8B78FF.toInt()
            id in pressedIds -> 0xAAFFFFFF.toInt()
            neon -> 0xFFB8C3D6.toInt()
            else -> 0x66FFFFFF.toInt()
        }
        canvas.drawPath(path, fillPaint)
    }

    private fun drawRoundButton(canvas: Canvas, cx: Float, cy: Float, label: String, color: Int, id: Int) {
        val pressed = id in pressedIds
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

    private fun drawShoulder(canvas: Canvas, rect: RectF, label: String, id: Int) {
        val pressed = id in pressedIds
        val rr = rect.height() / 2f
        fillPaint.color = when {
            pressed && neon -> 0xFF8B78FF.toInt()
            pressed -> 0xB3FFFFFF.toInt()
            neon -> 0xB3111827.toInt()
            else -> 0x40000000.toInt()
        }
        canvas.drawRoundRect(rect, rr, rr, fillPaint)
        strokePaint.color = if (neon) 0xFF8B78FF.toInt() else 0x99FFFFFF.toInt()
        canvas.drawRoundRect(rect, rr, rr, strokePaint)
        textPaint.color = if (pressed) 0xFF16161E.toInt() else Color.WHITE
        val ty = rect.centerY() - (textPaint.ascent() + textPaint.descent()) / 2f
        canvas.drawText(label, rect.centerX(), ty, textPaint)
    }

    private fun drawPill(canvas: Canvas, rect: RectF, label: String, id: Int) {
        val pressed = id in pressedIds
        val rr = rect.height() / 2f
        fillPaint.color = when {
            pressed && neon -> 0xFF8B78FF.toInt()
            pressed -> 0xB3FFFFFF.toInt()
            neon -> 0xB3111827.toInt()
            else -> 0x40000000.toInt()
        }
        canvas.drawRoundRect(rect, rr, rr, fillPaint)
        strokePaint.color = if (neon) 0xFF8B78FF.toInt() else 0x99FFFFFF.toInt()
        canvas.drawRoundRect(rect, rr, rr, strokePaint)
        textPaint.color = if (pressed) 0xFF16161E.toInt() else Color.WHITE
        val ty = rect.centerY() - (textPaint.ascent() + textPaint.descent()) / 2f
        canvas.drawText(label, rect.centerX(), ty, textPaint)
    }

    @Suppress("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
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
        invalidate()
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
