package com.onememu.app

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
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
import android.text.TextUtils
import android.graphics.Typeface
import android.view.Gravity
import android.view.KeyEvent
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
import com.onememu.app.data.AppLanguage
import com.onememu.app.data.CheatDatabase
import com.onememu.app.data.GameLibrary
import com.onememu.app.data.GamepadSkin
import com.onememu.app.data.Platform
import com.onememu.app.data.RetroArchShader
import com.onememu.app.data.Settings
import com.onememu.app.data.TvPairingManager
import com.onememu.app.ui.SettingsActivity
import com.onememu.app.ui.syncLanguage
import com.onememu.app.ui.text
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

        private val gamepadKeys = mapOf(
            KeyEvent.KEYCODE_DPAD_UP to (1 shl 4),
            KeyEvent.KEYCODE_DPAD_DOWN to (1 shl 5),
            KeyEvent.KEYCODE_DPAD_LEFT to (1 shl 6),
            KeyEvent.KEYCODE_DPAD_RIGHT to (1 shl 7),
            KeyEvent.KEYCODE_BUTTON_B to (1 shl 0),
            KeyEvent.KEYCODE_BUTTON_Y to (1 shl 1),
            KeyEvent.KEYCODE_BUTTON_SELECT to (1 shl 2),
            KeyEvent.KEYCODE_BUTTON_START to (1 shl 3),
            KeyEvent.KEYCODE_BUTTON_A to (1 shl 8),
            KeyEvent.KEYCODE_BUTTON_X to (1 shl 9),
            KeyEvent.KEYCODE_BUTTON_L1 to (1 shl 10),
            KeyEvent.KEYCODE_BUTTON_R1 to (1 shl 11),
            KeyEvent.KEYCODE_BUTTON_L2 to (1 shl 10),
            KeyEvent.KEYCODE_BUTTON_R2 to (1 shl 11),
            KeyEvent.KEYCODE_DPAD_CENTER to (1 shl 8),
            KeyEvent.KEYCODE_ENTER to (1 shl 3),
            KeyEvent.KEYCODE_ESCAPE to (1 shl 0)
        )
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
    private var firstMenuRow: View? = null
    private val cheatCodes = mutableListOf<String>()
    private val cheatEnabled = mutableMapOf<String, Boolean>()

    @Volatile
    private var running = false

    private var uiLanguage = AppLanguage.EN

    private var touchMask = 0
    private var physicalMask = 0
    private var remoteMask = 0
    private val pressedGamepadKeys = mutableSetOf<Int>()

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
        syncLanguage(this)
        uiLanguage = Settings.language(this)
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
            controller.hapticsEnabled = false
            controller.platform = Platform.fromExtension(romPath.substringAfterLast('.', "").lowercase())
            applyControllerSkin()
        }
    }

    private fun applyControllerSkin() {
        val skin = GamepadSkin.NONE
        controller.tvMode = isTvDevice(this)
        controller.skin = skin
        controller.visibility = if (skin == GamepadSkin.NONE) View.GONE else View.VISIBLE
        if (::glRenderer.isInitialized) {
            glRenderer.screenRect = controller.currentScreenRect()
        }
    }

    private fun updateJoypad() {
        if (running) OnememuNative.nativeSetJoypad(0, touchMask or physicalMask or remoteMask)
    }

    private fun updatePhysicalMask() {
        physicalMask = pressedGamepadKeys.fold(0) { mask, key ->
            mask or (gamepadKeys[key] ?: 0)
        }
        updateJoypad()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (isTvDevice(this) && (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_MENU)) {
            if (event?.repeatCount == 0) toggleMenuPanel()
            return true
        }
        if (menuPanel != null && isTvDevice(this)) {
            return super.onKeyDown(keyCode, event)
        }
        if (gamepadKeys.containsKey(keyCode)) {
            pressedGamepadKeys.add(keyCode)
            updatePhysicalMask()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if (isTvDevice(this) && (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_MENU)) {
            return true
        }
        if (menuPanel != null && isTvDevice(this)) {
            return super.onKeyUp(keyCode, event)
        }
        if (gamepadKeys.containsKey(keyCode)) {
            pressedGamepadKeys.remove(keyCode)
            updatePhysicalMask()
            return true
        }
        return super.onKeyUp(keyCode, event)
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
        controller.hapticsEnabled = false
        controller.platform = Platform.fromExtension(romPath.substringAfterLast('.', "").lowercase())
        applyControllerSkin()
        controller.onMaskChange = { mask ->
            touchMask = mask
            updateJoypad()
        }
        TvPairingManager.maskListener = { mask ->
            runOnUiThread {
                remoteMask = mask
                updateJoypad()
            }
        }

        val menuButton = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_more)
            background = null
            setColorFilter(Color.WHITE)
            contentDescription = text("Menü", "Menu")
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
                showFatalError(text("Emülatör başlatılamadı: ${t.message ?: t.javaClass.simpleName}", "Emulator could not be started: ${t.message ?: t.javaClass.simpleName}"))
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
                text("Desteklenmeyen dosya türü: .${romPath.substringAfterLast('.', "?")}\n", "Unsupported file type: .${romPath.substringAfterLast('.', "?")}\n") +
                    text("Desteklenenler: .nes .fds .unf .unif .sfc .smc .gb .gbc .gba", "Supported: .nes .fds .unf .unif .sfc .smc .gb .gbc .gba")
            )
            return
        }
        val rom = File(romPath)
        if (!rom.exists() || rom.length() == 0L) {
            showFatalError(text("ROM dosyası bulunamadı: ${rom.name}", "ROM file not found: ${rom.name}"))
            return
        }
        val systemDir = File(getExternalFilesDir(null), "system").apply { mkdirs() }
        val saveDir = File(getExternalFilesDir(null), "saves").apply { mkdirs() }

        val data = try {
            rom.readBytes()
        } catch (e: Exception) {
            showFatalError(text("ROM okunamadı: ${e.message ?: "bilinmeyen hata"}", "ROM could not be read: ${e.message ?: "unknown error"}"))
            return
        }

        if (!OnememuNative.nativeLoadGame(
                corePath, romPath, data, systemDir.absolutePath, saveDir.absolutePath
            )
        ) {
            showFatalError(
                text("Çekirdek yüklenemedi: ${File(corePath).name}\n", "Core could not be loaded: ${File(corePath).name}\n") +
                    (OnememuNative.nativeLastError() ?: text("Bilinmeyen hata", "Unknown error"))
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
                text("Emülasyon başlatılamadı\n", "Emulation could not be started\n") +
                    (OnememuNative.nativeLastError() ?: text("Bilinmeyen hata", "Unknown error"))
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
            setMenuPaused(false)
            return
        }
        firstMenuRow = null
        val density = resources.displayMetrics.density
        val metrics = resources.displayMetrics
        val portrait = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        val desired = metrics.widthPixels * (if (portrait) 0.88f else 0.46f)
        val panelWidth = desired
            .coerceAtMost((if (portrait) 380f else 360f) * density)
            .coerceAtLeast(minOf(280f * density, metrics.widthPixels * 0.90f))
            .toInt()
        val margin = ((if (portrait) 8f else 12f) * density).toInt()
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                panelWidth,
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.END
            ).apply {
                setMargins(0, margin, margin, margin)
            }
            setPadding(
                (18 * density).toInt(),
                (18 * density).toInt(),
                (18 * density).toInt(),
                (14 * density).toInt()
            )
            elevation = 14f * density
            background = GradientDrawable().apply {
                setColor(Color.rgb(16, 18, 24))
                setStroke((1 * density).toInt().coerceAtLeast(1), Color.rgb(44, 48, 60))
                cornerRadius = 26 * density
            }
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            isVerticalScrollBarEnabled = false
            addView(content)
        }
        panel.addView(scroll)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (14 * density).toInt())
        }
        val titles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        titles.addView(
            TextView(this).apply {
                text = text("Oyun Menüsü", "Game Menu")
                setTextColor(Color.rgb(245, 247, 252))
                textSize = 21f
                setTypeface(typeface, Typeface.BOLD)
            }
        )
        titles.addView(
            TextView(this).apply {
                text = File(romPath).nameWithoutExtension
                setTextColor(Color.rgb(132, 139, 162))
                textSize = 12.5f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, (2 * density).toInt(), 0, 0)
            }
        )
        val close = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_close_clear_cancel)
            setColorFilter(Color.rgb(244, 246, 252))
            contentDescription = text("Kapat", "Close")
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding((10 * density).toInt(), (10 * density).toInt(), (10 * density).toInt(), (10 * density).toInt())
            layoutParams = LinearLayout.LayoutParams(
                (40 * density).toInt(),
                (40 * density).toInt()
            )
            makeIconButtonFocusable(this, 20f)
            setOnClickListener { toggleMenuPanel() }
        }
        header.addView(titles)
        header.addView(close)
        content.addView(header)
addMenuSection(content, text("DURUM", "STATE"))
        addMenuItem(content, android.R.drawable.ic_menu_save, text("Kaydet", "Save")) { showStateSlots(true) }
        addMenuItem(content, android.R.drawable.ic_menu_revert, text("Yükle", "Load")) { showStateSlots(false) }
        addMenuSection(content, text("OYUN", "GAME"))
        addMenuItem(content, android.R.drawable.ic_menu_rotate, text("Yeniden başlat", "Restart")) {
            OnememuNative.nativeReset()
            toast(text("Oyun yeniden başlatıldı", "Game restarted"))
        }
        addMenuItem(content, android.R.drawable.ic_menu_compass, text("Hileler", "Cheats")) { showCheats() }
        addMenuItem(content, android.R.drawable.ic_menu_close_clear_cancel, text("Çık", "Exit")) { finish() }
        addMenuSection(content, text("AYARLAR", "SETTINGS"))
        addMenuToggle(content, android.R.drawable.ic_menu_set_as, text("Sesi Kapat", "Mute"), !audioEnabled) { muted ->
            setAudioMuted(muted)
        }
        addMenuToggle(content, android.R.drawable.ic_media_ff, text("Hızlı İleri", "Fast-forward"), fastForward) { enabled ->
            fastForward = enabled
            OnememuNative.nativeSetFastForward(enabled)
            toast(if (enabled) text("Hızlı ileri açık", "Fast-forward on") else text("Hızlı ileri kapalı", "Fast-forward off"))
        }
        addMenuItem(content, android.R.drawable.ic_menu_info_details, text("Ayarlar", "Settings")) {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        rootView.addView(panel)
        menuPanel = panel
        setMenuPaused(true)
        if (isTvDevice(this)) {
            panel.post { firstMenuRow?.requestFocus() }
        }
    }

    private fun hideMenuPanel() {
        menuPanel?.let { rootView.removeView(it) }
        menuPanel = null
        firstMenuRow = null
    }

    private fun setMenuPaused(paused: Boolean) {
        if (!running) return
        OnememuNative.nativeSetPaused(paused)
        try {
            loadExecutor.execute {
                synchronized(audioLock) {
                    try {
                        if (paused) {
                            audioTrack?.pause()
                        } else if (audioEnabled) {
                            if (audioTrack == null && audioRate > 0) setupAudioTrack(audioRate)
                            audioTrack?.play()
                        }
                    } catch (_: Exception) {
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun makeRowFocusable(row: LinearLayout, baseColor: Int, radiusDp: Float) {
        val density = resources.displayMetrics.density
        row.isFocusable = true
        row.isFocusableInTouchMode = false
        row.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN &&
                (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER ||
                    keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)
            ) {
                row.performClick()
                true
            } else false
        }
        fun updateBackground(focused: Boolean) {
            row.background = GradientDrawable().apply {
                setColor(if (focused) Color.rgb(46, 51, 66) else baseColor)
                if (focused) {
                    setStroke((2 * density).toInt().coerceAtLeast(2), Color.rgb(191, 247, 54))
                } else {
                    setStroke((1 * density).toInt().coerceAtLeast(1), Color.rgb(46, 49, 62))
                }
                cornerRadius = radiusDp * density
            }
        }
        updateBackground(false)
        row.setOnFocusChangeListener { _, hasFocus -> updateBackground(hasFocus) }
    }

    private fun makeIconButtonFocusable(button: ImageButton, radiusDp: Float) {
        val density = resources.displayMetrics.density
        button.isFocusable = true
        fun updateBackground(focused: Boolean) {
            button.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (focused) Color.rgb(46, 51, 66) else Color.rgb(30, 32, 42))
                if (focused) {
                    setStroke((2 * density).toInt().coerceAtLeast(2), Color.rgb(191, 247, 54))
                } else {
                    setStroke((1 * density).toInt().coerceAtLeast(1), Color.rgb(52, 55, 68))
                }
            }
        }
        updateBackground(false)
        button.setOnFocusChangeListener { _, hasFocus -> updateBackground(hasFocus) }
        button.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN &&
                (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER)
            ) {
                button.performClick()
                true
            } else false
        }
    }

    private fun makeTextFocusable(view: TextView) {
        view.isFocusable = true
        view.setOnFocusChangeListener { _, hasFocus ->
            view.setBackgroundColor(if (hasFocus) Color.rgb(46, 51, 66) else Color.TRANSPARENT)
        }
    }

    private fun addMenuSection(parent: LinearLayout, label: String) {
        val density = resources.displayMetrics.density
        parent.addView(
            TextView(this).apply {
                text = label
                setTextColor(Color.rgb(126, 134, 156))
                textSize = 10.5f
                letterSpacing = 0.16f
                setTypeface(typeface, Typeface.BOLD)
                setPadding((6 * density).toInt(), (12 * density).toInt(), 0, (8 * density).toInt())
            }
        )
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
            minimumHeight = (58 * density).toInt()
            setPadding((14 * density).toInt(), (10 * density).toInt(), (14 * density).toInt(), (10 * density).toInt())
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * density).toInt() }
            makeRowFocusable(this, Color.rgb(24, 27, 35), 18f)
            if (firstMenuRow == null) firstMenuRow = this
        }
        val iconBox = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                (38 * density).toInt(),
                (38 * density).toInt()
            ).apply { marginEnd = (14 * density).toInt() }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(34, 38, 49))
                setStroke((1 * density).toInt().coerceAtLeast(1), Color.rgb(52, 56, 70))
            }
        }
        iconBox.addView(
            ImageView(this).apply {
                setImageResource(iconRes)
                setColorFilter(Color.rgb(205, 212, 232))
                layoutParams = FrameLayout.LayoutParams(
                    (20 * density).toInt(),
                    (20 * density).toInt(),
                    Gravity.CENTER
                )
            }
        )
        row.addView(iconBox)
        row.addView(
            TextView(this).apply {
                text = title
                setTextColor(Color.rgb(243, 245, 251))
                textSize = 16f
                setTypeface(typeface, Typeface.NORMAL)
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        row.addView(
            TextView(this).apply {
                text = "\u203a"
                setTextColor(Color.rgb(118, 126, 148))
                textSize = 20f
                setPadding((8 * density).toInt(), 0, 0, 0)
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
            minimumHeight = (58 * density).toInt()
            setPadding((14 * density).toInt(), (10 * density).toInt(), (14 * density).toInt(), (10 * density).toInt())
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * density).toInt() }
            makeRowFocusable(this, Color.rgb(24, 27, 35), 18f)
            if (firstMenuRow == null) firstMenuRow = this
        }
        val iconBox = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                (38 * density).toInt(),
                (38 * density).toInt()
            ).apply { marginEnd = (14 * density).toInt() }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(34, 38, 49))
                setStroke((1 * density).toInt().coerceAtLeast(1), Color.rgb(52, 56, 70))
            }
        }
        iconBox.addView(
            ImageView(this).apply {
                setImageResource(iconRes)
                setColorFilter(Color.rgb(205, 212, 232))
                layoutParams = FrameLayout.LayoutParams(
                    (20 * density).toInt(),
                    (20 * density).toInt(),
                    Gravity.CENTER
                )
            }
        )
        row.addView(iconBox)
        row.addView(
            TextView(this).apply {
                text = title
                setTextColor(Color.rgb(243, 245, 251))
                textSize = 16f
                setTypeface(typeface, Typeface.NORMAL)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
        )
        val toggle = Switch(this).apply {
            isChecked = checked
            isFocusable = false
            thumbTintList = ColorStateList(
                arrayOf(
                    intArrayOf(android.R.attr.state_checked),
                    intArrayOf()
                ),
                intArrayOf(Color.rgb(16, 18, 24), Color.rgb(232, 235, 242))
            )
            trackTintList = ColorStateList(
                arrayOf(
                    intArrayOf(android.R.attr.state_checked),
                    intArrayOf()
                ),
                intArrayOf(Color.rgb(191, 247, 54), Color.rgb(64, 68, 82))
            )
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
            if (audioEnabled && menuPanel == null) {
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
        toast(if (muted) text("Ses kapatıldı", "Audio muted") else text("Ses açıldı", "Audio unmuted"))
    }

    private fun styleDialog(dialog: AlertDialog, cornerRadiusDp: Float = 28f) {
        val density = resources.displayMetrics.density
        dialog.window?.setBackgroundDrawable(
            GradientDrawable().apply {
                setColor(Color.rgb(25, 27, 32))
                cornerRadius = cornerRadiusDp * density
            }
        )
    }

    private fun roundedButtonBackground(color: Int, density: Float): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = 20 * density
        }

    private fun showStateSlots(save: Boolean) {
        val density = resources.displayMetrics.density
        val displayedBitmaps = mutableListOf<Bitmap>()
        val displayedImages = mutableListOf<ImageView>()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                (24 * density).toInt(),
                (24 * density).toInt(),
                (24 * density).toInt(),
                (24 * density).toInt()
            )
            background = GradientDrawable().apply {
                setColor(Color.rgb(25, 27, 32))
                cornerRadius = 28 * density
            }
        }
        container.addView(
            TextView(this).apply {
                text = if (save) text("Kaydet", "Save") else text("Yükle", "Load")
                setTextColor(Color.WHITE)
                textSize = 24f
                setPadding(0, 0, 0, (20 * density).toInt())
            }
        )
        val rows = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val scrollHeight = (resources.displayMetrics.heightPixels * 0.40f).toInt()
            .coerceAtLeast((160 * density).toInt())
        container.addView(
            ScrollView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    scrollHeight
                )
                addView(rows)
            }
        )
        val dialog = AlertDialog.Builder(this)
            .setView(container)
            .setNegativeButton(text("Kapat", "Close"), null)
            .create()
        styleDialog(dialog)
        dialog.setOnDismissListener {
            displayedImages.forEach { it.setImageBitmap(null) }
            displayedBitmaps.forEach { bitmap ->
                if (!bitmap.isRecycled) bitmap.recycle()
            }
            displayedBitmaps.clear()
            displayedImages.clear()
        }
        (1..4).forEach { slot ->
            val file = stateFile(slot)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(
                    (12 * density).toInt(),
                    (10 * density).toInt(),
                    (12 * density).toInt(),
                    (10 * density).toInt()
                )
                background = GradientDrawable().apply {
                    setColor(Color.rgb(36, 39, 46))
                    cornerRadius = 16 * density
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (8 * density).toInt() }
            }
            val image = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    (120 * density).toInt(),
                    (90 * density).toInt()
                )
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = GradientDrawable().apply {
                    setColor(Color.rgb(24, 26, 31))
                    cornerRadius = 12 * density
                }
                val thumbnail = thumbnailFile(slot)
                val decoded = if (thumbnail.exists()) {
                    BitmapFactory.decodeFile(thumbnail.absolutePath)
                } else {
                    null
                }
                val displayBitmap = decoded ?: currentThumbnail()
                if (displayBitmap != null) {
                    displayedBitmaps.add(displayBitmap)
                    setImageBitmap(displayBitmap)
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
                setPadding((16 * density).toInt(), 0, 0, 0)
            }
            texts.addView(
                TextView(this).apply {
                    text = text("Durum $slot", "Slot $slot")
                    setTextColor(Color.WHITE)
                    textSize = 18f
                }
            )
            texts.addView(
                TextView(this).apply {
                    text = if (file.exists()) {
                        SimpleDateFormat("dd MMM yyyy HH:mm:ss", Locale.getDefault())
                            .format(Date(file.lastModified()))
                    } else {
                        text("Boş", "Empty")
                    }
                    setTextColor(Color.LTGRAY)
                    textSize = 14f
                    setPadding(0, (4 * density).toInt(), 0, 0)
                }
            )
            displayedImages.add(image)
            row.addView(image)
            row.addView(texts)
            row.setOnClickListener {
                if (save) saveState(slot) else loadState(slot)
                dialog.dismiss()
            }
            makeRowFocusable(row, Color.rgb(36, 39, 46), 16f)
            rows.addView(row)
        }
        dialog.show()
        if (isTvDevice(this)) {
            rows.post { rows.getChildAt(0)?.requestFocus() }
        }
    }

    private fun thumbnailFile(slot: Int): File {
        val dir = File(getExternalFilesDir(null), "states").apply { mkdirs() }
        return File(dir, File(romPath).nameWithoutExtension + ".state$slot.jpg")
    }

    private fun currentThumbnail(): Bitmap? {
        val source = synchronized(bitmapLock) {
            bitmap?.let { Bitmap.createBitmap(it) }
        } ?: return null
        val density = resources.displayMetrics.density
        val width = (120 * density).toInt().coerceAtLeast(160)
        val height = (90 * density).toInt().coerceAtLeast(120)
        return try {
            Bitmap.createScaledBitmap(source, width, height, true).also { thumbnail ->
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
                val density = resources.displayMetrics.density
                val width = (120 * density).toInt().coerceAtLeast(160)
                val height = (90 * density).toInt().coerceAtLeast(120)
                val thumbnail = Bitmap.createScaledBitmap(source, width, height, true)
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
            toast(text("Durum kaydedilemedi", "Could not save state"))
            return
        }
        try {
            stateFile(slot).writeBytes(bytes)
            saveStateThumbnail(slot)
            toast(text("Durum $slot kaydedildi", "Slot $slot saved"))
        } catch (_: Exception) {
            toast(text("Durum kaydedilemedi", "Could not save state"))
        }
    }

    private fun loadState(slot: Int = 1) {
        val file = stateFile(slot)
        if (!file.exists()) {
            toast(text("Kaydedilmiş durum yok", "No saved state"))
            return
        }
        if (OnememuNative.nativeUnserializeState(file.readBytes())) {
            toast(text("Durum $slot yüklendi", "Slot $slot loaded"))
        } else {
            toast(text("Durum yüklenemedi", "Could not load state"))
        }
    }

    private fun showCheats() {
        val density = resources.displayMetrics.density
        val gameTitle = GameLibrary.load(this).firstOrNull { it.path == romPath }?.title
            ?: File(romPath).nameWithoutExtension
        val rowUpdaters = mutableMapOf<String, MutableList<() -> Unit>>()
        val manualCheatCodes = mutableListOf<String>()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                (24 * density).toInt(),
                (24 * density).toInt(),
                (24 * density).toInt(),
                (24 * density).toInt()
            )
            background = GradientDrawable().apply {
                setColor(Color.rgb(25, 27, 32))
                cornerRadius = 36 * density
            }
        }
        container.addView(
            TextView(this).apply {
                text = text("Hileler • $gameTitle", "Cheats • $gameTitle")
                setTextColor(Color.WHITE)
                textSize = 24f
            }
        )
        val status = TextView(this).apply {
            text = text("Hileler yükleniyor…", "Loading cheats…")
            setTextColor(Color.LTGRAY)
            textSize = 14f
            setPadding(0, (8 * density).toInt(), 0, (8 * density).toInt())
        }
        container.addView(status)
        container.addView(
            TextView(this).apply {
                text = text("Oyun kütüphanesini tara", "Scan game library")
                setTextColor(Color.rgb(191, 247, 54))
                textSize = 15f
                setPadding(0, (4 * density).toInt(), 0, (8 * density).toInt())
                setOnClickListener { scanAllGames(status) }
                makeTextFocusable(this)
            }
        )
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val cheatScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            visibility = View.GONE
            addView(list)
        }
        container.addView(cheatScroll)
        val input = EditText(this).apply {
            hint = text("Özel hile kodu", "Custom cheat code")
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT
            setTextColor(Color.WHITE)
            setHintTextColor(Color.LTGRAY)
            setTextSize(16f)
            setPadding(0, (12 * density).toInt(), 0, (12 * density).toInt())
        }
        container.addView(input)

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val reset = Button(this).apply {
            text = text("Sıfırla", "Reset")
            setTextColor(Color.WHITE)
            setTextSize(14f)
            background = roundedButtonBackground(Color.rgb(58, 63, 72), density)
            backgroundTintList = null
            setOnClickListener {
                if (OnememuNative.nativeCheatReset()) {
                    cheatCodes.clear()
                    cheatEnabled.clear()
                    manualCheatCodes.clear()
                    list.removeAllViews()
                    rowUpdaters.clear()
                    updateCheatScroll(cheatScroll, 0, density)
                    status.text = text("Hileler sıfırlandı. Hileler yükleniyor…", "Cheats reset. Loading cheats…")
                    loadReadyCheats(status, list, cheatScroll, density, rowUpdaters, manualCheatCodes)
                } else {
                    status.text = text("Bu çekirdek hile desteklemiyor", "This core does not support cheats")
                }
            }
        }
        val add = Button(this).apply {
            text = text("Ekle", "Add")
            background = roundedButtonBackground(Color.rgb(191, 247, 54), density)
            backgroundTintList = null
            setTextColor(Color.rgb(11, 11, 20))
            setTextSize(14f)
            setOnClickListener {
                val code = input.text.toString().trim()
                if (code.isEmpty()) {
                    status.text = text("Hile kodu gir", "Enter cheat code")
                } else if (setCheatEnabled(code, true, rowUpdaters)) {
                    if (code !in manualCheatCodes) manualCheatCodes.add(code)
                    if (rowUpdaters[code].isNullOrEmpty()) {
                        list.addView(
                            createCheatRow(
                                text("Özel hile ${manualCheatCodes.indexOf(code) + 1}", "Custom cheat ${manualCheatCodes.indexOf(code) + 1}"),
                                code,
                                true,
                                density,
                                rowUpdaters
                            ) { enabled ->
                                setCheatEnabled(code, enabled, rowUpdaters)
                            }
                        )
                    }
                    updateCheatScroll(cheatScroll, list.childCount, density)
                    input.text.clear()
                    status.text = text("Hile eklendi", "Cheat added")
                } else {
                    status.text = text("Hile eklenemedi; çekirdek desteklemiyor olabilir", "Could not add cheat; the core may not support it")
                }
            }
        }
        buttons.addView(reset)
        buttons.addView(add)
        container.addView(buttons)
        val dialog = AlertDialog.Builder(this)
            .setView(container)
            .setNegativeButton(text("Kapat", "Close"), null)
            .create()
        styleDialog(dialog, 36f)
        dialog.setOnDismissListener { rowUpdaters.clear() }
        dialog.show()
        loadReadyCheats(status, list, cheatScroll, density, rowUpdaters, manualCheatCodes)
    }

    private fun updateCheatScroll(scroll: ScrollView, rowCount: Int, density: Float) {
        if (rowCount == 0) {
            scroll.visibility = View.GONE
            return
        }
        val maxHeight = (resources.displayMetrics.heightPixels * 0.35f).toInt()
            .coerceAtLeast((120 * density).toInt())
        val desiredHeight = (rowCount * (88 * density).toInt()).coerceAtMost(maxHeight)
        scroll.layoutParams.height = desiredHeight
        scroll.visibility = View.VISIBLE
        scroll.requestLayout()
    }

    private fun loadReadyCheats(
        status: TextView,
        list: LinearLayout,
        scroll: ScrollView,
        density: Float,
        rowUpdaters: MutableMap<String, MutableList<() -> Unit>>,
        manualCheatCodes: List<String>
    ) {
        val platform = Platform.fromExtension(romPath.substringAfterLast('.', "").lowercase())
        if (platform == null) {
            updateCheatScroll(scroll, 0, density)
            status.text = text("Bu platform için hile veritabanı yok", "No cheat database for this platform")
            return
        }
        loadExecutor.execute {
            try {
                val cheats = CheatDatabase.findCheats(platform, File(romPath).nameWithoutExtension)
                    .distinctBy { it.code }
                mainHandler.post {
                    if (isFinishing || isDestroyed || !list.isAttachedToWindow) return@post
                    list.removeAllViews()
                    rowUpdaters.clear()
                    val readyCodes = cheats.map { it.code }.toSet()
                    val manualOnly = manualCheatCodes.filter { it !in readyCodes }
                    if (cheats.isEmpty() && manualOnly.isEmpty()) {
                        status.text = text("Bu oyun için hazır hile bulunamadı. Özel kod ekleyebilirsin.", "No ready-made cheats found for this game. You can add a custom code.")
                    } else {
                        val summary = mutableListOf<String>()
                        if (cheats.isNotEmpty()) summary += text("${cheats.size} hazır hile", "${cheats.size} ready-made cheats")
                        if (manualOnly.isNotEmpty()) summary += text("${manualOnly.size} özel hile", "${manualOnly.size} custom cheats")
                        status.text = text("${summary.joinToString(" • ")}. Anahtarı kaydırarak aç/kapa yapabilirsin.", "${summary.joinToString(" • ")}. Use the switch to turn cheats on/off.")
                        cheats.forEach { item ->
                            list.addView(
                                createCheatRow(
                                    item.description,
                                    item.code,
                                    cheatEnabled[item.code] ?: false,
                                    density,
                                    rowUpdaters
                                ) { enabled ->
                                    setCheatEnabled(item.code, enabled, rowUpdaters)
                                }
                            )
                        }
                        manualOnly.forEach { code ->
                            list.addView(
                                createCheatRow(
                                    text("Özel hile ${manualCheatCodes.indexOf(code) + 1}", "Custom cheat ${manualCheatCodes.indexOf(code) + 1}"),
                                    code,
                                    cheatEnabled[code] ?: false,
                                    density,
                                    rowUpdaters
                                ) { enabled ->
                                    setCheatEnabled(code, enabled, rowUpdaters)
                                }
                            )
                        }
                    }
                    updateCheatScroll(scroll, list.childCount, density)
                }
            } catch (error: Exception) {
                mainHandler.post {
                    updateCheatScroll(scroll, 0, density)
                    status.text = text("Hile veritabanına bağlanılamadı: ${error.message ?: "bilinmeyen hata"}", "Could not connect to cheat database: ${error.message ?: "unknown error"}")
                }
            }
        }
    }

    private fun scanAllGames(status: TextView) {
        loadExecutor.execute {
            val games = GameLibrary.load(this@EmulatorActivity)
            if (games.isEmpty()) {
                mainHandler.post { status.text = text("Kütüphane boş", "Library empty") }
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
                        status.text = text("Taranıyor: ${index + 1}/${games.size}", "Scanning: ${index + 1}/${games.size}")
                    }
                }
                mainHandler.post {
                    status.text = text("$matches/${games.size} oyunda hile bulundu", "Cheats found in $matches/${games.size} games")
                }
            }
        }
    }

    private fun setCheatEnabled(
        code: String,
        enabled: Boolean,
        rowUpdaters: MutableMap<String, MutableList<() -> Unit>>
    ): Boolean {
        val existing = cheatCodes.indexOf(code)
        val isNew = existing < 0
        val index = if (isNew) cheatCodes.size else existing
        if (!OnememuNative.nativeCheatSet(index, enabled, code)) return false
        if (isNew) cheatCodes.add(code)
        cheatEnabled[code] = enabled
        rowUpdaters[code]?.toList()?.forEach { it() }
        toast(if (enabled) text("Hile açıldı", "Cheat enabled") else text("Hile kapatıldı", "Cheat disabled"))
        return true
    }

    private fun createCheatRow(
        description: String,
        code: String,
        enabled: Boolean,
        density: Float,
        rowUpdaters: MutableMap<String, MutableList<() -> Unit>>,
        onToggle: (Boolean) -> Boolean
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                (14 * density).toInt(),
                (12 * density).toInt(),
                (14 * density).toInt(),
                (12 * density).toInt()
            )
            background = GradientDrawable().apply {
                setColor(Color.rgb(36, 39, 46))
                cornerRadius = 20 * density
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * density).toInt() }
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
                textSize = 18f
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
        )
        val stateText = TextView(this).apply {
            setPadding((8 * density).toInt(), 0, (8 * density).toInt(), 0)
            textSize = 14f
        }
        fun updateState() {
            stateText.text = if (currentEnabled) text("AÇIK", "ON") else text("KAPALI", "OFF")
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
        rowUpdaters.getOrPut(code) { mutableListOf() }.add {
            val newEnabled = cheatEnabled[code] ?: false
            if (currentEnabled != newEnabled) {
                currentEnabled = newEnabled
                toggle.setOnCheckedChangeListener(null)
                toggle.isChecked = newEnabled
                toggle.setOnCheckedChangeListener(listener)
                updateState()
            }
        }
        header.addView(stateText)
        header.addView(toggle)
        row.addView(header)
        row.setOnClickListener { toggle.isChecked = !toggle.isChecked }
        makeRowFocusable(row, Color.rgb(36, 39, 46), 20f)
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
            showErrorDialog(text("Hata", "Error"), message, code, true)
        }
    }

    private fun showErrorDialog(title: String, message: String, code: String, finishOnClose: Boolean) {
        val dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(text("$message\n\nHata kodu: $code", "$message\n\nError code: $code"))
            .setCancelable(false)
            .setPositiveButton(text("Kopyala", "Copy")) { _, _ ->
                val clipboard = getSystemService(ClipboardManager::class.java)
                clipboard?.setPrimaryClip(
                    ClipData.newPlainText(
                        text("OneMEmu hata raporu", "OneMEmu error report"),
                        text("Hata kodu: $code\n$message", "Error code: $code\n$message")
                    )
                )
                toast(text("Hata raporu kopyalandı", "Error report copied"))
            }
            .setNegativeButton(text("Kapat", "Close")) { _, _ ->
                if (finishOnClose) finish()
            }
            .create()
        styleDialog(dialog)
        dialog.show()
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
        val language = Settings.language(this)
        if (language != uiLanguage) {
            uiLanguage = language
            syncLanguage(this)
            recreate()
            return
        }
        if (::surfaceView.isInitialized) surfaceView.onResume()
        applySettings()
        synchronized(frameLock) {
            framesEnabled = surfaceReady && !destroyed
        }
        OnememuNative.nativeSetPaused(false)
        updateJoypad()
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

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::controller.isInitialized) {
            controller.tvMode = isTvDevice(this)
            if (::glRenderer.isInitialized) {
                glRenderer.screenRect = controller.currentScreenRect()
            }
        }
    }

    override fun onDestroy() {
        destroyed = true
        TvPairingManager.maskListener = null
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
