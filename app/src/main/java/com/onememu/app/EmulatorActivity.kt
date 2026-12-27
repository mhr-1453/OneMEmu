package com.onememu.app

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.opengl.GLSurfaceView
import android.text.InputType
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Button
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.onememu.app.core.OnememuNative
import com.onememu.app.data.CheatDatabase
import com.onememu.app.data.GameLibrary
import com.onememu.app.data.Platform
import com.onememu.app.data.RetroArchShader
import com.onememu.app.data.Settings
import com.onememu.app.ui.SettingsActivity
import com.onememu.app.view.EmulatorGLRenderer
import com.onememu.app.view.TouchControllerView
import java.io.File
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Renders core video onto a SurfaceView (letterboxed, RGBA8888 bitmaps)
 * and streams core audio through an AudioTrack. Input comes from the
 * Console-style [TouchControllerView] overlay.
 */
class EmulatorActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_ROM_PATH = "rom_path"
        const val EXTRA_RESTART = "restart_game"
    }

    private lateinit var rootView: FrameLayout
    private lateinit var surfaceView: GLSurfaceView
    private lateinit var glRenderer: EmulatorGLRenderer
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
    private val frameLock = Any()

    private class FrameTicket(val id: Long) {
        var cancelled = false
        var copying = false
        var acked = false
    }

    private var activeTicket: FrameTicket? = null
    private var nativePendingTicket: FrameTicket? = null
    private var framesEnabled = false
    private var surfaceReady = false

    @Volatile
    private var aspectHint = 0.0

    @Volatile
    private var audioEnabled = true

    @Volatile
    private var bilinear = false

    @Volatile
    private var retroShader = RetroArchShader.NONE

    @Volatile
    private var fastForward = false

    private val audioLock = Any()
    private var audioTrack: AudioTrack? = null
    private var audioRate = 0

    private var romPath = ""
    private var menuPanel: LinearLayout? = null
    private val cheatCodes = mutableListOf<String>()
    private val cheatEnabled = mutableMapOf<String, Boolean>()

    @Volatile
    private var running = false

    @Volatile
    private var destroyed = false

    private val callbacks = object : OnememuNative.Callbacks {

        override fun onVideoFrame(frame: ByteBuffer, width: Int, height: Int, frameId: Long) {
            val ticket = FrameTicket(frameId)
            val accepted = synchronized(frameLock) {
                if (!framesEnabled || activeTicket != null || nativePendingTicket != null) {
                    false
                } else {
                    activeTicket = ticket
                    nativePendingTicket = ticket
                    true
                }
            }
            if (!accepted) {
                OnememuNative.nativeFrameReleased(frameId)
                return
            }
            val posted = try {
                renderHandler.post {
                    try {
                        drawFrame(frame, width, height, ticket)
                    } catch (_: Throwable) {
                        failFrame(ticket)
                    }
                }
            } catch (_: Throwable) {
                false
            }
            if (!posted) failFrame(ticket)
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
        romPath = intent.getStringExtra(EXTRA_ROM_PATH) ?: ""
        if (romPath.isEmpty()) {
            finish()
            return
        }
        applySettings()
        buildUi()
        goImmersive()
        CrashReportDialog.showStored(this)
    }

    private fun applySettings() {
        audioEnabled = Settings.audioEnabled(this)
        bilinear = Settings.bilinear(this)
        retroShader = Settings.retroShader(this)
        if (::glRenderer.isInitialized) {
            glRenderer.shader = retroShader
            glRenderer.bilinear = bilinear
            glRenderer.aspectHint = aspectHint
            glRenderer.screenRect = if (::controller.isInitialized) controller.currentScreenRect() else null
        }
        if (::controller.isInitialized) {
            controller.hapticsEnabled = Settings.haptics(this)
            controller.platform = Platform.fromExtension(romPath.substringAfterLast('.', "").lowercase())
            applyControllerSkin()
        }
    }

    private fun applyControllerSkin() {
        controller.skin = Settings.gamepadSkin(this)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildUi() {
        val density = resources.displayMetrics.density

        rootView = FrameLayout(this).apply {
            keepScreenOn = true
            setBackgroundColor(Color.BLACK)
        }

        surfaceView = GLSurfaceView(this).apply {
            setEGLContextClientVersion(2)
            preserveEGLContextOnPause = true
            glRenderer = EmulatorGLRenderer(
                onFrameUploaded = { frameId ->
                    synchronized(frameLock) {
                        if (activeTicket?.id == frameId) activeTicket = null
                    }
                },
                onError = { message -> mainHandler.post { toast(message) } }
            )
            setRenderer(glRenderer)
            renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
        }
        surfaceView.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                synchronized(frameLock) {
                    surfaceReady = true
                    framesEnabled = !destroyed
                }
                if (!running && startAttempted.compareAndSet(false, true)) {
                    startEmulation()
                }
            }

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                goImmersive()
            }

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                synchronized(frameLock) {
                    surfaceReady = false
                }
                renderHandler.removeCallbacksAndMessages(null)
                resetFrames()
            }
        })

        controller = TouchControllerView(this)
        controller.hapticsEnabled = Settings.haptics(this)
        controller.platform = Platform.fromExtension(romPath.substringAfterLast('.', "").lowercase())
        applyControllerSkin()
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
            setOnClickListener { toggleMenuPanel() }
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

        cheatCodes.clear()
        cheatEnabled.clear()
        OnememuNative.nativeCheatReset()

        val restart = intent.getBooleanExtra(EXTRA_RESTART, false)
        if (restart) OnememuNative.nativeReset()

        val srm = File(saveDir, rom.nameWithoutExtension + ".srm")
        if (!restart && srm.exists()) {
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
            "nes", "fds", "unf", "unif" -> "nestopia"
            "sfc", "smc" -> "snes9x"
            "gb", "gbc" -> "gambatte"
            "gba" -> "mgba"
            else -> return null
        }
        // Cores are packaged by scripts/fetch-cores.sh as lib<core>_libretro.so.
        val file = File(applicationInfo.nativeLibraryDir, "lib${core}_libretro.so")
        return if (file.exists()) file.absolutePath else null
    }

    private fun releaseNativeFrame(ticket: FrameTicket) {
        val release = synchronized(frameLock) {
            if (nativePendingTicket === ticket && !ticket.acked) {
                ticket.acked = true
                nativePendingTicket = null
                true
            } else {
                false
            }
        }
        if (release) OnememuNative.nativeFrameReleased(ticket.id)
    }

    private fun failFrame(ticket: FrameTicket) {
        synchronized(frameLock) {
            ticket.cancelled = true
            if (activeTicket === ticket) activeTicket = null
        }
        releaseNativeFrame(ticket)
    }

    private fun resetFrames() {
        var release: FrameTicket? = null
        synchronized(frameLock) {
            framesEnabled = false
            activeTicket?.cancelled = true
            activeTicket = null
            val pending = nativePendingTicket
            pending?.cancelled = true
            if (pending != null) {
                if (pending.acked) {
                    nativePendingTicket = null
                } else if (!pending.copying) {
                    pending.acked = true
                    nativePendingTicket = null
                    release = pending
                }
            }
        }
        release?.let { OnememuNative.nativeFrameReleased(it.id) }
    }

    private fun drawFrame(frame: ByteBuffer, width: Int, height: Int, ticket: FrameTicket) {
        val shouldCopy = synchronized(frameLock) {
            if (ticket.cancelled || ticket.acked) {
                false
            } else {
                ticket.copying = true
                true
            }
        }
        if (!shouldCopy) {
            failFrame(ticket)
            return
        }
        if (width <= 0 || height <= 0) {
            failFrame(ticket)
            return
        }
        try {
            val bmp: Bitmap
            synchronized(bitmapLock) {
                val old = bitmap
                bmp = if (old == null || old.width != width || old.height != height) {
                    Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                        bitmap = it
                    }
                } else {
                    old
                }
            }
            frame.rewind()
            bmp.copyPixelsFromBuffer(frame)
            releaseNativeFrame(ticket)
            val shouldRender = synchronized(frameLock) {
                !ticket.cancelled && activeTicket === ticket
            }
            if (shouldRender) {
                glRenderer.aspectHint = aspectHint
                glRenderer.shader = retroShader
                glRenderer.bilinear = bilinear
                glRenderer.screenRect = if (::controller.isInitialized) controller.currentScreenRect() else null
                surfaceView.queueEvent {
                    glRenderer.setFrame(bmp, ticket.id)
                    surfaceView.requestRender()
                }
            }
        } catch (_: Throwable) {
            failFrame(ticket)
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

    private fun toggleMenuPanel() {
        if (menuPanel != null) {
            hideMenuPanel()
            return
        }
        val density = resources.displayMetrics.density
        val panelWidth = (resources.displayMetrics.widthPixels * 0.45f).toInt()
            .coerceAtLeast((280 * density).toInt())
            .coerceAtMost(resources.displayMetrics.widthPixels)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                panelWidth,
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.END
            )
            setPadding(
                (16 * density).toInt(),
                (12 * density).toInt(),
                (16 * density).toInt(),
                (12 * density).toInt()
            )
            elevation = 24 * density
            background = GradientDrawable().apply {
                setColor(Color.rgb(18, 18, 24))
                cornerRadii = floatArrayOf(
                    24 * density, 24 * density,
                    0f, 0f,
                    0f, 0f,
                    24 * density, 24 * density
                )
            }
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (12 * density).toInt())
        }
        val close = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_close_clear_cancel)
            background = null
            setColorFilter(Color.WHITE)
            contentDescription = "Kapat"
            layoutParams = LinearLayout.LayoutParams(
                (28 * density).toInt(),
                (28 * density).toInt()
            )
            setOnClickListener { toggleMenuPanel() }
        }
        val title = TextView(this).apply {
            text = "Oyun Menüsü"
            setTextColor(Color.WHITE)
            textSize = 20f
            setPadding((12 * density).toInt(), 0, 0, 0)
        }
        header.addView(close)
        header.addView(title)
        panel.addView(header)
        addMenuItem(panel, android.R.drawable.ic_menu_save, "Kaydet") { showStateSlots(true) }
        addMenuItem(panel, android.R.drawable.ic_menu_revert, "Yükle") { showStateSlots(false) }
        addMenuItem(panel, android.R.drawable.ic_menu_close_clear_cancel, "Çık") { finish() }
        addMenuItem(panel, android.R.drawable.ic_menu_rotate, "Yeniden başlat") {
            OnememuNative.nativeReset()
            toast("Oyun yeniden başlatıldı")
        }
        addMenuToggle(panel, android.R.drawable.ic_menu_set_as, "Sesi Kapat", !audioEnabled) { muted ->
            setAudioMuted(muted)
        }
        addMenuToggle(panel, android.R.drawable.ic_media_ff, "Hızlı-Ileri", fastForward) { enabled ->
            fastForward = enabled
            OnememuNative.nativeSetFastForward(enabled)
            toast(if (enabled) "Hızlı ileri açık" else "Hızlı ileri kapalı")
        }
        addMenuItem(panel, android.R.drawable.ic_menu_preferences, "Kontrolleri düzenle") {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        addMenuItem(panel, android.R.drawable.ic_menu_info_details, "Ayarlar") {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        addMenuItem(panel, android.R.drawable.ic_menu_compass, "Hileler") { showCheats() }
        rootView.addView(panel)
        menuPanel = panel
    }

    private fun hideMenuPanel() {
        menuPanel?.let { rootView.removeView(it) }
        menuPanel = null
    }

    private fun addMenuItem(
        parent: LinearLayout,
        iconRes: Int,
        title: String,
        onClick: () -> Unit
    ) {
        val density = resources.displayMetrics.density
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (10 * density).toInt(), 0, (10 * density).toInt())
        }
        row.addView(
            ImageView(this).apply {
                setImageResource(iconRes)
                setColorFilter(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(
                    (24 * density).toInt(),
                    (24 * density).toInt()
                ).apply { marginEnd = (16 * density).toInt() }
            }
        )
        row.addView(
            TextView(this).apply {
                text = title
                setTextColor(Color.WHITE)
                textSize = 16f
            }
        )
        row.setOnClickListener { onClick() }
        parent.addView(row)
    }

    private fun addMenuToggle(
        parent: LinearLayout,
        iconRes: Int,
        title: String,
        checked: Boolean,
        onChanged: (Boolean) -> Unit
    ) {
        val density = resources.displayMetrics.density
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (10 * density).toInt(), 0, (10 * density).toInt())
        }
        row.addView(
            ImageView(this).apply {
                setImageResource(iconRes)
                setColorFilter(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(
                    (24 * density).toInt(),
                    (24 * density).toInt()
                ).apply { marginEnd = (16 * density).toInt() }
            }
        )
        row.addView(
            TextView(this).apply {
                text = title
                setTextColor(Color.WHITE)
                textSize = 16f
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
        )
        val toggle = Switch(this).apply {
            isChecked = checked
            setOnCheckedChangeListener { _, isChecked -> onChanged(isChecked) }
        }
        row.addView(toggle)
        row.setOnClickListener { toggle.isChecked = !toggle.isChecked }
        parent.addView(row)
    }

    private fun setAudioMuted(muted: Boolean) {
        audioEnabled = !muted
        Settings.setAudioEnabled(this, audioEnabled)
        synchronized(audioLock) {
            if (audioEnabled) {
                if (audioTrack == null && audioRate > 0) setupAudioTrack(audioRate)
                try {
                    audioTrack?.play()
                } catch (_: Exception) {
                }
            } else {
                try {
                    audioTrack?.pause()
                } catch (_: Exception) {
                }
            }
        }
        toast(if (muted) "Ses kapatıldı" else "Ses açıldı")
    }

    private fun showStateSlots(save: Boolean) {
        val density = resources.displayMetrics.density
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                (20 * density).toInt(),
                (20 * density).toInt(),
                (20 * density).toInt(),
                (20 * density).toInt()
            )
            background = GradientDrawable().apply {
                setColor(Color.rgb(25, 27, 32))
                cornerRadius = 24 * density
            }
        }
        container.addView(
            TextView(this).apply {
                text = if (save) "← Kaydet" else "← Yükle"
                setTextColor(Color.WHITE)
                textSize = 20f
                setPadding(0, 0, 0, (16 * density).toInt())
            }
        )
        val dialog = AlertDialog.Builder(this)
            .setView(container)
            .setNegativeButton("Kapat", null)
            .create()
        (1..4).forEach { slot ->
            val file = stateFile(slot)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, (8 * density).toInt(), 0, (8 * density).toInt())
            }
            val image = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    (96 * density).toInt(),
                    (72 * density).toInt()
                )
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(Color.rgb(36, 39, 46))
                val thumbnail = thumbnailFile(slot)
                val decoded = if (thumbnail.exists()) {
                    BitmapFactory.decodeFile(thumbnail.absolutePath)
                } else {
                    currentThumbnail()
                }
                if (decoded != null) {
                    setImageBitmap(decoded)
                } else {
                    setImageResource(android.R.drawable.ic_menu_gallery)
                    setColorFilter(Color.DKGRAY)
                }
            }
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f
                )
                setPadding((12 * density).toInt(), 0, 0, 0)
            }
            texts.addView(
                TextView(this).apply {
                    text = "Durum $slot"
                    setTextColor(Color.WHITE)
                    textSize = 16f
                }
            )
            texts.addView(
                TextView(this).apply {
                    text = if (file.exists()) {
                        SimpleDateFormat("dd MMM yyyy HH:mm:ss", Locale.getDefault())
                            .format(Date(file.lastModified()))
                    } else {
                        "Boş"
                    }
                    setTextColor(Color.LTGRAY)
                    textSize = 13f
                    setPadding(0, (4 * density).toInt(), 0, 0)
                }
            )
            row.addView(image)
            row.addView(texts)
            row.setOnClickListener {
                if (save) saveState(slot) else loadState(slot)
                dialog.dismiss()
            }
            container.addView(row)
        }
        dialog.show()
    }

    private fun thumbnailFile(slot: Int): File {
        val dir = File(getExternalFilesDir(null), "states").apply { mkdirs() }
        return File(dir, File(romPath).nameWithoutExtension + ".state$slot.jpg")
    }

    private fun currentThumbnail(): Bitmap? {
        val source = synchronized(bitmapLock) {
            bitmap?.let { Bitmap.createBitmap(it) }
        } ?: return null
        return try {
            Bitmap.createScaledBitmap(source, 96, 72, true).also { thumbnail ->
                if (thumbnail !== source) source.recycle()
            }
        } catch (_: Exception) {
            source.recycle()
            null
        }
    }

    private fun saveStateThumbnail(slot: Int) {
        try {
            val source = synchronized(bitmapLock) {
                bitmap?.let { Bitmap.createBitmap(it) }
            } ?: return
            try {
                val thumbnail = Bitmap.createScaledBitmap(source, 160, 120, true)
                thumbnailFile(slot).outputStream().use { output ->
                    thumbnail.compress(Bitmap.CompressFormat.JPEG, 80, output)
                }
                if (thumbnail !== source) thumbnail.recycle()
            } finally {
                source.recycle()
            }
        } catch (_: Exception) {
        }
    }

    private fun stateFile(slot: Int = 1): File {
        val dir = File(getExternalFilesDir(null), "states").apply { mkdirs() }
        return File(dir, File(romPath).nameWithoutExtension + ".state$slot")
    }

    private fun saveState(slot: Int = 1) {
        val bytes = OnememuNative.nativeSerializeState()
        if (bytes == null) {
            toast("Durum kaydedilemedi")
            return
        }
        try {
            stateFile(slot).writeBytes(bytes)
            saveStateThumbnail(slot)
            toast("Durum $slot kaydedildi")
        } catch (_: Exception) {
            toast("Durum kaydedilemedi")
        }
    }

    private fun loadState(slot: Int = 1) {
        val file = stateFile(slot)
        if (!file.exists()) {
            toast("Kaydedilmiş durum yok")
            return
        }
        if (OnememuNative.nativeUnserializeState(file.readBytes())) {
            toast("Durum $slot yüklendi")
        } else {
            toast("Durum yüklenemedi")
        }
    }

    private fun showCheats() {
        val density = resources.displayMetrics.density
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                (20 * density).toInt(),
                (20 * density).toInt(),
                (20 * density).toInt(),
                (20 * density).toInt()
            )
            background = GradientDrawable().apply {
                setColor(Color.rgb(25, 27, 32))
                cornerRadius = 24 * density
            }
        }
        container.addView(
            TextView(this).apply {
                text = "Hileler • ${File(romPath).nameWithoutExtension}"
                setTextColor(Color.WHITE)
                textSize = 20f
            }
        )
        val status = TextView(this).apply {
            text = "Hazır hileler yükleniyor…"
            setTextColor(Color.LTGRAY)
            textSize = 13f
            setPadding(0, (8 * density).toInt(), 0, (8 * density).toInt())
        }
        container.addView(status)
        container.addView(
            TextView(this).apply {
                text = "Tüm oyunları tara"
                setTextColor(Color.rgb(191, 247, 54))
                textSize = 14f
                setPadding(0, (4 * density).toInt(), 0, (8 * density).toInt())
                setOnClickListener { scanAllGames(status) }
            }
        )
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        container.addView(
            ScrollView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    (300 * density).toInt()
                )
                addView(list)
            }
        )
        val input = EditText(this).apply {
            hint = "Özel cheat kodu"
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT
            setTextColor(Color.WHITE)
            setHintTextColor(Color.LTGRAY)
            setPadding(0, (12 * density).toInt(), 0, (12 * density).toInt())
        }
        container.addView(input)
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val reset = Button(this).apply {
            text = "Tümünü sıfırla"
            setTextColor(Color.WHITE)
            setOnClickListener {
                if (OnememuNative.nativeCheatReset()) {
                    cheatCodes.clear()
                    cheatEnabled.clear()
                    status.text = "Hileler sıfırlandı"
                    loadReadyCheats(status, list, density)
                } else {
                    status.text = "Cheat desteklenmiyor"
                }
            }
        }
        val add = Button(this).apply {
            text = "Ekle"
            setBackgroundColor(Color.rgb(191, 247, 54))
            setTextColor(Color.rgb(11, 11, 20))
            setOnClickListener {
                val code = input.text.toString().trim()
                if (code.isEmpty()) {
                    status.text = "Cheat kodu gir"
                } else if (setCheatEnabled(code, true)) {
                    input.text.clear()
                    status.text = "Hile eklendi"
                } else {
                    status.text = "Cheat eklenemedi; çekirdek desteklemiyor olabilir"
                }
            }
        }
        buttons.addView(reset)
        buttons.addView(add)
        container.addView(buttons)
        val dialog = AlertDialog.Builder(this)
            .setView(container)
            .setNegativeButton("Kapat", null)
            .create()
        dialog.show()
        loadReadyCheats(status, list, density)
    }

    private fun loadReadyCheats(status: TextView, list: LinearLayout, density: Float) {
        val platform = Platform.fromExtension(romPath.substringAfterLast('.', "").lowercase())
        if (platform == null) {
            status.text = "Bu platform için cheat veritabanı yok"
            return
        }
        loadExecutor.execute {
            try {
                val cheats = CheatDatabase.findCheats(platform, File(romPath).nameWithoutExtension)
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    list.removeAllViews()
                    if (cheats.isEmpty()) {
                        status.text = "Hazır cheat bulunamadı"
                    } else {
                        status.text = "${cheats.size} hazır cheat bulundu. Uygulamak için dokun."
                        cheats.forEach { item ->
                            list.addView(
                                createCheatRow(
                                    item.description,
                                    item.code,
                                    cheatEnabled[item.code] ?: false,
                                    density
                                ) { enabled ->
                                    setCheatEnabled(item.code, enabled)
                                }
                            )
                        }
                    }
                }
            } catch (error: Exception) {
                mainHandler.post {
                    status.text = "Veritabanına ulaşılamadı: ${error.message ?: "bilinmeyen hata"}"
                }
            }
        }
    }

    private fun scanAllGames(status: TextView) {
        loadExecutor.execute {
            val games = GameLibrary.load(this@EmulatorActivity)
            if (games.isEmpty()) {
                mainHandler.post { status.text = "Kütüphane boş" }
            } else {
                var matches = 0
                games.forEachIndexed { index, game ->
                    try {
                        val cheats = CheatDatabase.findCheats(
                            game.platform,
                            File(game.path).nameWithoutExtension
                        )
                        if (cheats.isNotEmpty()) matches++
                    } catch (_: Exception) {
                    }
                    mainHandler.post {
                        status.text = "Taranıyor: ${index + 1}/${games.size}"
                    }
                }
                mainHandler.post {
                    status.text = "$matches/${games.size} oyunda hazır cheat bulundu"
                }
            }
        }
    }

    private fun setCheatEnabled(code: String, enabled: Boolean): Boolean {
        val existing = cheatCodes.indexOf(code)
        val isNew = existing < 0
        val index = if (isNew) cheatCodes.size else existing
        if (!OnememuNative.nativeCheatSet(index, enabled, code)) return false
        if (isNew) cheatCodes.add(code)
        cheatEnabled[code] = enabled
        toast(if (enabled) "Hile açıldı" else "Hile kapatıldı")
        return true
    }

    private fun createCheatRow(
        description: String,
        code: String,
        enabled: Boolean,
        density: Float,
        onToggle: (Boolean) -> Boolean
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                (12 * density).toInt(),
                (10 * density).toInt(),
                (12 * density).toInt(),
                (10 * density).toInt()
            )
            setBackgroundColor(Color.rgb(36, 39, 46))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (6 * density).toInt() }
        }
        var currentEnabled = enabled
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(
            TextView(this).apply {
                text = description
                setTextColor(Color.WHITE)
                textSize = 15f
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
        )
        val stateText = TextView(this).apply {
            setPadding((8 * density).toInt(), 0, (8 * density).toInt(), 0)
            textSize = 12f
        }
        fun updateState() {
            stateText.text = if (currentEnabled) "AÇIK" else "KAPALI"
            stateText.setTextColor(
                if (currentEnabled) Color.rgb(191, 247, 54) else Color.LTGRAY
            )
        }
        updateState()
        val toggle = Switch(this).apply { isChecked = currentEnabled }
        lateinit var listener: CompoundButton.OnCheckedChangeListener
        listener = CompoundButton.OnCheckedChangeListener { _, isChecked ->
            if (onToggle(isChecked)) {
                currentEnabled = isChecked
                updateState()
            } else {
                toggle.setOnCheckedChangeListener(null)
                toggle.isChecked = currentEnabled
                toggle.setOnCheckedChangeListener(listener)
            }
        }
        toggle.setOnCheckedChangeListener(listener)
        header.addView(toggle)
        row.addView(header)
        val codeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        codeRow.addView(
            TextView(this).apply {
                text = code
                setTextColor(Color.rgb(191, 247, 54))
                textSize = 12f
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
        )
        codeRow.addView(stateText)
        row.addView(codeRow)
        row.setOnClickListener { toggle.isChecked = !toggle.isChecked }
        return row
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
        if (::rootView.isInitialized) hideMenuPanel()
        if (::surfaceView.isInitialized) surfaceView.onPause()
        if (running) {
            OnememuNative.nativeSetPaused(true)
            resetFrames()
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
        if (::surfaceView.isInitialized) surfaceView.onResume()
        applySettings()
        synchronized(frameLock) {
            framesEnabled = surfaceReady && !destroyed
        }
        OnememuNative.nativeSetPaused(false)
        if (running) {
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
        resetFrames()
        if (::surfaceView.isInitialized) surfaceView.onPause()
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
