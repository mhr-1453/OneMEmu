package com.onememu.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.onememu.app.data.AppTheme
import com.onememu.app.data.GameEntry
import com.onememu.app.data.GameLibrary
import com.onememu.app.data.Platform
import com.onememu.app.ui.OneMEmuTheme
import com.onememu.app.ui.SettingsActivity
import com.onememu.app.ui.syncLanguage
import com.onememu.app.ui.text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class TvHomeActivity : ComponentActivity() {

    private var games by mutableStateOf<List<GameEntry>>(emptyList())
    private var libraryLoaded by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        syncLanguage(this)
        setContent {
            OneMEmuTheme(AppTheme.ONEMEMU) {
                TvHomeScreen(
                    games = games,
                    libraryLoaded = libraryLoaded,
                    onPlay = { game ->
                        GameLibrary.markPlayed(this, game.path)
                        startActivity(
                            Intent(this, EmulatorActivity::class.java)
                                .putExtra(EmulatorActivity.EXTRA_ROM_PATH, game.path)
                        )
                    },
                    onRestart = { game ->
                        startActivity(
                            Intent(this, EmulatorActivity::class.java)
                                .putExtra(EmulatorActivity.EXTRA_ROM_PATH, game.path)
                                .putExtra(EmulatorActivity.EXTRA_RESTART, true)
                        )
                    },
                    onAddRom = {
                        startActivity(Intent(this, TvFileBrowserActivity::class.java))
                    },
                    onSettings = {
                        startActivity(Intent(this, SettingsActivity::class.java))
                    },
                    onLibraryChanged = { reloadGames() }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        syncLanguage(this)
        reloadGames()
    }

    private fun reloadGames() {
        games = GameLibrary.load(this).sortedBy { it.title.lowercase() }
        libraryLoaded = true
    }
}

@Composable
private fun TvHomeScreen(
    games: List<GameEntry>,
    libraryLoaded: Boolean,
    onPlay: (GameEntry) -> Unit,
    onRestart: (GameEntry) -> Unit,
    onAddRom: () -> Unit,
    onSettings: () -> Unit,
    onLibraryChanged: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(Tab.Home) }
    var query by remember { mutableStateOf("") }
    var selectedSystem by remember { mutableStateOf<Platform?>(null) }
    var actionGame by remember { mutableStateOf<GameEntry?>(null) }
    var pendingRemove by remember { mutableStateOf<GameEntry?>(null) }
    val firstCardFocus = remember { FocusRequester() }
    val addGameFocus = remember { FocusRequester() }

    LaunchedEffect(tab, libraryLoaded, games, actionGame) {
        if (actionGame == null && tab == Tab.Home && libraryLoaded) {
            if (games.isEmpty()) {
                runCatching { addGameFocus.requestFocus() }
            } else {
                runCatching { firstCardFocus.requestFocus() }
            }
        }
    }

    val selectTab: (Tab) -> Unit = { entry ->
        tab = entry
        if (entry != Tab.Systems) selectedSystem = null
    }
    val playGame: (GameEntry) -> Unit = { game ->
        actionGame = null
        onPlay(game)
    }
    val toggleFavorite: (GameEntry) -> Unit = { game ->
        scope.launch {
            withContext(Dispatchers.IO) {
                GameLibrary.setFavorite(context, game.path, !game.favorite)
            }
            onLibraryChanged()
        }
    }
    Row(modifier = Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        RetroNavigationRail(
            tab = tab,
            onSelect = selectTab,
            onSettings = onSettings,
            requestInitialFocus = !libraryLoaded || tab != Tab.Home
        )
        Box(Modifier.weight(1f).fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                if (tab == Tab.Favorites || tab == Tab.Systems) {
                    RetroHeader(text(tab.trLabel, tab.enLabel))
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (!libraryLoaded) {
                        EmptyState(
                            title = text("Kütüphane yükleniyor", "Library loading"),
                            message = text("Oyunlar hazırlanıyor…", "Games are being prepared…")
                        )
                    } else {
                        when (tab) {
                            Tab.Home -> RetroHomeTab(
                                games = games,
                                onPlay = playGame,
                                onLongPress = { actionGame = it },
                                onShowAll = { platform ->
                                    if (platform == null) {
                                        query = ""
                                        tab = Tab.Recents
                                    } else {
                                        selectedSystem = platform
                                        tab = Tab.Systems
                                    }
                                },
                                showSearch = true,
                                rowLimit = 5,
                                firstCardFocusRequester = firstCardFocus
                            )
                            Tab.Recents -> RecentsTab(
                                games = games,
                                onPlay = playGame,
                                onLongPress = { actionGame = it }
                            )
                            Tab.Search -> SearchTab(
                                games = games,
                                query = query,
                                onQueryChange = { query = it },
                                onPlay = playGame,
                                onLongPress = { actionGame = it }
                            )
                            Tab.Favorites -> FavoritesTab(
                                games = games,
                                onPlay = playGame,
                                onLongPress = { actionGame = it }
                            )
                            Tab.Systems -> SystemsTab(
                                games = games,
                                selected = selectedSystem,
                                onSelect = { selectedSystem = it },
                                onPlay = playGame,
                                onLongPress = { actionGame = it }
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    TvAddGameButton(
                        onClick = onAddRom,
                        focusRequester = addGameFocus
                    )
                }
            }
        }
    }

    actionGame?.let { game ->
        GameActionsSheet(
            game = game,
            onDismiss = { actionGame = null },
            onPlay = { playGame(game) },
            onRestart = {
                actionGame = null
                onRestart(game)
            },
            onToggleFavorite = {
                actionGame = null
                toggleFavorite(game)
            },
            onPin = {
                actionGame = null
                pinGame(context, game)
            },
            onRemove = {
                actionGame = null
                pendingRemove = game
            }
        )
    }

    pendingRemove?.let { game ->
        AlertDialog(
            onDismissRequest = { pendingRemove = null },
            title = { Text(text("Oyun kaldırılsın mı?", "Remove game?")) },
            text = {
                Text(
                    text(
                        "${game.title} kütüphaneden kaldırılsın mı? Kopyalanan ROM dosyası da silinir.",
                        "${game.title} will be removed from the library? The copied ROM file will also be deleted."
                    )
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val removed = game
                        pendingRemove = null
                        scope.launch {
                            withContext(Dispatchers.IO) { GameLibrary.remove(context, removed) }
                            onLibraryChanged()
                        }
                    }
                ) {
                    Text(text("Kaldır", "Remove"))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemove = null }) {
                    Text(text("İptal", "Cancel"))
                }
            }
        )
    }
}

@Composable
private fun TvAddGameButton(
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(24.dp)
    Row(
        modifier = Modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .clip(shape)
            .background(
                if (focused) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.primary
            )
            .border(
                BorderStroke(
                    if (focused) 3.dp else 1.dp,
                    if (focused) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.primary
                ),
                shape
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Filled.Add,
            contentDescription = null,
            tint = if (focused) MaterialTheme.colorScheme.onPrimaryContainer
            else MaterialTheme.colorScheme.onPrimary
        )
        Text(
            text("Oyun ekle", "Add game"),
            color = if (focused) MaterialTheme.colorScheme.onPrimaryContainer
            else MaterialTheme.colorScheme.onPrimary,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
        )
    }
}
