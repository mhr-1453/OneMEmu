package com.onememu.app.data

enum class GamepadSkin(val id: String, val label: String) {
    AUTO("auto", "Otomatik"),
    CLASSIC("classic", "Klasik"),
    NEON("neon", "Neon");

    companion object {
        fun fromId(id: String?): GamepadSkin =
            entries.firstOrNull { it.id == id } ?: AUTO
    }
}
