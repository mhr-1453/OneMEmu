package com.onememu.app.data

enum class GamepadSkin(val id: String, val trLabel: String, val enLabel: String) {
    ONEMEMU("onememu", "OneMEmu", "OneMEmu"),
    CLASSIC("classic", "Klasik", "Classic"),
    NONE("none", "Skin olmasın", "No skin"),
    NEON("neon", "Neon", "Neon");

    companion object {
        fun fromId(id: String?): GamepadSkin =
            entries.firstOrNull { it.id == id && it != NEON } ?: ONEMEMU
    }
}
