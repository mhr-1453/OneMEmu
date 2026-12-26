package com.onememu.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onememu.app.data.GameEntry
import com.onememu.app.data.GameLibrary
import com.onememu.app.data.Platform
import com.onememu.app.ui.OneMEmuTheme
import com.onememu.app.ui.SettingsActivity

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            OneMEmuTheme {
                MainTabsScreen()
            }
        }
        CrashReportDialog.showStored(this)
    }
}

/** Bottom navigation destinations: Ana Sayfa / Arama / Favoriler / Sistemler. */
private enum class Tab(val label: String, val icon: ImageVector) {
    Home("Ana Sayfa", Icons.Filled.Home),
    Search("Arama", Icons.Filled.Search),
    Favorites("Favoriler", Icons.Filled.Favorite),
    Systems("Sistemler", Icons.Filled.Gamepad)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainTabsScreen() {
    val context = LocalContext.current
    val games = remember { mutableStateListOf<GameEntry>().apply { addAll(GameLibrary.load(context)) } }
    var tab by remember { mutableStateOf(Tab.Home) }
    var query by remember { mutableStateOf("") }
    var selectedSystem by remember { mutableStateOf<Platform?>(null) }
    var pendingRemove by remember { mutableStateOf<GameEntry?>(null) }

    val refresh = {
        games.clear()
        games.addAll(GameLibrary.load(context))
        Unit
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            GameLibrary.importFrom(context, uri)
            refresh()
        }
    }

    val playGame: (GameEntry) -> Unit = { game ->
        GameLibrary.markPlayed(context, game.path)
        refresh()
        context.startActivity(
            Intent(context, EmulatorActivity::class.java)
                .putExtra(EmulatorActivity.EXTRA_ROM_PATH, game.path)
        )
    }

    val toggleFavorite: (GameEntry) -> Unit = { game ->
        GameLibrary.setFavorite(context, game.path, !game.favorite)
        refresh()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(tab.label, fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                ),
                actions = {
                    IconButton(onClick = {
                        context.startActivity(Intent(context, SettingsActivity::class.java))
                    }) {
                        Icon(Icons.Filled.Settings, contentDescription = "Ayarlar")
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                Tab.entries.forEach { entry ->
                    NavigationBarItem(
                        selected = tab == entry,
                        onClick = {
                            tab = entry
                            if (entry != Tab.Systems) selectedSystem = null
                        },
                        icon = { Icon(entry.icon, contentDescription = entry.label) },
                        label = { Text(entry.label) }
                    )
                }
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { picker.launch(null) },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Oyun ekle") }
            )
        }
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (tab) {
                Tab.Home -> HomeTab(games, playGame, toggleFavorite) { pendingRemove = it }
                Tab.Search -> SearchTab(
                    games, query,
                    onQueryChange = { query = it },
                    onPlay = playGame,
                    onToggleFavorite = toggleFavorite
                ) { pendingRemove = it }
                Tab.Favorites -> FavoritesTab(games, playGame, toggleFavorite) { pendingRemove = it }
                Tab.Systems -> SystemsTab(
                    games, selectedSystem,
                    onSelect = { selectedSystem = it },
                    onPlay = playGame,
                    onToggleFavorite = toggleFavorite
                ) { pendingRemove = it }
            }
        }
    }

    pendingRemove?.let { game ->
        AlertDialog(
            onDismissRequest = { pendingRemove = null },
            title = { Text("Oyun kaldırılsın mı?") },
            text = { Text("${game.title} kütüphaneden kaldırılsın mı? Kopyalanan ROM dosyası da silinir.") },
            confirmButton = {
                TextButton(onClick = {
                    GameLibrary.remove(context, game)
                    pendingRemove = null
                    refresh()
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
    onToggleFavorite: (GameEntry) -> Unit,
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
    val recents = games.filter { it.lastPlayed > 0 }
        .sortedByDescending { it.lastPlayed }
        .take(6)
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 120.dp),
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
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(recents, key = { "recent-" + it.path }) { game ->
                            RecentCard(game = game, onClick = { onPlay(game) })
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("Tüm Oyunlar", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        items(games, key = { it.path }) { game ->
            GameCard(
                game = game,
                onClick = { onPlay(game) },
                onLongClick = { onLongPress(game) },
                onToggleFavorite = { onToggleFavorite(game) }
            )
        }
    }
}

@Composable
private fun SearchTab(
    games: List<GameEntry>,
    query: String,
    onQueryChange: (String) -> Unit,
    onPlay: (GameEntry) -> Unit,
    onToggleFavorite: (GameEntry) -> Unit,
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
            singleLine = true
        )
        val trimmed = query.trim()
        val results = if (trimmed.isEmpty()) {
            games
        } else {
            games.filter { it.title.contains(trimmed, ignoreCase = true) }
        }
        if (results.isEmpty()) {
            EmptyState(
                title = if (trimmed.isEmpty()) "Aramaya başla" else "Sonuç yok",
                message = if (trimmed.isEmpty()) "Kütüphanendeki oyunlar arasında arama yapabilirsin."
                else "\"$trimmed\" ile eşleşen oyun bulunamadı."
            )
        } else {
            GameGrid(results, onPlay, onToggleFavorite, onLongPress)
        }
    }
}

@Composable
private fun FavoritesTab(
    games: List<GameEntry>,
    onPlay: (GameEntry) -> Unit,
    onToggleFavorite: (GameEntry) -> Unit,
    onLongPress: (GameEntry) -> Unit
) {
    val favorites = games.filter { it.favorite }
    if (favorites.isEmpty()) {
        EmptyState(
            title = "Favori oyun yok",
            message = "Bir oyunun kartındaki yıldıza dokunarak favorilerine ekleyebilirsin."
        )
    } else {
        GameGrid(favorites, onPlay, onToggleFavorite, onLongPress)
    }
}

@Composable
private fun SystemsTab(
    games: List<GameEntry>,
    selected: Platform?,
    onSelect: (Platform?) -> Unit,
    onPlay: (GameEntry) -> Unit,
    onToggleFavorite: (GameEntry) -> Unit,
    onLongPress: (GameEntry) -> Unit
) {
    if (selected == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            listOf(Platform.NES, Platform.SNES, Platform.GB, Platform.GBC, Platform.GBA)
                .forEach { platform ->
                    val count = games.count { it.platform == platform }
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(platform) },
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier
                                    .background(Color(platform.color), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    platform.label,
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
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
            val list = games.filter { it.platform == selected }
            if (list.isEmpty()) {
                EmptyState("Oyun yok", "Bu sistem için henüz oyun eklenmemiş.")
            } else {
                GameGrid(list, onPlay, onToggleFavorite, onLongPress)
            }
        }
    }
}

@Composable
private fun GameGrid(
    games: List<GameEntry>,
    onPlay: (GameEntry) -> Unit,
    onToggleFavorite: (GameEntry) -> Unit,
    onLongPress: (GameEntry) -> Unit
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 120.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(games, key = { it.path }) { game ->
            GameCard(
                game = game,
                onClick = { onPlay(game) },
                onLongClick = { onLongPress(game) },
                onToggleFavorite = { onToggleFavorite(game) }
            )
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
    onLongClick: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .background(Color(game.platform.color), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        game.platform.label,
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(Modifier.weight(1f))
                Icon(
                    imageVector = if (game.favorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                    contentDescription = if (game.favorite) "Favoriden çıkar" else "Favorilere ekle",
                    tint = if (game.favorite) Color(0xFFFFC93C)
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(22.dp)
                        .clickable { onToggleFavorite() }
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                game.title,
                fontSize = 13.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun RecentCard(game: GameEntry, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .width(120.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(Modifier.padding(10.dp)) {
            Box(
                Modifier
                    .background(Color(game.platform.color), RoundedCornerShape(8.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    game.platform.label,
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                game.title,
                fontSize = 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
