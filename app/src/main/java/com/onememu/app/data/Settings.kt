package com.onememu.app.data

import android.content.Context
import com.onememu.app.BuildConfig

/**
 * User settings persisted in SharedPreferences and read by the emulator
 * every time a game starts (and re-read when the app resumes).
 */
object Settings {

    private const val PREFS = "onememu_settings"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Game audio on/off. */
    fun audioEnabled(context: Context) = prefs(context).getBoolean("audio_enabled", true)
    fun setAudioEnabled(context: Context, value: Boolean) =
        prefs(context).edit().putBoolean("audio_enabled", value).apply()

    /** Bilinear filtering (smooth) versus nearest-neighbour (sharp pixels). */
    fun bilinear(context: Context) = prefs(context).getBoolean("bilinear", false)
    fun setBilinear(context: Context, value: Boolean) =
        prefs(context).edit().putBoolean("bilinear", value).apply()

    /** Touch button haptic feedback. */
    fun haptics(context: Context) =
        BuildConfig.FLAVOR != "tv" && prefs(context).getBoolean("haptics", true)
    fun setHaptics(context: Context, value: Boolean) =
        prefs(context).edit().putBoolean("haptics", value).apply()

    /** Presentation frame skip: shows 1 of every (skip + 1) frames. 0 = off. */
    fun frameSkip(context: Context) = prefs(context).getInt("frame_skip", 0)
    fun setFrameSkip(context: Context, value: Int) =
        prefs(context).edit().putInt("frame_skip", value).apply()

    fun gamepadSkinId(context: Context): String =
        if (BuildConfig.FLAVOR == "tv") {
            GamepadSkin.NONE.id
        } else {
            GamepadSkin.fromId(prefs(context).getString("gamepad_skin", GamepadSkin.CLASSIC.id)).id
        }

    fun setGamepadSkinId(context: Context, value: String) =
        prefs(context).edit().putString("gamepad_skin", value).apply()

    fun gamepadSkin(context: Context): GamepadSkin = GamepadSkin.fromId(gamepadSkinId(context))

    fun setGamepadSkin(context: Context, value: GamepadSkin) = setGamepadSkinId(context, value.id)

    fun appTheme(context: Context): AppTheme =
        AppTheme.fromId(prefs(context).getString("app_theme", AppTheme.ONEMEMU.id))

    fun setAppTheme(context: Context, value: AppTheme) =
        prefs(context).edit().putString("app_theme", value.id).apply()

    fun language(context: Context): AppLanguage =
        AppLanguage.fromId(prefs(context).getString("app_language", AppLanguage.EN.id))

    fun setLanguage(context: Context, value: AppLanguage) =
        prefs(context).edit().putString("app_language", value.id).apply()

    fun retroShader(context: Context): RetroArchShader =
        RetroArchShader.fromId(prefs(context).getString("retro_shader", RetroArchShader.NONE.id))

    fun setRetroShader(context: Context, value: RetroArchShader) =
        prefs(context).edit().putString("retro_shader", value.id).apply()
}
