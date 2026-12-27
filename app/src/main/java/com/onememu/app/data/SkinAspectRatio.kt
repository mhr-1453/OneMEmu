package com.onememu.app.data

enum class SkinAspectRatio(val label: String, val width: Float, val height: Float) {
    PORTRAIT_9_16("9:16 dikey", 9f, 16f),
    PORTRAIT_9_19_5("9:19,5 dikey", 9f, 19.5f),
    PORTRAIT_3_4("3:4 dikey", 3f, 4f),
    LANDSCAPE_16_9("16:9 yatay", 16f, 9f),
    LANDSCAPE_19_5_9("19,5:9 yatay", 19.5f, 9f),
    LANDSCAPE_4_3("4:3 yatay", 4f, 3f)
}
