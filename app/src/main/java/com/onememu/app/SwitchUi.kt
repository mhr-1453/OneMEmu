package com.onememu.app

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onememu.app.data.GameEntry
import com.onememu.app.data.Platform
import com.onememu.app.data.ThumbnailStore

private val SwitchBackground = Color(0xFF0B0D12)
private val SwitchSurface = Color(0xFF11151C)
private val SwitchMuted = Color(0xFF9AA3B2)
private val SwitchRed = Color(0xFFE60012)
private val SwitchBlue = Color(0xFF00A8E8)

private const val SWITCH_PAGE_SIZE = 20

@Composable
fun SwitchHeader(onSettings: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(SwitchSurface)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(SwitchRed),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.Gamepad,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text(
                text = "OneMEmu",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "SWITCH",
                color = SwitchBlue,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.sp
            )
        }
        Spacer(Modifier.weight(1f))
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(Color(0xFF272D38))
                .clickable(onClick = onSettings),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.Settings,
                contentDescription = "Ayarlar",
                tint = Color.White,
                modifier = Modifier.size(21.dp)
            )
        }
    }
}

@Composable
internal fun SwitchBottomBar(tab: Tab, onSelect: (Tab) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(SwitchBackground)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        Tab.entries.forEach { entry ->
            val selected = tab == entry
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable { onSelect(entry) }
                    .padding(vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(if (selected) Color.White else Color.Transparent),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = entry.icon,
                        contentDescription = entry.label,
                        tint = if (selected) SwitchBackground else SwitchMuted,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = entry.label,
                    color = if (selected) Color.White else SwitchMuted,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun SwitchAddButton(onClick: () -> Unit) {
    ExtendedFloatingActionButton(
        onClick = onClick,
        icon = {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = null,
                tint = SwitchBackground
            )
        },
        text = {
            Text(
                text = "Oyun Ekle",
                color = SwitchBackground,
                fontWeight = FontWeight.Bold
            )
        },
        containerColor = Color.White,
        contentColor = SwitchBackground,
        shape = RoundedCornerShape(28.dp)
    )
}

@Composable
fun SwitchHomeTab(
    games: List<GameEntry>,
    onPlay: (GameEntry) -> Unit,
    onLongPress: (GameEntry) -> Unit
) {
    if (games.isEmpty()) {
        SwitchEmptyState(
            title = "Oyun kütüphanen boş",
            message = "\"Oyun Ekle\"ye bas ve ROM klasörünü seç. Oyunların burada Switch ana menüsü kartlarında görünecek."
        )
        return
    }

    val recents = remember(games) {
        games.filter { it.lastPlayed > 0 }
            .sortedByDescending { it.lastPlayed }
            .take(6)
    }
    var visibleCount by remember(games) { mutableStateOf(SWITCH_PAGE_SIZE) }
    val visibleGames = games.take(visibleCount)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (recents.isNotEmpty()) {
            item(key = "switch-recents-title") {
                SwitchSectionTitle(
                    text = "Son Oynananlar",
                    modifier = Modifier.padding(horizontal = 20.dp)
                )
            }
            item(key = "switch-recents-row") {
                SwitchGameRow(
                    games = recents,
                    recent = true,
                    onPlay = onPlay,
                    onLongPress = onLongPress
                )
            }
        }
        item(key = "switch-library-title") {
            SwitchSectionTitle(
                text = "Oyun Kütüphanesi",
                modifier = Modifier.padding(horizontal = 20.dp)
            )
        }
        item(key = "switch-library-row") {
            SwitchGameRow(
                games = visibleGames,
                onPlay = onPlay,
                onLongPress = onLongPress
            )
        }
        if (visibleGames.size < games.size) {
            item(key = "switch-home-load-more") {
                SwitchLoadMore(games.size - visibleGames.size) {
                    visibleCount = minOf(visibleCount + SWITCH_PAGE_SIZE, games.size)
                }
            }
        }
    }
}

@Composable
private fun SwitchSectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = Color.White,
        fontSize = 18.sp,
        fontWeight = FontWeight.Bold,
        modifier = modifier
    )
}

@Composable
private fun SwitchGameRow(
    games: List<GameEntry>,
    recent: Boolean = false,
    onPlay: (GameEntry) -> Unit,
    onLongPress: (GameEntry) -> Unit
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        games.forEach { game ->
            item(key = game.path) {
                SwitchGameCard(
                    game = game,
                    modifier = if (recent) {
                        Modifier.width(230.dp).height(150.dp)
                    } else {
                        Modifier.width(280.dp).height(180.dp)
                    },
                    onClick = { onPlay(game) },
                    onLongClick = { onLongPress(game) },
                    recent = recent
                )
            }
        }
    }
}

@Composable
fun SwitchSearchTab(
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
                .padding(horizontal = 20.dp, vertical = 16.dp),
            placeholder = { Text("Oyun ara…", color = SwitchMuted) },
            leadingIcon = {
                Icon(Icons.Filled.Search, contentDescription = null, tint = SwitchMuted)
            },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = "Aramayı temizle",
                            tint = SwitchMuted
                        )
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(24.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Color(0xFF272D38),
                unfocusedContainerColor = Color(0xFF272D38),
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedBorderColor = SwitchBlue,
                unfocusedBorderColor = Color.Transparent,
                cursorColor = SwitchBlue
            )
        )
        val trimmed = query.trim()
        val results = remember(games, trimmed) {
            if (trimmed.isEmpty()) games
            else games.filter { it.title.contains(trimmed, ignoreCase = true) }
        }
        Text(
            text = if (trimmed.isEmpty()) "${games.size} oyun" else "${results.size} sonuç",
            color = SwitchMuted,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)
        )
        if (results.isEmpty()) {
            SwitchEmptyState(
                title = if (trimmed.isEmpty()) "Aramaya başla" else "Sonuç yok",
                message = if (trimmed.isEmpty()) {
                    "Kütüphanendeki oyunlar arasında arama yapabilirsin."
                } else {
                    "\"$trimmed\" ile eşleşen oyun bulunamadı."
                }
            )
        } else {
            SwitchGameGrid(results, onPlay, onLongPress)
        }
    }
}

@Composable
fun SwitchFavoritesTab(
    games: List<GameEntry>,
    onPlay: (GameEntry) -> Unit,
    onLongPress: (GameEntry) -> Unit
) {
    val favorites = remember(games) { games.filter { it.favorite } }
    if (favorites.isEmpty()) {
        SwitchEmptyState(
            title = "Favori oyun yok",
            message = "Bir oyun kartına basılı tut ve Favorilere Ekle'yi seç."
        )
    } else {
        SwitchGameGrid(favorites, onPlay, onLongPress)
    }
}

@Composable
fun SwitchSystemsTab(
    games: List<GameEntry>,
    selected: Platform?,
    onSelect: (Platform?) -> Unit,
    onPlay: (GameEntry) -> Unit,
    onLongPress: (GameEntry) -> Unit
) {
    val counts = remember(games) { games.groupingBy { it.platform }.eachCount() }
    val availablePlatforms = listOf(Platform.NES, Platform.SNES, Platform.GB, Platform.GBC, Platform.GBA)
        .filter { (counts[it] ?: 0) > 0 }

    if (selected == null) {
        if (availablePlatforms.isEmpty()) {
            SwitchEmptyState(
                title = "Henüz sistem yok",
                message = "Oyun eklediğinde konsolların burada kart olarak görünecek."
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 240.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(20.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(availablePlatforms, key = { it.name }) { platform ->
                    SwitchSystemCard(
                        platform = platform,
                        count = counts[platform] ?: 0,
                        onClick = { onSelect(platform) }
                    )
                }
            }
        }
    } else {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { onSelect(null) }) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Geri",
                        tint = Color.White
                    )
                }
                Text(
                    text = "${selected.label} Oyunları",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            val list = remember(games, selected) { games.filter { it.platform == selected } }
            SwitchGameGrid(list, onPlay, onLongPress)
        }
    }
}

@Composable
private fun SwitchSystemCard(
    platform: Platform,
    count: Int,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(24.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(124.dp)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        Color(platform.color).copy(alpha = 0.42f),
                        Color(0xFF1B2130)
                    )
                )
            )
            .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)), shape)
            .clickable(onClick = onClick)
            .padding(18.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(62.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.Black.copy(alpha = 0.24f)),
                contentAlignment = Alignment.Center
            ) {
                ConsoleIcon(platform, Modifier.size(42.dp))
            }
            Spacer(Modifier.width(16.dp))
            Column {
                Text(
                    text = platform.label,
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (count == 1) "1 oyun" else "$count oyun",
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 13.sp
                )
            }
        }
    }
}

@Composable
private fun SwitchGameGrid(
    games: List<GameEntry>,
    onPlay: (GameEntry) -> Unit,
    onLongPress: (GameEntry) -> Unit
) {
    var visibleCount by remember(games) { mutableStateOf(SWITCH_PAGE_SIZE) }
    val visibleGames = games.take(visibleCount)
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 260.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        items(visibleGames, key = { it.path }) { game ->
            SwitchGameCard(
                game = game,
                modifier = Modifier.fillMaxWidth().height(180.dp),
                onClick = { onPlay(game) },
                onLongClick = { onLongPress(game) }
            )
        }
        if (visibleGames.size < games.size) {
            item(key = "switch-grid-load-more", span = { GridItemSpan(maxLineSpan) }) {
                SwitchLoadMore(games.size - visibleGames.size) {
                    visibleCount = minOf(visibleCount + SWITCH_PAGE_SIZE, games.size)
                }
            }
        }
    }
}

@Composable
private fun SwitchLoadMore(remaining: Int, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(12.dp),
        contentAlignment = Alignment.Center
    ) {
        TextButton(onClick = onClick) {
            Text(
                text = "Daha fazla göster ($remaining oyun)",
                color = SwitchBlue,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun SwitchEmptyState(
    title: String,
    message: String,
    modifier: Modifier = Modifier.fillMaxSize()
) {
    Column(
        modifier = modifier.padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(SwitchRed.copy(alpha = 0.20f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.Gamepad,
                contentDescription = null,
                tint = SwitchRed,
                modifier = Modifier.size(34.dp)
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = title,
            color = Color.White,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = message,
            color = SwitchMuted,
            fontSize = 14.sp,
            textAlign = TextAlign.Center
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SwitchGameCard(
    game: GameEntry,
    modifier: Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    recent: Boolean = false
) {
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(Color(0xFF1B2130))
            .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)), shape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        SwitchGamePoster(game, Modifier.matchParentSize())
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.88f)
                        )
                    )
                )
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(14.dp)
        ) {
            Text(
                text = game.platform.label,
                color = SwitchBlue,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = game.title,
                color = Color.White,
                fontSize = if (recent) 14.sp else 16.sp,
                lineHeight = if (recent) 18.sp else 21.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SwitchGamePoster(game: GameEntry, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var bitmap by remember(game.path) { mutableStateOf<android.graphics.Bitmap?>(null) }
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
                modifier = Modifier.matchParentSize()
            )
        } else {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.linearGradient(
                            listOf(
                                Color(game.platform.color).copy(alpha = 0.72f),
                                Color(0xFF11151C)
                            )
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                ConsoleIcon(game.platform, Modifier.size(52.dp))
            }
        }
    }
}
