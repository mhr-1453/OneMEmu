package com.onememu.app

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.os.Bundle
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private var appTheme = AppTheme.ONEMEMU
    private var openingSwitch = false
    private var currentTab by mutableStateOf(Tab.Home)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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

    private fun moveTab(direction: Int) {
        val tabs = listOf(Tab.Home, Tab.Favorites, Tab.Systems)
        val index = tabs.indexOf(currentTab)
        currentTab = if (index < 0) {
            tabs[0]
        } else {
            tabs[(index + direction + tabs.size) % tabs.size]
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            val direction = when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP -> -1
                KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN -> 1
                else -> 0
            }
            if (direction != 0) {
                if (event.repeatCount == 0) moveTab(direction)
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }
}

internal fun pinGame(context: Context, game: GameEntry) {
    val manager = context.getSystemService(ShortcutManager::class.java)
    if (manager == null) {
        Toast.makeText(context, "Kısayol oluşturulamadı", Toast.LENGTH_SHORT).show()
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
        if (pinned) "Ana ekrana eklendi" else "Kısayol oluşturulamadı",
        Toast.LENGTH_SHORT
    ).show()
}

/** Bottom navigation destinations: Ana Sayfa / Arama / Favoriler / Sistemler. */
internal enum class Tab(val label: String, val icon: ImageVector) {
    Home("Ana Sayfa", Icons.Filled.Home),
    Recents("Son Oynananlar", Icons.Filled.PlayArrow),
    Search("Arama", Icons.Filled.Search),
    Favorites("Favoriler", Icons.Filled.Favorite),
    Systems("Sistemler", Icons.Filled.Gamepad)
}

private const val GAME_PAGE_SIZE = 20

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
                    Toast.makeText(context, "Tarama tamamlandı: $added yeni oyun eklendi", Toast.LENGTH_SHORT).show()
                } catch (error: Exception) {
                    Toast.makeText(context, "Tarama başarısız: ${error.message ?: "Bilinmeyen hata"}", Toast.LENGTH_LONG).show()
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
    val openSettings = {
        context.startActivity(Intent(context, SettingsActivity::class.java))
    }
    val tabContent: @Composable () -> Unit = {
        if (!libraryLoaded) {
            EmptyState(
                title = "Kütüphane yükleniyor",
                message = "Oyunlar hazırlanıyor…"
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

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (switchMode) {
                SwitchBottomBar(
                    tab = tab,
                    onSelect = selectTab,
                    onSettings = openSettings
                )
            } else if (!landscape) {
                RetroBottomBar(
                    tab = tab,
                    onSelect = selectTab,
                    onSettings = openSettings
                )
            }
        },
        floatingActionButton = {
            if (!switchMode) {
                ExtendedFloatingActionButton(
                    onClick = requestAddGame,
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text("Oyun ekle") },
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
                    if (tab == Tab.Home) {
                        Column(Modifier.fillMaxSize()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                TextButton(onClick = { selectTab(Tab.Favorites) }) {
                                    Text("Favoriler")
                                }
                                TextButton(onClick = { selectTab(Tab.Systems) }) {
                                    Text("Sistemler")
                                }
                            }
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                tabContent()
                            }
                        }
                    } else {
                        tabContent()
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxSize().padding(padding)) {
                if (switchMode) {
                    SwitchHeader()
                } else {
                    val headerTitle = when (tab) {
                        Tab.Favorites, Tab.Systems -> tab.label
                        else -> null
                    }
                    if (headerTitle != null) RetroHeader(headerTitle)
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    tabContent()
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
            title = { Text("Oyun kaldırılsın mı?") },
            text = { Text("${game.title} kütüphaneden kaldırılsın mı? Kopyalanan ROM dosyası da silinir.") },
            confirmButton = {
                TextButton(onClick = {
                    val removed = game
                    pendingRemove = null
                    scope.launch {
                        withContext(Dispatchers.IO) { GameLibrary.remove(context, removed) }
                        reloadGames()
                    }
                }) { Text("Kaldır") }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemove = null }) { Text("İptal") }
            }
        )
    }
}

@Composable
private fun HomeTab(
    games: List<GameEntry>,
    onPlay: (GameEntry) -> Unit,
    onLongPress: (GameEntry) -> Unit
) {
    if (games.isEmpty()) {
        EmptyState(
            title = "Oyun kütüphanen boş",
            message = "\"Oyun ekle\"ye bas ve ROM dosyalarının bulunduğu klasörü seç " +
                "(.nes, .sfc, .smc, .gb, .gbc, .gba veya .zip). " +
                "Dosyalar uygulamaya kopyalanır, depolama izni gerekmez."
        )
        return
    }
    val recents = remember(games) {
        games.filter { it.lastPlayed > 0 }
            .sortedByDescending { it.lastPlayed }
            .take(6)
    }
    var visibleCount by remember(games) { mutableStateOf(GAME_PAGE_SIZE) }
    val visibleGames = games.take(visibleCount)
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 144.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (recents.isNotEmpty()) {
            item(key = "recents-header", span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    Text("Son Oynananlar", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        recents.forEach { game ->
                            RecentCard(
                                game = game,
                                onClick = { onPlay(game) },
                                onLongClick = { onLongPress(game) }
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("Tüm Oyunlar", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        items(visibleGames, key = { it.path }) { game ->
            GameCard(
                game = game,
                onClick = { onPlay(game) },
                onLongClick = { onLongPress(game) }
            )
        }
        if (visibleGames.size < games.size) {
            item(key = "home-load-more", span = { GridItemSpan(maxLineSpan) }) {
                LoadMoreButton(games.size - visibleGames.size) {
                    visibleCount = minOf(visibleCount + GAME_PAGE_SIZE, games.size)
                }
            }
        }
    }
}

@Composable
private fun RecentsTab(
    games: List<GameEntry>,
    onPlay: (GameEntry) -> Unit,
    onLongPress: (GameEntry) -> Unit
) {
    val recents = remember(games) {
        games.filter { it.lastPlayed > 0 }.sortedByDescending { it.lastPlayed }
    }
    Column(Modifier.fillMaxSize()) {
        Text(
            "Son Oynananlar • ${recents.size}",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
        )
        if (recents.isEmpty()) {
            EmptyState(
                title = "Son oynanan oyun yok",
                message = "Bir oyun açtığında burada görünecek."
            )
        } else {
            GameGrid(recents, onPlay, onLongPress)
        }
    }
}

@Composable
private fun SearchTab(
    games: List<GameEntry>,
    query: String,
    onQueryChange: (String) -> Unit,
    onPlay: (GameEntry) -> Unit,
    onLongPress: (GameEntry) -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            placeholder = { Text("Oyun ara…") },
            leadingIcon = {
                Icon(Icons.Filled.Search, contentDescription = null)
            },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Filled.Close, contentDescription = "Aramayı temizle")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(28.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = Color.Transparent,
                cursorColor = MaterialTheme.colorScheme.primary
            )
        )
        val trimmed = query.trim()
        val snapshot = games
        val results = remember(snapshot, trimmed) {
            if (trimmed.isEmpty()) {
                snapshot
            } else {
                snapshot.filter { it.title.contains(trimmed, ignoreCase = true) }
            }
        }
        Text(
            if (trimmed.isEmpty()) "${games.size} oyun" else "${results.size} sonuç",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
        )
        if (results.isEmpty()) {
            EmptyState(
                title = if (trimmed.isEmpty()) "Aramaya başla" else "Sonuç yok",
                message = if (trimmed.isEmpty()) "Kütüphanendeki oyunlar arasında arama yapabilirsin."
                else "\"$trimmed\" ile eşleşen oyun bulunamadı."
            )
        } else {
            GameGrid(results, onPlay, onLongPress)
        }
    }
}

@Composable
private fun FavoritesTab(
    games: List<GameEntry>,
    onPlay: (GameEntry) -> Unit,
    onLongPress: (GameEntry) -> Unit
) {
    val favorites = remember(games) { games.filter { it.favorite } }
    if (favorites.isEmpty()) {
        EmptyState(
            title = "Favori oyun yok",
            message = "Bir oyunun kartına basılı tut ve Favorilere Ekle'yi seç."
        )
    } else {
        GameGrid(favorites, onPlay, onLongPress)
    }
}

@Composable
private fun SystemsTab(
    games: List<GameEntry>,
    selected: Platform?,
    onSelect: (Platform?) -> Unit,
    onPlay: (GameEntry) -> Unit,
    onLongPress: (GameEntry) -> Unit
) {
    val snapshot = games
    val counts = remember(snapshot) { snapshot.groupingBy { it.platform }.eachCount() }
    val availablePlatforms = listOf(Platform.NES, Platform.SNES, Platform.GB, Platform.GBC, Platform.GBA)
        .filter { (counts[it] ?: 0) > 0 }
    if (selected == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (availablePlatforms.isEmpty()) {
                Text(
                    "Henüz oyun eklenmemiş.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(8.dp)
                )
            }
            availablePlatforms.forEach { platform ->
                    val count = counts[platform] ?: 0
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(platform) },
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                        ),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.06f))
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ConsoleIcon(
                                platform = platform,
                                modifier = Modifier.size(38.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                platform.label,
                                color = Color(platform.color),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                if (count == 1) "1 oyun" else "$count oyun",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
        }
    } else {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { onSelect(null) }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri")
                }
                Text(
                    "${selected.label} Oyunları",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            val list = remember(snapshot, selected) { snapshot.filter { it.platform == selected } }
            if (list.isEmpty()) {
                EmptyState("Oyun yok", "Bu sistem için henüz oyun eklenmemiş.")
            } else {
                GameGrid(list, onPlay, onLongPress)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GameActionsSheet(
    game: GameEntry,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onRestart: () -> Unit,
    onToggleFavorite: () -> Unit,
    onPin: () -> Unit,
    onRemove: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Text(
                game.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(12.dp))
            GameActionRow(Icons.Filled.PlayArrow, "Devam Et", onClick = onPlay)
            GameActionRow(Icons.Filled.Refresh, "Yeniden Başlat", onClick = onRestart)
            GameActionRow(
                Icons.Filled.Favorite,
                if (game.favorite) "Favorilerden Çıkar" else "Favorilere Ekle",
                onClick = onToggleFavorite
            )
            GameActionRow(Icons.Filled.PushPin, "Ana Ekrana Sabitle", onClick = onPin)
            GameActionRow(
                Icons.Filled.Delete,
                "Kütüphaneden Kaldır",
                destructive = true,
                onClick = onRemove
            )
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun GameActionRow(
    icon: ImageVector,
    label: String,
    destructive: Boolean = false,
    onClick: () -> Unit
) {
    val color = if (destructive) Color(0xFFFF6B6B) else MaterialTheme.colorScheme.onSurface
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(24.dp)
        )
        Spacer(Modifier.width(16.dp))
        Text(label, color = color, fontSize = 16.sp)
    }
}

@Composable
internal fun ConsoleIcon(platform: Platform, modifier: Modifier = Modifier) {
    val icon = when (platform) {
        Platform.NES -> R.drawable.ic_console_nes
        Platform.SNES -> R.drawable.ic_console_snes
        Platform.GB -> R.drawable.ic_console_gb
        Platform.GBC -> R.drawable.ic_console_gbc
        Platform.GBA -> R.drawable.ic_console_gba
    }
    Image(
        painter = painterResource(icon),
        contentDescription = platform.label,
        modifier = modifier
    )
}

@Composable
private fun GameGrid(
    games: List<GameEntry>,
    onPlay: (GameEntry) -> Unit,
    onLongPress: (GameEntry) -> Unit
) {
    var visibleCount by remember(games) { mutableStateOf(GAME_PAGE_SIZE) }
    val visibleGames = games.take(visibleCount)
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 144.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(visibleGames, key = { it.path }) { game ->
            GameCard(
                game = game,
                onClick = { onPlay(game) },
                onLongClick = { onLongPress(game) }
            )
        }
        if (visibleGames.size < games.size) {
            item(key = "grid-load-more", span = { GridItemSpan(maxLineSpan) }) {
                LoadMoreButton(games.size - visibleGames.size) {
                    visibleCount = minOf(visibleCount + GAME_PAGE_SIZE, games.size)
                }
            }
        }
    }
}

@Composable
private fun LoadMoreButton(remaining: Int, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        TextButton(onClick = onClick) {
            Text("Daha fazla göster ($remaining oyun)")
        }
    }
}

@Composable
private fun EmptyState(title: String, message: String) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Filled.Gamepad,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(42.dp)
        )
        Spacer(Modifier.height(14.dp))
        Text(
            title,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(10.dp))
        Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GameCard(
    game: GameEntry,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.06f))
    ) {
        Column {
            GamePoster(game, Modifier.fillMaxWidth().height(170.dp))
            Column(Modifier.padding(12.dp)) {
                Text(
                    game.platform.label,
                    color = Color(game.platform.color),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    game.title,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun GamePoster(game: GameEntry, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var bitmap by remember(game.path) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(game.path) {
        bitmap = runCatching { ThumbnailStore.load(context, game) }.getOrNull()
    }
    Box(
        modifier = modifier.background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image.asImageBitmap(),
                contentDescription = game.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
            )
        } else {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(Color(game.platform.color).copy(alpha = 0.30f)),
                contentAlignment = Alignment.Center
            ) {
                ConsoleIcon(game.platform, Modifier.size(48.dp))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecentCard(game: GameEntry, onClick: () -> Unit, onLongClick: () -> Unit) {
    Card(
        modifier = Modifier
            .width(144.dp)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.06f))
    ) {
        Column {
            GamePoster(game, Modifier.fillMaxWidth().height(130.dp))
            Column(Modifier.padding(10.dp)) {
                Text(
                    game.title,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
