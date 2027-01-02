package com.onememu.app

import com.onememu.app.ui.text
import android.graphics.Bitmap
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
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items as lazyItems
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onKeyEvent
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
import kotlinx.coroutines.delay

@Composable
internal fun RetroHeader(title: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title,
            color = MaterialTheme.colorScheme.onBackground,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
internal fun RomScanOverlay(
    scanning: Boolean,
    onDismiss: () -> Unit,
    onSelectFolder: () -> Unit
) {
    val firstFocus = remember { FocusRequester() }
    var folderFocused by remember { mutableStateOf(false) }
    LaunchedEffect(scanning) {
        if (!scanning) {
            delay(120)
            runCatching { firstFocus.requestFocus() }
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            .clickable(onClick = {}),
        contentAlignment = Alignment.Center
    ) {
        Card(
            modifier = Modifier.padding(24.dp).fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.FolderOpen,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(32.dp)
                    )
                }
                Text(
                    text("Romlar taranıyor", "Scanning ROMs"),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    if (scanning) {
                        text("ROM dosyaları kütüphaneye ekleniyor, lütfen bekle…", "ROM files are being added to the library, please wait…")
                    } else {
                        text("Tarama için ROM klasörünü seç.", "Select a ROM folder to scan.")
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center
                )
                if (scanning) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = onDismiss) {
                            Text(text("Vazgeç", "Cancel"))
                        }
                        Spacer(Modifier.weight(1f))
                        Button(
                            onClick = onSelectFolder,
                            modifier = Modifier
                                .focusRequester(firstFocus)
                                .onFocusChanged { folderFocused = it.isFocused }
                                .then(
                                    if (folderFocused) Modifier.border(
                                        BorderStroke(2.dp, MaterialTheme.colorScheme.onPrimary),
                                        RoundedCornerShape(14.dp)
                                    ) else Modifier
                                ),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            )
                        ) {
                            Text(text("Klasör seç", "Select folder"))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun RetroHomeTab(
    games: List<GameEntry>,
    onPlay: (GameEntry) -> Unit,
    onLongPress: (GameEntry) -> Unit,
    onShowAll: (Platform?) -> Unit,
    showSearch: Boolean = true,
    rowLimit: Int = 8,
    firstCardFocusRequester: FocusRequester? = null
) {
    var query by remember { mutableStateOf("") }
    val trimmed = query.trim()
    Column(Modifier.fillMaxSize()) {
        if (showSearch) {
            RetroSearchField(query, { query = it })
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                games.isEmpty() -> RetroEmptyState(
                    title = text("Oyun kütüphanen boş", "Your game library is empty"),
                    message = text("Oyun ekle düğmesiyle ROM klasörünü seçebilirsin.", "You can select a ROM folder with the Add game button.")
                )
                trimmed.isNotEmpty() && showSearch -> RetroSearchResults(
                    games = games.filter { it.title.contains(trimmed, ignoreCase = true) },
                    query = trimmed,
                    onPlay = onPlay,
                    onLongPress = onLongPress
                )
                else -> RetroHomeSections(
                    games = games,
                    onPlay = onPlay,
                    onLongPress = onLongPress,
                    onShowAll = onShowAll,
                    rowLimit = rowLimit,
                    firstCardFocusRequester = firstCardFocusRequester
                )
            }
        }
    }
}

@Composable
private fun RetroSearchField(query: String, onQueryChange: (String) -> Unit) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        placeholder = { Text(text("Oyun ara", "Search games")) },
        leadingIcon = {
            Icon(Icons.Filled.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Filled.Close, contentDescription = text("Aramayı temizle", "Clear search"))
                }
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(20.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            focusedTextColor = MaterialTheme.colorScheme.onSurface,
            unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            unfocusedBorderColor = Color.Transparent,
            cursorColor = MaterialTheme.colorScheme.primary
        )
    )
}

@Composable
private fun RetroHomeSections(
    games: List<GameEntry>,
    onPlay: (GameEntry) -> Unit,
    onLongPress: (GameEntry) -> Unit,
    onShowAll: (Platform?) -> Unit,
    rowLimit: Int,
    firstCardFocusRequester: FocusRequester? = null
) {
    val recents = remember(games) {
        games.filter { it.lastPlayed > 0 }.sortedByDescending { it.lastPlayed }
    }
    val platforms = remember(games) {
        Platform.entries.filter { platform -> games.any { it.platform == platform } }
    }
    val firstRowIsRecents = recents.isNotEmpty()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 160.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (recents.isNotEmpty()) {
            item(key = "recent-header") {
                RetroSectionHeader(text("Son oynananlar", "Recently played"))
            }
            item(key = "recent-row") {
                RetroGameRow(
                    games = recents.take(rowLimit),
                    seeAllCount = recents.size,
                    onPlay = onPlay,
                    onLongPress = onLongPress,
                    onSeeAll = { onShowAll(null) },
                    firstCardFocusRequester = if (firstRowIsRecents) firstCardFocusRequester else null
                )
            }
        }
        platforms.forEach { platform ->
            val platformGames = games.filter { it.platform == platform }
            item(key = "header-${platform.name}") {
                RetroSectionHeader(platformTitle(platform), platform)
            }
            item(key = "row-${platform.name}") {
                RetroGameRow(
                    games = platformGames.take(rowLimit),
                    seeAllCount = platformGames.size,
                    onPlay = onPlay,
                    onLongPress = onLongPress,
                    onSeeAll = { onShowAll(platform) },
                    firstCardFocusRequester = if (!firstRowIsRecents && platform == platforms.firstOrNull()) {
                        firstCardFocusRequester
                    } else {
                        null
                    }
                )
            }
        }
    }
}

@Composable
private fun RetroSectionHeader(title: String, platform: Platform? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(width = 4.dp, height = 18.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.primary)
        )
        Spacer(Modifier.width(10.dp))
        if (platform != null) {
            ConsoleIcon(platform, Modifier.size(24.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            title,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

private fun platformTitle(platform: Platform): String = when (platform) {
    Platform.NES -> "Nintendo NES"
    Platform.SNES -> "Nintendo SNES"
    Platform.GB -> "Game Boy"
    Platform.GBC -> "Game Boy Color"
    Platform.GBA -> "Game Boy Advance"
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun RetroGameRow(
    games: List<GameEntry>,
    seeAllCount: Int,
    onPlay: (GameEntry) -> Unit,
    onLongPress: (GameEntry) -> Unit,
    onSeeAll: () -> Unit,
    firstCardFocusRequester: FocusRequester? = null
) {
    LazyRow(
        modifier = Modifier.then(
            if (BuildConfig.FLAVOR == "tv") Modifier.focusRestorer() else Modifier
        ),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        lazyItems(games, key = { it.path }) { game ->
            RetroGameCard(
                game = game,
                onClick = { onPlay(game) },
                onLongClick = { onLongPress(game) },
                focusRequester = if (firstCardFocusRequester != null && game.path == games.firstOrNull()?.path) {
                    firstCardFocusRequester
                } else {
                    null
                }
            )
        }
        item(key = "see-all") {
            RetroSeeAllCard(seeAllCount, onSeeAll)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RetroGameCard(
    game: GameEntry,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier.width(132.dp).height(176.dp),
    focusRequester: FocusRequester? = null
) {
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier = modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .shadow(8.dp, RoundedCornerShape(18.dp))
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(
                BorderStroke(
                    if (focused) 2.dp else 1.dp,
                    if (focused) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.06f)
                ),
                RoundedCornerShape(18.dp)
            )
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent { event ->
                val native = event.nativeKeyEvent
                val openActions = native.keyCode == android.view.KeyEvent.KEYCODE_MENU ||
                    (native.keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER && native.repeatCount > 0)
                if (native.action == android.view.KeyEvent.ACTION_DOWN && openActions) {
                    onLongClick()
                    true
                } else {
                    false
                }
            }
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        RetroPoster(game, Modifier.fillMaxWidth().height(128.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                game.title,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun RetroPoster(game: GameEntry, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var bitmap by remember(game.path) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(game.path) {
        bitmap = runCatching { ThumbnailStore.load(context, game) }.getOrNull()
    }
    Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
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
                    .background(Color(game.platform.color).copy(alpha = 0.30f)),
                contentAlignment = Alignment.Center
            ) {
                ConsoleIcon(game.platform, Modifier.size(42.dp))
            }
        }
    }
}

@Composable
private fun RetroSeeAllCard(count: Int, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .width(132.dp)
            .height(176.dp)
            .shadow(8.dp, RoundedCornerShape(18.dp))
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(
                BorderStroke(
                    if (focused) 2.dp else 1.dp,
                    if (focused) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.06f)
                ),
                RoundedCornerShape(18.dp)
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(17.dp))
                    .background(MaterialTheme.colorScheme.surface),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.ArrowForward,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text("Tümü gör\n($count)", "See all\n($count)"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp
            )
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun RetroSearchResults(
    games: List<GameEntry>,
    query: String,
    onPlay: (GameEntry) -> Unit,
    onLongPress: (GameEntry) -> Unit
) {
    if (games.isEmpty()) {
        RetroEmptyState(
            title = text("Sonuç yok", "No results"),
            message = text("\"$query\" ile eşleşen oyun bulunamadı.", "No games found matching \"$query\".")
        )
        return
    }
    Column(Modifier.fillMaxSize()) {
        Text(
            text("${games.size} sonuç", "${games.size} results"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
        )
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 132.dp),
            modifier = Modifier.fillMaxSize().then(
                if (BuildConfig.FLAVOR == "tv") Modifier.focusRestorer() else Modifier
            ),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 160.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            gridItems(games, key = { it.path }) { game ->
                RetroGameCard(
                    game = game,
                    onClick = { onPlay(game) },
                    onLongClick = { onLongPress(game) },
                    modifier = Modifier.fillMaxWidth().height(176.dp)
                )
            }
        }
    }
}

@Composable
private fun RetroEmptyState(title: String, message: String) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Filled.Gamepad,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(42.dp)
        )
        Spacer(Modifier.height(14.dp))
        Text(title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(10.dp))
        Text(
            message,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp
        )
    }
}

@Composable
internal fun RetroBottomBar(
    tab: Tab,
    onSelect: (Tab) -> Unit,
    onSettings: () -> Unit
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(tab) {
        runCatching { focusRequester.requestFocus() }
    }
    val focusEntry = if (tab == Tab.Home || tab == Tab.Favorites || tab == Tab.Systems) tab else Tab.Home
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(
                    BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                    RoundedCornerShape(24.dp)
                )
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Tab.entries.filterNot { it == Tab.Search || it == Tab.Recents }.forEach { entry ->
                RetroNavIcon(
                    icon = entry.icon,
                    label = text(entry.trLabel, entry.enLabel),
                    selected = tab == entry,
                    onClick = { onSelect(entry) },
                    focusRequester = if (entry == focusEntry) focusRequester else null
                )
            }
            RetroNavIcon(
                icon = Icons.Filled.Settings,
                label = text("Ayarlar", "Settings"),
                selected = false,
                onClick = onSettings
            )
        }
    }
}

@Composable
internal fun RetroNavigationRail(
    tab: Tab,
    onSelect: (Tab) -> Unit,
    onSettings: () -> Unit,
    requestInitialFocus: Boolean = true
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(tab, requestInitialFocus) {
        if (requestInitialFocus) {
            runCatching { focusRequester.requestFocus() }
        }
    }
    val focusEntry = if (tab == Tab.Home || tab == Tab.Favorites || tab == Tab.Systems) tab else Tab.Home
    Column(
        modifier = Modifier
            .width(64.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(
                BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                RoundedCornerShape(24.dp)
            )
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Tab.entries.filterNot { it == Tab.Search || it == Tab.Recents }.forEach { entry ->
            RetroNavIcon(
                icon = entry.icon,
                label = text(entry.trLabel, entry.enLabel),
                selected = tab == entry,
                onClick = { onSelect(entry) },
                focusRequester = if (entry == focusEntry) focusRequester else null
            )
        }
        RetroNavIcon(
            icon = Icons.Filled.Settings,
            label = text("Ayarlar", "Settings"),
            selected = false,
            onClick = onSettings
        )
    }
}

@Composable
private fun RetroNavIcon(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .width(68.dp)
            .clip(shape)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .background(
                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                else Color.Transparent
            )
            .then(
                if (focused || selected) {
                    Modifier.border(
                        BorderStroke(if (focused) 2.dp else 1.dp, MaterialTheme.colorScheme.primary),
                        shape
                    )
                } else {
                    Modifier
                }
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = label,
            color = if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}
