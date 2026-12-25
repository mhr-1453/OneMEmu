package com.onememu.app

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.onememu.app.core.OnememuNative
import com.onememu.app.view.TouchControllerView
import java.io.File
import java.nio.ByteBuffer

/**
 * Renders core video onto a SurfaceView (letterboxed, RGBA8888 bitmaps)
 * and streams core audio through an AudioTrack. Input comes from the
 * Delta-style [TouchControllerView] overlay.
 */
class EmulatorActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_ROM_PATH = "rom_path"
    }

    private lateinit var rootView: FrameLayout
    private lateinit var surfaceView: SurfaceView
    private lateinit var controller: TouchControllerView

    private val renderThread = HandlerThread("OneMEmuRender").also { it.start() }
    private val renderHandler = Handler(renderThread.looper)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val bitmapLock = Any()
    private var bitmap: Bitmap? = null
    private val framePaint = Paint(Paint.FILTER_BITMAP_FLAG)

    @Volatile
    private var aspectHint = 0.0

    private val audioLock = Any()
    private var audioTrack: AudioTrack? = null
    private var audioRate = 0

    private var romPath = ""
    private var running = false

    private val callbacks = object : OnememuNative.Callbacks {

        override fun onVideoFrame(frame: ByteBuffer, width: Int, height: Int) {
            renderHandler.post { drawFrame(frame, width, height) }
        }

        override fun onAudio(samples: ByteBuffer, frames: Int) {
            val track = audioTrack ?: return
            try {
                samples.rewind()
                track.write(samples, frames * 4, AudioTrack.WRITE_BLOCKING)
            } catch (_: Exception) {
            }
        }

        override fun onAvInfo(fps: Double, sampleRate: Double, aspect: Double, maxWidth: Int, maxHeight: Int) {
            if (aspect > 0.0) aspectHint = aspect
            val rate = sampleRate.toInt().coerceAtLeast(8000)
            synchronized(audioLock) {
                if (audioTrack == null || audioRate != rate) setupAudioTrack(rate)
            }
        }

        override fun onCoreError(message: String) {
            mainHandler.post {
                Toast.makeText(this@EmulatorActivity, message, Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        romPath = intent.getStringExtra(EXTRA_ROM_PATH) ?: ""
        if (romPath.isEmpty()) {
            finish()
            return
        }
        buildUi()
        goImmersive()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildUi() {
        val density = resources.displayMetrics.density

        rootView = FrameLayout(this).apply {
            keepScreenOn = true
            setBackgroundColor(Color.BLACK)
        }

        surfaceView = SurfaceView(this)
        surfaceView.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                if (!running) startEmulation()
            }

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                renderHandler.removeCallbacksAndMessages(null)
            }
        })

        controller = TouchControllerView(this)
        controller.onMaskChange = { mask ->
            if (running) OnememuNative.nativeSetJoypad(0, mask)
        }

        val menuButton = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_more)
            background = null
            setColorFilter(Color.WHITE)
            contentDescription = "Menu"
            val size = (26 * density).toInt()
            layoutParams = FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.END)
                .apply { setMargins((12 * density).toInt(), (12 * density).toInt(), 0, 0) }
            setOnClickListener { showMenu(it) }
        }

        rootView.addView(
            surfaceView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        rootView.addView(
            controller,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        rootView.addView(menuButton)
        setContentView(rootView)
    }

    private fun startEmulation() {
        val corePath = coreFor(romPath)
        if (corePath == null) {
            toast("Unsupported file type")
            finish()
            return
        }
        val rom = File(romPath)
        if (!rom.exists()) {
            toast("ROM file not found")
            finish()
            return
        }
        val systemDir = File(getExternalFilesDir(null), "system").apply { mkdirs() }
        val saveDir = File(getExternalFilesDir(null), "saves").apply { mkdirs() }

        val data = try {
            rom.readBytes()
        } catch (_: Exception) {
            toast("Could not read ROM")
            finish()
            return
        }

        if (!OnememuNative.nativeLoadGame(
                corePath, romPath, data, systemDir.absolutePath, saveDir.absolutePath
            )
        ) {
            toast("Could not load core: " + File(corePath).name)
            finish()
            return
        }

        val srm = File(saveDir, rom.nameWithoutExtension + ".srm")
        if (srm.exists()) {
            try {
                OnememuNative.nativeLoadSram(srm.readBytes())
            } catch (_: Exception) {
            }
        }

        if (!OnememuNative.nativeStartGame(callbacks)) {
            toast("Could not start emulation")
            finish()
            return
        }
        running = true
    }

    /** Maps ROM extension to the bundled libretro core in nativeLibraryDir. */
    private fun coreFor(path: String): String? {
        val ext = path.substringAfterLast('.', "").lowercase()
        val core = when (ext) {
            "nes", "fds", "unf", "unif" -> "fceumm"
            "sfc", "smc" -> "snes9x"
            "gb", "gbc" -> "gambatte"
            "gba" -> "mgba"
            else -> return null
        }
        // Cores are packaged by scripts/fetch-cores.sh as lib<core>_libretro.so.
        val file = File(applicationInfo.nativeLibraryDir, "lib${core}_libretro.so")
        return if (file.exists()) file.absolutePath else null
    }

    private fun drawFrame(frame: ByteBuffer, width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        val canvas = surfaceView.holder.lockCanvas() ?: return
        try {
            canvas.drawColor(Color.BLACK)
            val bmp: Bitmap
            synchronized(bitmapLock) {
                val old = bitmap
                bmp = if (old == null || old.width != width || old.height != height) {
                    old?.recycle()
                    Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                        bitmap = it
                    }
                } else {
                    old
                }
            }
            frame.rewind()
            bmp.copyPixelsFromBuffer(frame)

            val cw = canvas.width.toFloat()
            val ch = canvas.height.toFloat()
            val srcAspect = (if (aspectHint > 0.0) aspectHint else width.toDouble() / height).toFloat()
            val canvasAspect = cw / ch
            var dw = cw
            var dh = ch
            if (canvasAspect > srcAspect) dw = ch * srcAspect else dh = cw / srcAspect
            val dx = (cw - dw) / 2f
            val dy = (ch - dh) / 2f
            canvas.drawBitmap(bmp, null, RectF(dx, dy, dx + dw, dy + dh), framePaint)
        } finally {
            try {
                surfaceView.holder.unlockCanvasAndPost(canvas)
            } catch (_: Exception) {
            }
        }
    }

    private fun setupAudioTrack(rate: Int) {
        try {
            audioTrack?.pause()
            audioTrack?.release()
        } catch (_: Exception) {
        }
        val minBuf = AudioTrack.getMinBufferSize(
            rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(1024)
        audioRate = rate
        audioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    // AudioAttributes has no CONTENT_TYPE_GAME constant; games use
                    // USAGE_GAME together with CONTENT_TYPE_MUSIC.
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(rate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(minBuf * 4)
            .build()
        try {
            audioTrack?.play()
        } catch (_: Exception) {
        }
    }

    private fun showMenu(anchor: View) {
        val menu = PopupMenu(this, anchor)
        menu.menu.add(0, 1, 0, "Save state")
        menu.menu.add(0, 2, 0, "Load state")
        menu.menu.add(0, 3, 0, "Reset")
        menu.menu.add(0, 4, 0, "Exit")
        menu.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> {
                    saveState()
                    true
                }
                2 -> {
                    loadState()
                    true
                }
                3 -> {
                    OnememuNative.nativeReset()
                    true
                }
                4 -> {
                    finish()
                    true
                }
                else -> false
            }
        }
        menu.show()
    }

    private fun stateFile(): File {
        val dir = File(getExternalFilesDir(null), "states").apply { mkdirs() }
        return File(dir, File(romPath).nameWithoutExtension + ".state1")
    }

    private fun saveState() {
        val bytes = OnememuNative.nativeSerializeState()
        if (bytes == null) {
            toast("Could not save state")
            return
        }
        try {
            stateFile().writeBytes(bytes)
            toast("State saved")
        } catch (_: Exception) {
            toast("Could not save state")
        }
    }

    private fun loadState() {
        val file = stateFile()
        if (!file.exists()) {
            toast("No saved state")
            return
        }
        if (OnememuNative.nativeUnserializeState(file.readBytes())) {
            toast("State loaded")
        } else {
            toast("Could not load state")
        }
    }

    private fun saveSram() {
        val bytes = OnememuNative.nativeSaveSram() ?: return
        try {
            val dir = File(getExternalFilesDir(null), "saves")
            File(dir, File(romPath).nameWithoutExtension + ".srm").writeBytes(bytes)
        } catch (_: Exception) {
        }
    }

    private fun goImmersive() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val insetsController = WindowInsetsControllerCompat(window, window.decorView)
        insetsController.hide(WindowInsetsCompat.Type.systemBars())
        insetsController.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    override fun onPause() {
        super.onPause()
        if (running) {
            OnememuNative.nativeSetPaused(true)
            saveSram()
            try {
                audioTrack?.pause()
            } catch (_: Exception) {
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (running) {
            OnememuNative.nativeSetPaused(false)
            try {
                audioTrack?.play()
            } catch (_: Exception) {
            }
            goImmersive()
        }
    }

    override fun onDestroy() {
        if (running) {
            OnememuNative.nativeStopGame()
        }
        renderThread.quitSafely()
        synchronized(audioLock) {
            try {
                audioTrack?.release()
            } catch (_: Exception) {
            }
            audioTrack = null
        }
        super.onDestroy()
    }
}
