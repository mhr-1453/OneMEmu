package com.onememu.app

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onememu.app.data.GameEntry
import com.onememu.app.data.Platform
import com.onememu.app.data.ThumbnailStore
import com.onememu.app.ui.text
import kotlinx.coroutines.delay

private const val GAME_PAGE_SIZE = 20

@Composable
internal fun RecentsTab(
    games: List<GameEntry>,
    onPlay: (GameEntry) -> Unit,
    onLongPress: (GameEntry) -> Unit
) {
    val recents = remember(games) {
        games.filter { it.lastPlayed > 0 }.sortedByDescending { it.lastPlayed }
    }
    Column(Modifier.fillMaxSize()) {
        Text(
            text("Son Oynananlar • ${recents.size}", "Recently Played • ${recents.size}"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
        )
        if (recents.isEmpty()) {
            EmptyState(
                title = text("Son oynanan oyun yok", "No recently played games"),
                message = text("Bir oyun açtığında burada görünecek.", "It will appear here when you open a game.")
            )
        } else {
            GameGrid(recents, onPlay, onLongPress)
        }
    }
}

@Composable
internal fun SearchTab(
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
            placeholder = { Text(text("Oyun ara…", "Search games…")) },
            leadingIcon = {
                Icon(Icons.Filled.Search, contentDescription = null)
            },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Filled.Close, contentDescription = text("Aramayı temizle", "Clear search"))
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
            if (trimmed.isEmpty()) text("${games.size} oyun", "${games.size} games") else text("${results.size} sonuç", "${results.size} results"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
        )
        if (results.isEmpty()) {
            EmptyState(
                title = if (trimmed.isEmpty()) text("Aramaya başla", "Start searching") else text("Sonuç yok", "No results"),
                message = if (trimmed.isEmpty()) text("Kütüphanendeki oyunlar arasında arama yapabilirsin.", "You can search among the games in your library.")
                else text("\"$trimmed\" ile eşleşen oyun bulunamadı.", "No games found matching \"$trimmed\".")
            )
        } else {
            GameGrid(results, onPlay, onLongPress)
        }
    }
}

@Composable
internal fun FavoritesTab(
    games: List<GameEntry>,
    onPlay: (GameEntry) -> Unit,
    onLongPress: (GameEntry) -> Unit
) {
    val favorites = remember(games) { games.filter { it.favorite } }
    if (favorites.isEmpty()) {
        EmptyState(
            title = text("Favori oyun yok", "No favorite games"),
            message = text("Bir oyunun kartına basılı tut ve Favorilere Ekle'yi seç.", "Long-press a game card and choose Add to Favorites.")
        )
    } else {
        GameGrid(favorites, onPlay, onLongPress)
    }
}

@Composable
internal fun SystemsTab(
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
                    text("Henüz oyun eklenmemiş.", "No games have been added yet."),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(8.dp)
                )
            }
            availablePlatforms.forEach { platform ->
                    val count = counts[platform] ?: 0
                    var focused by remember { mutableStateOf(false) }
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { focused = it.isFocused }
                            .clickable { onSelect(platform) },
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                        ),
                        border = BorderStroke(
                            if (focused) 2.dp else 1.dp,
                            if (focused) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.06f)
                        )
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
                                if (count == 1) text("1 oyun", "1 game") else text("$count oyun", "$count games"),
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
                var backFocused by remember { mutableStateOf(false) }
                IconButton(
                    onClick = { onSelect(null) },
                    modifier = Modifier
                        .onFocusChanged { backFocused = it.isFocused }
                        .then(
                            if (backFocused) Modifier.border(
                                BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                                RoundedCornerShape(24.dp)
                            ) else Modifier
                        )
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = text("Geri", "Back"))
                }
                Text(
                    text("${selected.label} Oyunları", "${selected.label} Games"),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            val list = remember(snapshot, selected) { snapshot.filter { it.platform == selected } }
            if (list.isEmpty()) {
                EmptyState(text("Oyun yok", "No games"), text("Bu sistem için henüz oyun eklenmemiş.", "No games have been added for this system yet."))
            } else {
                GameGrid(list, onPlay, onLongPress)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GameActionsSheet(
    game: GameEntry,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onRestart: () -> Unit,
    onToggleFavorite: () -> Unit,
    onPin: () -> Unit,
    onRemove: () -> Unit
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(200)
        runCatching { firstFocus.requestFocus() }
    }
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
            GameActionRow(
                Icons.Filled.PlayArrow,
                text("Devam Et", "Continue"),
                onClick = onPlay,
                focusRequester = firstFocus
            )
            GameActionRow(Icons.Filled.Refresh, text("Yeniden Başlat", "Restart"), onClick = onRestart)
            GameActionRow(
                Icons.Filled.Favorite,
                if (game.favorite) text("Favorilerden Çıkar", "Remove from Favorites") else text("Favorilere Ekle", "Add to Favorites"),
                onClick = onToggleFavorite
            )
            GameActionRow(Icons.Filled.PushPin, text("Ana Ekrana Sabitle", "Pin to home screen"), onClick = onPin)
            GameActionRow(
                Icons.Filled.Delete,
                text("Kütüphaneden Kaldır", "Remove from library"),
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
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null
) {
    val color = if (destructive) Color(0xFFFF6B6B) else MaterialTheme.colorScheme.onSurface
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .then(
                if (focused) Modifier.border(
                    BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                    shape
                ) else Modifier
            )
            .background(
                if (focused) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                else Color.Transparent
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 14.dp),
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
        contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 160.dp),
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
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        TextButton(
            onClick = onClick,
            modifier = Modifier
                .onFocusChanged { focused = it.isFocused }
                .then(
                    if (focused) Modifier.border(
                        BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                        RoundedCornerShape(24.dp)
                    ) else Modifier
                )
        ) {
            Text(text("Daha fazla göster ($remaining oyun)", "Show more ($remaining games)"))
        }
    }
}

@Composable
internal fun EmptyState(title: String, message: String) {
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
    var focused by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent { event ->
                val native = event.nativeKeyEvent
                if (native.action == android.view.KeyEvent.ACTION_DOWN) {
                    when (native.keyCode) {
                        android.view.KeyEvent.KEYCODE_DPAD_CENTER,
                        android.view.KeyEvent.KEYCODE_ENTER,
                        android.view.KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                            onClick()
                            true
                        }
                        android.view.KeyEvent.KEYCODE_MENU -> {
                            onLongClick()
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            }
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = BorderStroke(
            if (focused) 2.dp else 1.dp,
            if (focused) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.07f)
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp, focusedElevation = 12.dp)
    ) {
        Column {
            GamePoster(game, Modifier.fillMaxWidth().height(164.dp))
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
                    .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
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
