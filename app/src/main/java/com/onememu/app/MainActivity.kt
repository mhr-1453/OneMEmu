package com.onememu.app

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onememu.app.R
import com.onememu.app.data.AppTheme
import com.onememu.app.data.GameEntry
import com.onememu.app.data.GameLibrary
import com.onememu.app.data.Platform
import com.onememu.app.data.Settings
import com.onememu.app.data.ThumbnailStore
import com.onememu.app.ui.OneMEmuTheme
import com.onememu.app.ui.SettingsActivity
import com.onememu.app.ui.syncLanguage
import com.onememu.app.ui.text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private var appTheme = AppTheme.ONEMEMU
    private var openingSwitch = false
    private var currentTab by mutableStateOf(Tab.Home)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        syncLanguage(this)
        appTheme = Settings.appTheme(this)
        if (appTheme == AppTheme.SWITCH) {
            openSwitchHome()
            return
        }
        setContent {
            OneMEmuTheme(appTheme) {
                MainTabsScreen(
                    switchMode = appTheme == AppTheme.SWITCH,
                    tab = currentTab,
                    onTabChange = { currentTab = it }
                )
            }
        }
        CrashReportDialog.showStored(this)
    }

    override fun onResume() {
        super.onResume()
        syncLanguage(this)
        val newTheme = Settings.appTheme(this)
        if (newTheme == AppTheme.SWITCH) {
            openSwitchHome()
            return
        }
        if (newTheme != appTheme) {
            appTheme = newTheme
            setContent {
                OneMEmuTheme(appTheme) {
                    MainTabsScreen(
                        switchMode = appTheme == AppTheme.SWITCH,
                        tab = currentTab,
                        onTabChange = { currentTab = it }
                    )
                }
            }
        }
    }

    private fun openSwitchHome() {
        if (openingSwitch) return
        openingSwitch = true
        startActivity(Intent(this, SwitchHomeActivity::class.java))
        finish()
    }

}

internal fun pinGame(context: Context, game: GameEntry) {
    val manager = context.getSystemService(ShortcutManager::class.java)
    if (manager == null) {
        Toast.makeText(context, text("Kısayol oluşturulamadı", "Could not create shortcut"), Toast.LENGTH_SHORT).show()
        return
    }
    val intent = Intent(context, EmulatorActivity::class.java)
        .setAction(Intent.ACTION_VIEW)
        .putExtra(EmulatorActivity.EXTRA_ROM_PATH, game.path)
    val shortcut = ShortcutInfo.Builder(
        context,
        "game_${Integer.toHexString(game.path.hashCode())}"
    )
        .setShortLabel(game.title.take(20))
        .setLongLabel(game.title)
        .setIcon(android.graphics.drawable.Icon.createWithResource(context, R.mipmap.ic_launcher))
        .setIntent(intent)
        .build()
    val pinned = try {
        manager.requestPinShortcut(shortcut, null)
    } catch (_: Exception) {
        false
    }
    Toast.makeText(
        context,
        if (pinned) text("Ana ekrana eklendi", "Added to home screen") else text("Kısayol oluşturulamadı", "Could not create shortcut"),
        Toast.LENGTH_SHORT
    ).show()
}

/** Bottom navigation destinations: Ana Sayfa / Arama / Favoriler / Sistemler. */
internal enum class Tab(val trLabel: String, val enLabel: String, val icon: ImageVector) {
    Home("Ana Sayfa", "Home", Icons.Filled.Home),
    Recents("Son Oynananlar", "Recently Played", Icons.Filled.PlayArrow),
    Search("Arama", "Search", Icons.Filled.Search),
    Favorites("Favoriler", "Favorites", Icons.Filled.Favorite),
    Systems("Sistemler", "Systems", Icons.Filled.Gamepad)
}

@Composable
private fun MainTabsScreen(
    switchMode: Boolean = false,
    tab: Tab = Tab.Home,
    onTabChange: (Tab) -> Unit = {}
) {
    val context = LocalContext.current
    var games by remember { mutableStateOf<List<GameEntry>>(emptyList()) }
    var libraryLoaded by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var selectedSystem by remember { mutableStateOf<Platform?>(null) }
    var pendingRemove by remember { mutableStateOf<GameEntry?>(null) }
    var actionGame by remember { mutableStateOf<GameEntry?>(null) }
    var showScanDialog by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val reloadGames: suspend () -> Unit = {
        val loaded = withContext(Dispatchers.IO) { GameLibrary.load(context) }
        games = loaded
        libraryLoaded = true
    }
    LaunchedEffect(Unit) { reloadGames() }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            scanning = true
            scope.launch {
                try {
                    val added = withContext(Dispatchers.IO) { GameLibrary.importFrom(context, uri) }
                    reloadGames()
                    Toast.makeText(context, text("Tarama tamamlandı: $added yeni oyun eklendi", "Scan complete: $added new games added"), Toast.LENGTH_SHORT).show()
                } catch (error: Exception) {
                    Toast.makeText(context, text("Tarama başarısız: ${error.message ?: "Bilinmeyen hata"}", "Scan failed: ${error.message ?: "Unknown error"}"), Toast.LENGTH_LONG).show()
                } finally {
                    scanning = false
                }
            }
        }
    }
    val requestAddGame: () -> Unit = {
        showScanDialog = true
    }

    val openGame: (GameEntry, Boolean) -> Unit = { game, restart ->
        scope.launch {
            withContext(Dispatchers.IO) { GameLibrary.markPlayed(context, game.path) }
            reloadGames()
        }
        context.startActivity(
            Intent(context, EmulatorActivity::class.java)
                .putExtra(EmulatorActivity.EXTRA_ROM_PATH, game.path)
                .putExtra(EmulatorActivity.EXTRA_RESTART, restart)
        )
    }
    val playGame: (GameEntry) -> Unit = { openGame(it, false) }
    val restartGame: (GameEntry) -> Unit = { openGame(it, true) }

    val toggleFavorite: (GameEntry) -> Unit = { game ->
        scope.launch {
            withContext(Dispatchers.IO) {
                GameLibrary.setFavorite(context, game.path, !game.favorite)
            }
            reloadGames()
        }
    }

    val selectTab: (Tab) -> Unit = { entry ->
        onTabChange(entry)
        if (entry != Tab.Systems) selectedSystem = null
    }

    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val headerTitle = when (tab) {
        Tab.Favorites, Tab.Systems -> text(tab.trLabel, tab.enLabel)
        else -> null
    }
    val openSettings = {
        context.startActivity(Intent(context, SettingsActivity::class.java))
    }
    val tabContent: @Composable () -> Unit = {
        if (!libraryLoaded) {
            EmptyState(
                title = text("Kütüphane yükleniyor", "Library loading"),
                message = text("Oyunlar hazırlanıyor…", "Games are being prepared…")
            )
        } else {
            when (tab) {
                Tab.Home -> {
                    if (switchMode) {
                        SwitchHomeTab(
                            games = games,
                            onPlay = playGame,
                            onLongPress = { actionGame = it },
                            onAdd = requestAddGame
                        )
                    } else {
                        RetroHomeTab(
                            games = games,
                            onPlay = playGame,
                            onLongPress = { actionGame = it },
                            onShowAll = { platform ->
                                selectedSystem = platform
                                if (platform == null) {
                                    query = ""
                                    onTabChange(Tab.Recents)
                                } else {
                                    onTabChange(Tab.Systems)
                                }
                            },
                            showSearch = true,
                            rowLimit = if (landscape) 5 else 8
                        )
                    }
                }
                Tab.Recents -> RecentsTab(
                    games = games,
                    onPlay = playGame,
                    onLongPress = { actionGame = it }
                )
                Tab.Search -> {
                    if (switchMode) {
                        SwitchSearchTab(
                            games = games,
                            query = query,
                            onQueryChange = { query = it },
                            onPlay = playGame,
                            onLongPress = { actionGame = it }
                        )
                    } else {
                        SearchTab(
                            games, query,
                            onQueryChange = { query = it },
                            onPlay = playGame,
                        ) { actionGame = it }
                    }
                }
                Tab.Favorites -> {
                    if (switchMode) {
                        SwitchFavoritesTab(
                            games = games,
                            onPlay = playGame,
                            onLongPress = { actionGame = it }
                        )
                    } else {
                        FavoritesTab(games, playGame) { actionGame = it }
                    }
                }
                Tab.Systems -> {
                    if (switchMode) {
                        SwitchSystemsTab(
                            games = games,
                            selected = selectedSystem,
                            onSelect = { selectedSystem = it },
                            onPlay = playGame,
                            onLongPress = { actionGame = it }
                        )
                    } else {
                        SystemsTab(
                            games, selectedSystem,
                            onSelect = { selectedSystem = it },
                            onPlay = playGame,
                        ) { actionGame = it }
                    }
                }
            }
        }
    }

    var addFocused by remember { mutableStateOf(false) }
    val addFocusModifier = Modifier
        .onFocusChanged { addFocused = it.isFocused }
        .then(
            if (addFocused) Modifier.border(
                BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                RoundedCornerShape(24.dp)
            ) else Modifier
        )

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (switchMode) {
                SwitchBottomBar(
                    tab = tab,
                    onSelect = selectTab,
                    onSettings = openSettings
                )
            }
        },
        floatingActionButton = {
            if (!switchMode && landscape) {
                ExtendedFloatingActionButton(
                    onClick = requestAddGame,
                    modifier = addFocusModifier,
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text(text("Oyun ekle", "Add game")) },
                    shape = RoundedCornerShape(24.dp),
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            }
        }
    ) { padding ->
        if (!switchMode && landscape) {
            Row(
                modifier = Modifier.fillMaxSize().padding(padding),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RetroNavigationRail(
                    tab = tab,
                    onSelect = selectTab,
                    onSettings = openSettings
                )
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    Column(Modifier.fillMaxSize()) {
                        if (!switchMode && headerTitle != null) {
                            RetroHeader(headerTitle)
                        }
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            tabContent()
                        }
                    }
                }
            }
        } else {
            Box(Modifier.fillMaxSize().padding(padding)) {
                Column(Modifier.fillMaxSize()) {
                    if (switchMode) {
                        SwitchHeader()
                    } else {
                        if (headerTitle != null) RetroHeader(headerTitle)
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        tabContent()
                    }
                }
                if (!switchMode) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.End
                        ) {
                            ExtendedFloatingActionButton(
                                onClick = requestAddGame,
                                modifier = addFocusModifier,
                                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                                text = { Text(text("Oyun ekle", "Add game")) },
                                shape = RoundedCornerShape(24.dp),
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                        RetroBottomBar(
                            tab = tab,
                            onSelect = selectTab,
                            onSettings = openSettings
                        )
                    }
                }
            }
        }
    }

    if (showScanDialog || scanning) {
        RomScanOverlay(
            scanning = scanning,
            onDismiss = { showScanDialog = false },
            onSelectFolder = {
                showScanDialog = false
                picker.launch(null)
            }
        )
    }

    actionGame?.let { game ->
        GameActionsSheet(
            game = game,
            onDismiss = { actionGame = null },
            onPlay = {
                actionGame = null
                playGame(game)
            },
            onRestart = {
                actionGame = null
                restartGame(game)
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
            text = { Text(text("${game.title} kütüphaneden kaldırılsın mı? Kopyalanan ROM dosyası da silinir.", "${game.title} will be removed from the library? The copied ROM file will also be deleted.")) },
            confirmButton = {
                TextButton(onClick = {
                    val removed = game
                    pendingRemove = null
                    scope.launch {
                        withContext(Dispatchers.IO) { GameLibrary.remove(context, removed) }
                        reloadGames()
                    }
                }) { Text(text("Kaldır", "Remove")) }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemove = null }) { Text(text("İptal", "Cancel")) }
            }
        )
    }
}
