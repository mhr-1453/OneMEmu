package com.onememu.app.data

enum class RetroArchShader(val id: String, val trLabel: String, val enLabel: String, val effectId: Int) {
    NONE("none", "Kapalı", "Off", -1),
    CRT_LOTTES("crt", "OneMEmu CRT", "OneMEmu CRT", 0),
    CRT_GEOM("crt_geom", "OneMEmu Geom", "OneMEmu Geom", 3),
    SCANLINE("scanlines", "OneMEmu Scan", "OneMEmu Scan", 1),
    PIXELLATE("pixelate", "OneMEmu Pixel", "OneMEmu Pixel", 2);

    companion object {
        fun fromId(id: String?): RetroArchShader =
            entries.firstOrNull { it.id == id } ?: NONE
    }
}
