package com.onememu.app.view

import com.onememu.app.ui.text
import android.graphics.Bitmap
import android.graphics.RectF
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.util.Log
import com.onememu.app.data.RetroArchShader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

class EmulatorGLRenderer(
    private val onFrameUploaded: (Long) -> Unit,
    private val onError: (String) -> Unit
) : GLSurfaceView.Renderer {

    private data class PendingFrame(val bitmap: Bitmap, val id: Long)

    @Volatile
    private var pendingFrame: PendingFrame? = null

    @Volatile
    var shader: RetroArchShader = RetroArchShader.NONE

    @Volatile
    var bilinear: Boolean = false

    @Volatile
    var aspectHint: Double = 0.0

    @Volatile
    var screenRect: RectF? = null

    private var surfaceWidth = 0
    private var surfaceHeight = 0
    private var textureId = 0
    private var program = 0
    private var compiledShader: RetroArchShader? = null
    private var compiledEffect = -1

    private val vertexBuffer = floatBuffer(
        floatArrayOf(
            -1f, -1f, 0f, 1f,
            1f, -1f, 0f, 1f,
            -1f, 1f, 0f, 1f,
            1f, 1f, 0f, 1f
        )
    )
    private val textureBuffer = floatBuffer(
        floatArrayOf(
            0f, 1f, 0f, 1f,
            1f, 1f, 0f, 1f,
            0f, 0f, 0f, 1f,
            1f, 0f, 0f, 1f
        )
    )

    fun setFrame(bitmap: Bitmap, frameId: Long) {
        pendingFrame = PendingFrame(bitmap, frameId)
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        textureId = 0
        program = 0
        compiledShader = null
        compiledEffect = -1
        GLES20.glClearColor(0f, 0f, 0f, 1f)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        surfaceWidth = width
        surfaceHeight = height
    }

    override fun onDrawFrame(gl: GL10?) {
        val frame = pendingFrame
        if (frame == null) {
            clear()
            return
        }
        val bitmap = frame.bitmap
        try {
            ensureProgram()
            uploadTexture(bitmap)
            draw(bitmap)
        } catch (t: Throwable) {
            val message = t.message ?: t.javaClass.simpleName
            Log.e("OneMEmuGL", "Frame render failed", t)
            onError(message)
        } finally {
            if (pendingFrame === frame) pendingFrame = null
            onFrameUploaded(frame.id)
        }
    }

    private fun ensureProgram() {
        val requested = shader
        if (program != 0 && compiledShader == requested) return
        if (program != 0) {
            GLES20.glDeleteProgram(program)
            program = 0
        }
        val created = try {
            createProgram(requested)
        } catch (t: Throwable) {
            val message = t.message ?: t.javaClass.simpleName
            onError(text("Shader yüklenemedi (${requested.trLabel}): $message", "Shader failed to load (${requested.enLabel}): $message"))
            if (requested == RetroArchShader.NONE) throw t
            createProgram(RetroArchShader.NONE)
        }
        program = created
        compiledShader = requested
        compiledEffect = requested.effectId
    }

    private fun createProgram(shader: RetroArchShader): Int {
        if (shader == RetroArchShader.NONE) {
            return linkProgram(STOCK_VERTEX, STOCK_FRAGMENT)
        }
        return linkProgram(STOCK_VERTEX, CUSTOM_FRAGMENT)
    }

    private fun linkProgram(vertexSource: String, fragmentSource: String): Int {
        val vertex = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource)
        val fragment = try {
            compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
        } catch (t: Throwable) {
            GLES20.glDeleteShader(vertex)
            throw t
        }
        val result = GLES20.glCreateProgram()
        if (result == 0) {
            GLES20.glDeleteShader(vertex)
            GLES20.glDeleteShader(fragment)
            throw IllegalStateException(text("Program oluşturulamadı", "Could not create program"))
        }
        GLES20.glAttachShader(result, vertex)
        GLES20.glAttachShader(result, fragment)
        GLES20.glLinkProgram(result)
        val status = IntArray(1)
        GLES20.glGetProgramiv(result, GLES20.GL_LINK_STATUS, status, 0)
        GLES20.glDeleteShader(vertex)
        GLES20.glDeleteShader(fragment)
        if (status[0] == 0) {
            val log = GLES20.glGetProgramInfoLog(result)
            GLES20.glDeleteProgram(result)
            throw IllegalStateException(text("Shader link hatası: $log", "Shader link error: $log"))
        }
        return result
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        if (shader == 0) throw IllegalStateException(text("Shader oluşturulamadı", "Could not create shader"))
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            throw IllegalStateException(text("Shader derleme hatası: $log", "Shader compilation error: $log"))
        }
        return shader
    }

    private fun uploadTexture(bitmap: Bitmap) {
        if (textureId == 0) {
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            textureId = ids[0]
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        val filter = if (bilinear) GLES20.GL_LINEAR else GLES20.GL_NEAREST
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, filter)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, filter)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
    }

    private fun draw(bitmap: Bitmap) {
        if (surfaceWidth <= 0 || surfaceHeight <= 0) return
        val sourceAspect = if (aspectHint > 0.0) aspectHint.toFloat() else bitmap.width.toFloat() / bitmap.height
        val target = screenRect?.let { bounds ->
            val left = bounds.left.coerceIn(0f, surfaceWidth.toFloat())
            val top = bounds.top.coerceIn(0f, surfaceHeight.toFloat())
            val right = bounds.right.coerceIn(left, surfaceWidth.toFloat())
            val bottom = bounds.bottom.coerceIn(top, surfaceHeight.toFloat())
            if (right > left && bottom > top) RectF(left, top, right, bottom) else null
        } ?: RectF(0f, 0f, surfaceWidth.toFloat(), surfaceHeight.toFloat())
        val targetWidth = (target.right - target.left).toInt().coerceAtLeast(1)
        val targetHeight = (target.bottom - target.top).toInt().coerceAtLeast(1)
        val targetAspect = target.width() / target.height()
        val viewportWidth: Int
        val viewportHeight: Int
        if (targetAspect > sourceAspect) {
            viewportHeight = targetHeight
            viewportWidth = (targetHeight * sourceAspect).toInt().coerceAtLeast(1)
        } else {
            viewportWidth = targetWidth
            viewportHeight = (targetWidth / sourceAspect).toInt().coerceAtLeast(1)
        }
        val viewportX = target.left.toInt() + (targetWidth - viewportWidth) / 2
        val viewportY = surfaceHeight - target.bottom.toInt() + (targetHeight - viewportHeight) / 2

        GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glViewport(viewportX, viewportY, viewportWidth, viewportHeight)
        GLES20.glUseProgram(program)

        bindAttribute("VertexCoord", vertexBuffer)
        bindAttribute("TexCoord", textureBuffer)
        setFloat2("OutputSize", viewportWidth.toFloat(), viewportHeight.toFloat())
        setFloat2("TextureSize", bitmap.width.toFloat(), bitmap.height.toFloat())
        setInt("Effect", compiledEffect)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        setInt("Texture", 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        disableAttributes()
    }

    private fun bindAttribute(name: String, buffer: FloatBuffer) {
        val location = GLES20.glGetAttribLocation(program, name)
        if (location < 0) return
        GLES20.glEnableVertexAttribArray(location)
        GLES20.glVertexAttribPointer(location, 4, GLES20.GL_FLOAT, false, 16, buffer)
    }

    private fun disableAttributes() {
        listOf("VertexCoord", "TexCoord").forEach { name ->
            val location = GLES20.glGetAttribLocation(program, name)
            if (location >= 0) GLES20.glDisableVertexAttribArray(location)
        }
    }

    private fun setFloat2(name: String, x: Float, y: Float) {
        val location = GLES20.glGetUniformLocation(program, name)
        if (location >= 0) GLES20.glUniform2f(location, x, y)
    }

    private fun setInt(name: String, value: Int) {
        val location = GLES20.glGetUniformLocation(program, name)
        if (location >= 0) GLES20.glUniform1i(location, value)
    }

    private fun clear() {
        if (surfaceWidth <= 0 || surfaceHeight <= 0) return
        GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
    }

    private companion object {
        const val STOCK_VERTEX = """
            attribute vec4 VertexCoord;
            attribute vec4 TexCoord;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = VertexCoord;
                vTexCoord = TexCoord.xy;
            }
        """
        const val STOCK_FRAGMENT = """
            precision mediump float;
            varying vec2 vTexCoord;
            uniform sampler2D Texture;
            void main() {
                gl_FragColor = texture2D(Texture, vTexCoord);
            }
        """
        const val CUSTOM_FRAGMENT = """
            precision mediump float;
            varying vec2 vTexCoord;
            uniform sampler2D Texture;
            uniform vec2 TextureSize;
            uniform vec2 OutputSize;
            uniform int Effect;

            vec2 curve(vec2 uv, float amount) {
                vec2 cc = uv * 2.0 - 1.0;
                vec2 offset = abs(cc.yx) / vec2(5.0, 3.5);
                cc += cc * offset * offset * amount;
                return cc * 0.5 + 0.5;
            }

            void main() {
                vec2 uv = vTexCoord;
                if (Effect == 0 || Effect == 3) {
                    uv = curve(uv, Effect == 3 ? 1.35 : 1.0);
                } else if (Effect == 2) {
                    vec2 grid = max(floor(TextureSize / 3.0), vec2(1.0));
                    uv = (floor(uv * grid) + 0.5) / grid;
                }
                if (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0) {
                    gl_FragColor = vec4(0.0, 0.0, 0.0, 1.0);
                    return;
                }

                vec2 texel = 1.0 / max(TextureSize, vec2(1.0));
                vec3 color = texture2D(Texture, uv).rgb;
                if (Effect == 0 || Effect == 3) {
                    vec3 glow = (
                        texture2D(Texture, uv + vec2(texel.x, 0.0)).rgb +
                        texture2D(Texture, uv - vec2(texel.x, 0.0)).rgb +
                        texture2D(Texture, uv + vec2(0.0, texel.y)).rgb +
                        texture2D(Texture, uv - vec2(0.0, texel.y)).rgb
                    ) * 0.25;
                    color = mix(color, glow, 0.16);
                    float scanline = 0.90 + 0.10 * sin(uv.y * OutputSize.y * 3.14159265);
                    float mask = 0.95 + 0.05 * sin(uv.x * OutputSize.x * 9.42477796);
                    color *= scanline * mask;
                    vec2 vignette = uv * (1.0 - uv.yx);
                    color *= pow(max(vignette.x * vignette.y, 0.0), 0.08);
                    color = pow(max(color, vec3(0.0)), vec3(0.96));
                } else if (Effect == 1) {
                    float scanline = 0.78 + 0.22 * sin(uv.y * OutputSize.y * 3.14159265);
                    color *= scanline;
                    vec2 vignette = uv * (1.0 - uv.yx);
                    color *= pow(max(vignette.x * vignette.y, 0.0), 0.06);
                }
                gl_FragColor = vec4(clamp(color, 0.0, 1.0), 1.0);
            }
        """

        fun floatBuffer(values: FloatArray): FloatBuffer =
            ByteBuffer.allocateDirect(values.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .apply {
                    put(values)
                    position(0)
                }
    }
}
