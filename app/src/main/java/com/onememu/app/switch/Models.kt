package com.onememu.app.switch

import android.content.Intent
import android.graphics.Bitmap
import com.onememu.app.data.GameEntry

sealed interface Launch {
    data class Game(val game: GameEntry) : Launch
    data class Action(val intent: Intent) : Launch
    data object AllSoftware : Launch
    data object Notifications : Launch
    data object Power : Launch
}

class Tile(
    val id: String,
    val title: String,
    val launch: Launch,
    var art: Bitmap? = null,
    val game: GameEntry? = null,
)

class RoundButton(
    val label: String,
    val glyph: Glyph,
    val launch: Launch,
    val solid: Boolean = false,
)
