package com.onememu.app.data

enum class RetroArchShader(val id: String, val label: String) {
    NONE("none", "Kapalı"),
    CRT("crt", "CRT"),
    SCANLINES("scanlines", "Tarama"),
    PIXELATE("pixelate", "Piksel");

    companion object {
        fun fromId(id: String?): RetroArchShader =
            entries.firstOrNull { it.id == id } ?: NONE
    }
}
