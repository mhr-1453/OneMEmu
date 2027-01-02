package com.onememu.app.data

enum class AppTheme(val id: String, val label: String) {
    ONEMEMU("onememu", "OneMEmu"),
    SWITCH("switch", "OneMEmu Switch");

    companion object {
        fun fromId(id: String?): AppTheme =
            entries.firstOrNull { it.id == id && it != SWITCH } ?: ONEMEMU
    }
}
