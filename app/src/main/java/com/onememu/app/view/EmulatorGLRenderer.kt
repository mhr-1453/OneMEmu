package com.onememu.app.view

import android.content.Context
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
    context: Context,
    private val onFrameUploaded: () -> Unit,
    private val onError: (String) -> Unit
) : GLSurfaceView.Renderer {
    private val assetManager = context.assets

    @Volatile
    private var pendingFrame: Bitmap? = null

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
    private var presetLinear = false
    private var frameCount = 0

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
    private val colorBuffer = floatBuffer(
        floatArrayOf(
            1f, 1f, 1f, 1f,
            1f, 1f, 1f, 1f,
            1f, 1f, 1f, 1f,
            1f, 1f, 1f, 1f
        )
    )

    fun setFrame(bitmap: Bitmap) {
        pendingFrame = bitmap
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        textureId = 0
        program = 0
        compiledShader = null
        GLES20.glClearColor(0f, 0f, 0f, 1f)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        surfaceWidth = width
        surfaceHeight = height
    }

    override fun onDrawFrame(gl: GL10?) {
        val bitmap = pendingFrame
        if (bitmap == null) {
            clear()
            return
        }
        try {
            ensureProgram()
            uploadTexture(bitmap)
            draw(bitmap)
        } catch (t: Throwable) {
            val message = t.message ?: t.javaClass.simpleName
            Log.e("OneMEmuGL", "Frame render failed", t)
            onError(message)
        } finally {
            pendingFrame = null
            onFrameUploaded()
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
            onError("Shader yüklenemedi: $message")
            if (requested == RetroArchShader.NONE) throw t
            createProgram(RetroArchShader.NONE)
        }
        program = created
        compiledShader = requested
    }

    private fun createProgram(shader: RetroArchShader): Int {
        val assetPath = shader.assetPath
        if (shader == RetroArchShader.NONE || assetPath == null) {
            presetLinear = false
            return linkProgram(STOCK_VERTEX, STOCK_FRAGMENT)
        }
        val preset = readPreset(assetPath)
        presetLinear = preset.linear
        val source = readAsset(preset.fragmentPath)
        return linkProgram(prepareSource(source, "VERTEX"), prepareSource(source, "FRAGMENT"))
    }

    private fun readPreset(assetPath: String): ShaderPreset {
        var passes = 1
        var fragment: String? = null
        var linear = false
        readAsset(assetPath).lines().forEach { raw ->
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) return@forEach
            val parts = line.split('=', limit = 2)
            if (parts.size != 2) return@forEach
            when (parts[0].trim()) {
                "shaders" -> passes = parts[1].trim().trim('"').toIntOrNull() ?: 1
                "shader0" -> fragment = parts[1].trim().trim('"')
                "filter_linear0" -> linear = parts[1].trim().trim('"').equals("true", true)
            }
        }
        if (passes != 1) {
            throw IllegalArgumentException("Desteklenmeyen preset: $assetPath")
        }
        val fragmentName = fragment?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("Preset'te shader bulunamadı: $assetPath")
        val directory = assetPath.substringBeforeLast('/', "")
        val fragmentPath = if (fragmentName.startsWith("shaders/")) {
            "$directory/$fragmentName"
        } else {
            fragmentName
        }
        return ShaderPreset(fragmentPath, linear)
    }

    private fun prepareSource(source: String, define: String): String {
        val body = source.lineSequence()
            .filterNot { it.trimStart().startsWith("#pragma") }
            .joinToString("\n")
        return "#define $define\n$body"
    }

    private fun readAsset(path: String): String =
        assetManager.open(path).bufferedReader().use { it.readText() }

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
            throw IllegalStateException("Program oluşturulamadı")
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
            throw IllegalStateException("Shader link hatası: $log")
        }
        return result
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        if (shader == 0) throw IllegalStateException("Shader oluşturulamadı")
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            throw IllegalStateException("Shader derleme hatası: $log")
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
        val filter = if (bilinear || presetLinear) GLES20.GL_LINEAR else GLES20.GL_NEAREST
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
        bindAttribute("COLOR", colorBuffer)
        setMatrix("MVPMatrix", IDENTITY_MATRIX)
        setFloat2("OutputSize", viewportWidth.toFloat(), viewportHeight.toFloat())
        setFloat2("TextureSize", bitmap.width.toFloat(), bitmap.height.toFloat())
        setFloat2("InputSize", bitmap.width.toFloat(), bitmap.height.toFloat())
        setInt("FrameDirection", 0)
        setInt("FrameCount", frameCount++)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        setInt("Texture", 0)
        setInt("Source", 0)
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
        listOf("VertexCoord", "TexCoord", "COLOR").forEach { name ->
            val location = GLES20.glGetAttribLocation(program, name)
            if (location >= 0) GLES20.glDisableVertexAttribArray(location)
        }
    }

    private fun setMatrix(name: String, value: FloatArray) {
        val location = GLES20.glGetUniformLocation(program, name)
        if (location >= 0) GLES20.glUniformMatrix4fv(location, 1, false, value, 0)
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

    private data class ShaderPreset(val fragmentPath: String, val linear: Boolean)

    private companion object {
        const val TAG = "OneMEmuGL"
        val IDENTITY_MATRIX = floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f
        )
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
