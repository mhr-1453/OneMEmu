package com.onememu.app.core

import java.nio.ByteBuffer

/**
 * JNI bridge to the native libretro frontend (libonememu.so).
 *
 * The C++ side resolves the [Callbacks] methods by name, so their
 * signatures must stay in sync with onememu_native.cpp:
 *   onVideoFrame(ByteBuffer, int, int, long) -> (Ljava/nio/ByteBuffer;IIJ)V
 *   onAudio(ByteBuffer, int)            -> (Ljava/nio/ByteBuffer;I)V
 *   onAvInfo(double, double, double, int, int) -> (DDII)V
 *   onCoreError(String)                 -> (Ljava/lang/String;)V
 */
object OnememuNative {

    interface Callbacks {
        /** RGBA8888 frame produced by the core, called from the emulation thread. */
        fun onVideoFrame(frame: ByteBuffer, width: Int, height: Int, frameId: Long)

        /** PCM16 interleaved stereo audio chunk, called from the emulation thread. */
        fun onAudio(samples: ByteBuffer, frames: Int)

        /** Timing/geometry negotiated with the core. */
        fun onAvInfo(fps: Double, sampleRate: Double, aspect: Double, maxWidth: Int, maxHeight: Int)

        /** Fatal core error. */
        fun onCoreError(message: String)
    }

    init {
        System.loadLibrary("onememu")
    }

    /** Loads the core (dlopen) and the ROM. Call once before [nativeStartGame]. */
    external fun nativeLoadGame(
        corePath: String,
        romPath: String,
        romData: ByteArray,
        systemDir: String,
        saveDir: String
    ): Boolean

    /** Spawns the emulation thread. */
    external fun nativeStartGame(callbacks: Callbacks): Boolean

    external fun nativeStopGame()
    external fun nativeFrameReleased(frameId: Long)
    external fun nativeReset()
    external fun nativeCheatReset(): Boolean
    external fun nativeCheatSet(index: Int, enabled: Boolean, code: String): Boolean
    external fun nativeSetPaused(paused: Boolean)

    /** Joypad state as a bitmask of RETRO_DEVICE_ID_JOYPAD_* bits. */
    external fun nativeSetJoypad(port: Int, mask: Int)

    /** Runs the emulation loop without frame pacing (turbo mode). */
    external fun nativeSetFastForward(enabled: Boolean)

    /** Presents only every (skip + 1)th frame. 0 disables frame skipping. */
    external fun nativeSetFrameSkip(skip: Int)

    /** Human readable reason of the last failed load, or null. */
    external fun nativeLastError(): String?

    external fun nativeSetCrashReportPath(path: String)

    external fun nativeSerializeState(): ByteArray?
    external fun nativeUnserializeState(data: ByteArray): Boolean
    external fun nativeSaveSram(): ByteArray?
    external fun nativeLoadSram(data: ByteArray): Boolean
}
