package com.onememu.app.view

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import com.onememu.app.data.RetroArchShader

class RetroShaderRenderer {
    private val pixelatePaint = Paint()
    private val scanlinePaint = Paint()
    private val vignettePaint = Paint()
    private var pixelated: Bitmap? = null
    private var sourceWidth = 0
    private var sourceHeight = 0

    init {
        val tile = Bitmap.createBitmap(1, 4, Bitmap.Config.ARGB_8888)
        tile.eraseColor(Color.TRANSPARENT)
        val line = Color.argb(80, 0, 0, 0)
        tile.setPixel(0, 0, line)
        tile.setPixel(0, 1, line)
        scanlinePaint.shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }

    fun draw(
        canvas: Canvas,
        source: Bitmap,
        destination: RectF,
        shader: RetroArchShader,
        paint: Paint
    ) {
        if (destination.width() <= 0f || destination.height() <= 0f) return
        if (shader == RetroArchShader.PIXELATE) {
            canvas.drawBitmap(pixelate(source), null, destination, pixelatePaint)
        } else {
            canvas.drawBitmap(source, null, destination, paint)
        }
        if (shader == RetroArchShader.SCANLINES || shader == RetroArchShader.CRT) {
            canvas.drawRect(destination, scanlinePaint)
        }
        if (shader == RetroArchShader.CRT) drawVignette(canvas, destination)
    }

    private fun pixelate(source: Bitmap): Bitmap {
        val cached = pixelated
        if (cached != null && sourceWidth == source.width && sourceHeight == source.height) {
            return cached
        }
        pixelated?.recycle()
        val width = maxOf(1, source.width / 3)
        val height = maxOf(1, source.height / 3)
        val small = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(small).drawBitmap(source, null, Rect(0, 0, width, height), pixelatePaint)
        pixelated = small
        sourceWidth = source.width
        sourceHeight = source.height
        return small
    }

    private fun drawVignette(canvas: Canvas, destination: RectF) {
        val radius = maxOf(destination.width(), destination.height()) * 0.65f
        vignettePaint.shader = RadialGradient(
            destination.centerX(),
            destination.centerY(),
            radius,
            intArrayOf(Color.TRANSPARENT, Color.argb(120, 0, 0, 0)),
            floatArrayOf(0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(destination, vignettePaint)
    }
}
