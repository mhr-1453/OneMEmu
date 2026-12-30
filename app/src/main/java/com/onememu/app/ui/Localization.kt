package com.onememu.app.ui

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import com.onememu.app.data.AppLanguage
import com.onememu.app.data.Settings

private val languageState = mutableStateOf(AppLanguage.EN)

fun syncLanguage(context: Context) {
    languageState.value = Settings.language(context)
}

fun setLanguage(context: Context, language: AppLanguage) {
    Settings.setLanguage(context, language)
    languageState.value = language
}

fun text(tr: String, en: String): String =
    if (languageState.value == AppLanguage.TR) tr else en
