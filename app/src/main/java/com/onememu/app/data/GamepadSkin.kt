package com.onememu.app.data

enum class GamepadSkin(val id: String, val label: String) {
    AUTO("auto", "Delta"),
    CLASSIC("classic", "Klasik"),
    NEON("neon", "Neon"),
    ONEMEMU("onememu", "OneMEmu");

    companion object {
        fun fromId(id: String?): GamepadSkin =
            entries.firstOrNull { it.id == id } ?: AUTO
    }
}
