package com.onememu.app.data

enum class RetroArchShader(val id: String, val label: String, val effectId: Int) {
    NONE("none", "Kapalı", -1),
    CRT_LOTTES("crt", "OneMEmu CRT", 0),
    CRT_GEOM("crt_geom", "OneMEmu Geom", 3),
    SCANLINE("scanlines", "OneMEmu Scan", 1),
    PIXELLATE("pixelate", "OneMEmu Pixel", 2);

    companion object {
        fun fromId(id: String?): RetroArchShader =
            entries.firstOrNull { it.id == id } ?: NONE
    }
}
