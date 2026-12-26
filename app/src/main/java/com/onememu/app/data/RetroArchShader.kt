package com.onememu.app.data

enum class RetroArchShader(val id: String, val label: String, val assetPath: String?) {
    NONE("none", "Kapalı", null),
    CRT_LOTTES("crt", "Lottes", "crt/crt-lottes-fast.glslp"),
    CRT_GEOM("crt_geom", "Geom", "crt/crt-geom.glslp"),
    SCANLINE("scanlines", "Scanline", "scanlines/scanline.glslp"),
    PIXELLATE("pixelate", "Pixellate", "interpolation/pixellate.glslp");

    companion object {
        fun fromId(id: String?): RetroArchShader =
            entries.firstOrNull { it.id == id } ?: NONE
    }
}
