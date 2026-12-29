package com.onememu.app.data

enum class GamepadSkin(val id: String, val label: String) {
    ONEMEMU("onememu", "OneMEmu"),
    CLASSIC("classic", "Klasik"),
    NONE("none", "Skin olmasın"),
    NEON("neon", "Neon");

    companion object {
        fun fromId(id: String?): GamepadSkin =
            entries.firstOrNull { it.id == id && it != NEON } ?: ONEMEMU
    }
}
