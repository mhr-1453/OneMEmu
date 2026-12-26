package com.onememu.app

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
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
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.onememu.app.core.OnememuNative
import com.onememu.app.data.GameLibrary
import com.onememu.app.data.Settings
import com.onememu.app.ui.SettingsActivity
import com.onememu.app.view.TouchControllerView
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Renders core video onto a SurfaceView (letterboxed, RGBA8888 bitmaps)
 * and streams core audio through an AudioTrack. Input comes from the
 * Delta-style [TouchControllerView] overlay.
 */
class EmulatorActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_ROM_PATH = "rom_path"

        /** Last unexpected crash is written here so the user can report it. */
        const val CRASH_LOG_NAME = CrashReport.FILE_NAME
    }

    private lateinit var rootView: FrameLayout
    private lateinit var surfaceView: SurfaceView
    private lateinit var controller: TouchControllerView

    private val renderThread = HandlerThread("OneMEmuRender").also { it.start() }
    private val renderHandler = Handler(renderThread.looper)
    private val mainHandler = Handler(Looper.getMainLooper())
    // ROM + core loading happens off the main thread: retro_load_game can take
    // seconds on big GBA/SNES ROMs, and blocking the UI thread for >5 s is an
    // ANR that users report as "the game crashed".
    private val loadExecutor = Executors.newSingleThreadExecutor()
    private val startAttempted = AtomicBoolean(false)

    private val bitmapLock = Any()
    private var bitmap: Bitmap? = null
    // Nearest-neighbour by default: much cheaper than filtering on big
    // upscales and gives the crisp pixel-art look.
    private val nearestPaint = Paint()
    private val smoothPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    // Only one frame may be queued for drawing: the renderer draws the latest
    // frame instead of falling behind the emulation.
    private val drawPending = AtomicBoolean(false)
    private val dstRect = RectF()

    @Volatile
    private var aspectHint = 0.0

    @Volatile
    private var audioEnabled = true

    @Volatile
    private var bilinear = false

    @Volatile
    private var fastForward = false

    private val audioLock = Any()
    private var audioTrack: AudioTrack? = null
    private var audioRate = 0

    private var romPath = ""

    @Volatile
    private var running = false

    @Volatile
    private var destroyed = false

    private val callbacks = object : OnememuNative.Callbacks {

        override fun onVideoFrame(frame: ByteBuffer, width: Int, height: Int) {
            if (!drawPending.compareAndSet(false, true)) return
            // post() can fail once the render thread has quit (e.g. the surface
            // died between compareAndSet and post); then the flag must be
            // cleared again or the picture freezes forever.
            val posted = renderHandler.post {
                try {
                    drawFrame(frame, width, height)
                } finally {
                    drawPending.set(false)
                }
            }
            if (!posted) drawPending.set(false)
        }

        override fun onAudio(samples: ByteBuffer, frames: Int) {
            if (!audioEnabled) return
            // The track is created/released on other threads; writing to a
            // released AudioTrack through a stale reference is a native crash.
            synchronized(audioLock) {
                val track = audioTrack ?: return
                try {
                    samples.rewind()
                    // Non-blocking: never stall the emulation thread when the
                    // audio buffer is full; excess samples are dropped instead.
                    track.write(samples, frames * 4, AudioTrack.WRITE_NON_BLOCKING)
                } catch (_: Exception) {
                }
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
            showFatalError(message)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installCrashLogger()
        val reportDir = getExternalFilesDir(null) ?: filesDir
        OnememuNative.nativeSetCrashReportPath(File(reportDir, CRASH_LOG_NAME).absolutePath)
        romPath = intent.getStringExtra(EXTRA_ROM_PATH) ?: ""
        if (romPath.isEmpty()) {
            finish()
            return
        }
        applySettings()
        buildUi()
        goImmersive()
        showStoredCrashReport()
    }

    /** Writes any uncaught exception to last_crash.txt before the process dies. */
    private fun installCrashLogger() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            val message = "${thread.name}: ${throwable.javaClass.name}: ${throwable.message ?: "bilinmeyen hata"}"
            val code = CrashReport.code(message, throwable)
            CrashReport.write(this, code, message, throwable)
            previous?.uncaughtException(thread, throwable)
        }
    }

    private fun applySettings() {
        audioEnabled = Settings.audioEnabled(this)
        bilinear = Settings.bilinear(this)
        if (::controller.isInitialized) {
            controller.hapticsEnabled = Settings.haptics(this)
            controller.skin = Settings.gamepadSkin(this)
        }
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
                if (!running && startAttempted.compareAndSet(false, true)) {
                    startEmulation()
                }
            }

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                renderHandler.removeCallbacksAndMessages(null)
                // A queued-but-never-drawn frame would otherwise block all
                // future presentations after the surface comes back.
                drawPending.set(false)
            }
        })

        controller = TouchControllerView(this)
        controller.hapticsEnabled = Settings.haptics(this)
        controller.skin = Settings.gamepadSkin(this)
        controller.onMaskChange = { mask ->
            if (running) OnememuNative.nativeSetJoypad(0, mask)
        }

        val menuButton = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_more)
            background = null
            setColorFilter(Color.WHITE)
            contentDescription = "Menü"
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
        toast("Oyun yükleniyor…")
        loadExecutor.execute {
            try {
                startEmulationUnsafe()
            } catch (t: Throwable) {
                showFatalError("Emülatör başlatılamadı: ${t.message ?: t.javaClass.simpleName}")
            }
            // If the activity died while loading, do not leave a loaded core
            // with a running emulation loop behind.
            if (destroyed && running) {
                OnememuNative.nativeStopGame()
            }
        }
    }

    private fun startEmulationUnsafe() {
        val corePath = coreFor(romPath)
        if (corePath == null) {
            showFatalError(
                "Desteklenmeyen dosya türü: .${romPath.substringAfterLast('.', "?")}\n" +
                    "Desteklenenler: .nes .fds .unf .unif .sfc .smc .gb .gbc .gba"
            )
            return
        }
        val rom = File(romPath)
        if (!rom.exists() || rom.length() == 0L) {
            showFatalError("ROM dosyası bulunamadı: ${rom.name}")
            return
        }
        val systemDir = File(getExternalFilesDir(null), "system").apply { mkdirs() }
        val saveDir = File(getExternalFilesDir(null), "saves").apply { mkdirs() }

        val data = try {
            rom.readBytes()
        } catch (e: Exception) {
            showFatalError("ROM okunamadı: ${e.message ?: "bilinmeyen hata"}")
            return
        }

        if (!OnememuNative.nativeLoadGame(
                corePath, romPath, data, systemDir.absolutePath, saveDir.absolutePath
            )
        ) {
            showFatalError(
                "Çekirdek yüklenemedi: ${File(corePath).name}\n" +
                    (OnememuNative.nativeLastError() ?: "Bilinmeyen hata")
            )
            return
        }
        if (destroyed) {
            OnememuNative.nativeStopGame()
            return
        }

        val srm = File(saveDir, rom.nameWithoutExtension + ".srm")
        if (srm.exists()) {
            try {
                OnememuNative.nativeLoadSram(srm.readBytes())
            } catch (_: Exception) {
            }
        }

        OnememuNative.nativeSetFrameSkip(Settings.frameSkip(this))
        OnememuNative.nativeSetFastForward(false)
        fastForward = false

        if (!OnememuNative.nativeStartGame(callbacks)) {
            showFatalError(
                "Emülasyon başlatılamadı\n" +
                    (OnememuNative.nativeLastError() ?: "Bilinmeyen hata")
            )
            return
        }
        running = true
        GameLibrary.markPlayed(this, romPath)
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
            dstRect.set(dx, dy, dx + dw, dy + dh)
            canvas.drawBitmap(bmp, null, dstRect, if (bilinear) smoothPaint else nearestPaint)
        } catch (_: Exception) {
            // never let a bad frame kill the render thread
        } finally {
            try {
                surfaceView.holder.unlockCanvasAndPost(canvas)
            } catch (_: Exception) {
            }
        }
    }

    private fun setupAudioTrack(rate: Int) {
        audioRate = rate
        if (!audioEnabled) return
        try {
            audioTrack?.pause()
            audioTrack?.release()
        } catch (_: Exception) {
        }
        val minBuf = AudioTrack.getMinBufferSize(
            rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(1024)
        // At least ~100 ms of buffer so pacing jitter never overruns it.
        val frames = maxOf(minBuf, rate / 10)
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
            .setBufferSizeInBytes(frames * 4)
            .build()
        try {
            audioTrack?.play()
        } catch (_: Exception) {
        }
    }

    private fun showMenu(anchor: View) {
        val menu = PopupMenu(this, anchor)

        val ffItem = menu.menu.add(0, 10, 0, "Hızlı ileri")
        ffItem.isCheckable = true
        ffItem.isChecked = fastForward
        menu.menu.add(0, 11, 1, "Durumu kaydet")
        menu.menu.add(0, 12, 2, "Durumu yükle")
        menu.menu.add(0, 13, 3, "Sıfırla")
        menu.menu.add(0, 14, 4, "Ayarlar")
        menu.menu.add(0, 15, 5, "Çıkış")

        menu.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                10 -> {
                    fastForward = !fastForward
                    OnememuNative.nativeSetFastForward(fastForward)
                    toast(if (fastForward) "Hızlı ileri açık" else "Hızlı ileri kapalı")
                    true
                }
                11 -> {
                    saveState()
                    true
                }
                12 -> {
                    loadState()
                    true
                }
                13 -> {
                    OnememuNative.nativeReset()
                    true
                }
                14 -> {
                    startActivity(Intent(this, SettingsActivity::class.java))
                    true
                }
                15 -> {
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
            toast("Durum kaydedilemedi")
            return
        }
        try {
            stateFile().writeBytes(bytes)
            toast("Durum kaydedildi")
        } catch (_: Exception) {
            toast("Durum kaydedilemedi")
        }
    }

    private fun loadState() {
        val file = stateFile()
        if (!file.exists()) {
            toast("Kaydedilmiş durum yok")
            return
        }
        if (OnememuNative.nativeUnserializeState(file.readBytes())) {
            toast("Durum yüklendi")
        } else {
            toast("Durum yüklenemedi")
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

    private fun showFatalError(message: String) {
        val code = CrashReport.code(message)
        mainHandler.post {
            if (isFinishing || isDestroyed) return@post
            showErrorDialog("Hata", message, code, true)
        }
    }

    private fun showStoredCrashReport() {
        val file = File(getExternalFilesDir(null) ?: filesDir, CRASH_LOG_NAME)
        if (!file.exists() || file.length() == 0L) return
        val report = try {
            file.readText()
        } catch (_: Exception) {
            file.delete()
            return
        }
        file.delete()
        val code = report.lineSequence()
            .firstOrNull { it.startsWith("error_code: ") }
            ?.removePrefix("error_code: ")
            ?: CrashReport.code(report)
        val message = report.lineSequence()
            .filterNot { it.startsWith("error_code: ") }
            .joinToString("\n")
            .ifBlank { report }
        mainHandler.post {
            if (isFinishing || isDestroyed) return@post
            showErrorDialog("Önceki hata", message, code, false)
        }
    }

    private fun showErrorDialog(title: String, message: String, code: String, finishOnClose: Boolean) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage("$message\n\nHata kodu: $code")
            .setCancelable(false)
            .setPositiveButton("Kopyala") { _, _ ->
                val clipboard = getSystemService(ClipboardManager::class.java)
                clipboard?.setPrimaryClip(
                    ClipData.newPlainText(
                        "OneMEmu hata raporu",
                        "Hata kodu: $code\n$message"
                    )
                )
                toast("Hata raporu kopyalandı")
            }
            .setNegativeButton("Kapat") { _, _ ->
                if (finishOnClose) finish()
            }
            .show()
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
            synchronized(audioLock) {
                try {
                    audioTrack?.pause()
                } catch (_: Exception) {
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        applySettings()
        if (running) {
            OnememuNative.nativeSetPaused(false)
            synchronized(audioLock) {
                if (audioEnabled) {
                    if (audioTrack == null && audioRate > 0) setupAudioTrack(audioRate)
                    try {
                        audioTrack?.play()
                    } catch (_: Exception) {
                    }
                }
            }
            goImmersive()
        }
    }

    override fun onDestroy() {
        destroyed = true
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
        loadExecutor.shutdownNow()
        super.onDestroy()
    }
}
