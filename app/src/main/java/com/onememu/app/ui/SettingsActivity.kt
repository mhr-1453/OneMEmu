package com.onememu.app.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onememu.app.CrashReportDialog
import com.onememu.app.data.AppTheme
import com.onememu.app.data.GamepadSkin
import com.onememu.app.data.RetroArchShader
import com.onememu.app.data.Settings

class SettingsActivity : ComponentActivity() {
    private val themeState = mutableStateOf(AppTheme.ONEMEMU)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        themeState.value = Settings.appTheme(this)
        setContent {
            OneMEmuTheme(themeState.value) {
                SettingsScreen(
                    theme = themeState.value,
                    onThemeChange = { newTheme ->
                        themeState.value = newTheme
                        Settings.setAppTheme(this@SettingsActivity, newTheme)
                    },
                    onBack = { finish() }
                )
            }
        }
        CrashReportDialog.showStored(this)
    }
}

private enum class SettingsSection(val label: String, val icon: ImageVector) {
    DISPLAY("Görüntü", Icons.Filled.Tv),
    CONTROLS("Kontroller", Icons.Filled.Gamepad),
    THEME("Tema", Icons.Filled.Settings)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScreen(
    theme: AppTheme,
    onThemeChange: (AppTheme) -> Unit,
    onBack: () -> Unit
) {
    var selectedSection by remember { mutableStateOf(SettingsSection.DISPLAY) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text("Ayarlar", fontWeight = FontWeight.Bold, fontSize = 22.sp)
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri")
                    }
                }
            )
        }
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val landscape = maxWidth > maxHeight
            if (landscape) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(20.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    SettingsNavigation(
                        selected = selectedSection,
                        onSelect = { selectedSection = it },
                        vertical = true,
                        modifier = Modifier.width(220.dp)
                    )
                    SettingsSectionBody(
                        section = selectedSection,
                        theme = theme,
                        onThemeChange = onThemeChange,
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    SettingsNavigation(
                        selected = selectedSection,
                        onSelect = { selectedSection = it },
                        vertical = false,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 12.dp)
                    )
                    SettingsSectionBody(
                        section = selectedSection,
                        theme = theme,
                        onThemeChange = onThemeChange,
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsNavigation(
    selected: SettingsSection,
    onSelect: (SettingsSection) -> Unit,
    vertical: Boolean,
    modifier: Modifier
) {
    if (vertical) {
        Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SettingsSection.entries.forEach { section ->
                SettingsNavItem(
                    section = section,
                    selected = selected == section,
                    onClick = { onSelect(section) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    } else {
        Row(
            modifier = modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SettingsSection.entries.forEach { section ->
                SettingsNavItem(
                    section = section,
                    selected = selected == section,
                    onClick = { onSelect(section) },
                    modifier = Modifier.width(150.dp)
                )
            }
        }
    }
}

@Composable
private fun SettingsNavItem(
    section: SettingsSection,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier
) {
    val shape = RoundedCornerShape(16.dp)
    Card(
        modifier = modifier.clickable(onClick = onClick),
        shape = shape,
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                section.icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.width(12.dp))
            Text(
                section.label,
                color = if (selected) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onSurface,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            )
        }
    }
}

@Composable
private fun SettingsSectionBody(
    section: SettingsSection,
    theme: AppTheme,
    onThemeChange: (AppTheme) -> Unit,
    modifier: Modifier
) {
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        when (section) {
            SettingsSection.DISPLAY -> DisplaySettings()
            SettingsSection.CONTROLS -> ControlsSettings()
            SettingsSection.THEME -> ThemeSettings(theme, onThemeChange)
        }
    }
}

@Composable
private fun DisplaySettings() {
    val context = LocalContext.current
    var audio by remember { mutableStateOf(Settings.audioEnabled(context)) }
    var smooth by remember { mutableStateOf(Settings.bilinear(context)) }
    var frameSkip by remember { mutableStateOf(Settings.frameSkip(context)) }
    var shader by remember { mutableStateOf(Settings.retroShader(context)) }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SettingsCard("Genel") {
            SwitchRow(
                title = "Oyun sesi",
                subtitle = "Sistemin ses çıkışı",
                checked = audio,
                onChange = {
                    audio = it
                    Settings.setAudioEnabled(context, it)
                }
            )
            SwitchRow(
                title = "Yumuşatma",
                subtitle = "Kapalı: keskin piksel görünümü (önerilen)",
                checked = smooth,
                onChange = {
                    smooth = it
                    Settings.setBilinear(context, it)
                }
            )
        }
        SettingsCard("Kare atlama") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0 to "Kapalı", 1 to "1", 2 to "2", 3 to "3").forEach { (value, label) ->
                    SettingsChip(
                        label = label,
                        selected = frameSkip == value,
                        onClick = {
                            frameSkip = value
                            Settings.setFrameSkip(context, value)
                        }
                    )
                }
            }
            Text(
                "Zayıf cihazlarda daha akıcı görünüm için bazı kareleri göstermez.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp
            )
        }
        SettingsCard("OneMEmu shaderları") {
            Text(
                "Kendi yazdığımız GLSL efektleri: CRT eğriliği, ışık, scanline, mask ve vignette.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RetroArchShader.entries.chunked(2).forEach { presets ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        presets.forEach { preset ->
                            SettingsChip(
                                label = preset.label,
                                selected = shader == preset,
                                onClick = {
                                    shader = preset
                                    Settings.setRetroShader(context, preset)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ControlsSettings() {
    val context = LocalContext.current
    var haptics by remember { mutableStateOf(Settings.haptics(context)) }
    var skinSelection by remember { mutableStateOf(Settings.gamepadSkinId(context)) }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SettingsCard("Dokunma") {
            SwitchRow(
                title = "Dokunma titreşimi",
                subtitle = "Düğmelere basınca titrer",
                checked = haptics,
                onChange = {
                    haptics = it
                    Settings.setHaptics(context, it)
                }
            )
        }
        SettingsCard("Kontrol skini") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GamepadSkin.entries.chunked(2).forEach { skins ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        skins.forEach { skin ->
                            SettingsChip(
                                label = skin.label,
                                selected = skinSelection == skin.id,
                                onClick = {
                                    skinSelection = skin.id
                                    Settings.setGamepadSkinId(context, skin.id)
                                }
                            )
                        }
                    }
                }
            }
            Text(
                "OneMEmu skinini seç; NES, SNES, GB, GBC ve GBA için konsol tasarımları kullanılır.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp
            )
        }
        CustomSkinsSection(
            selectedId = skinSelection,
            onSelect = { id ->
                skinSelection = id
                Settings.setGamepadSkinId(context, id)
            }
        )
    }
}

@Composable
private fun ThemeSettings(
    theme: AppTheme,
    onThemeChange: (AppTheme) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SettingsCard("Arayüz teması") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppTheme.entries.forEach { option ->
                    SettingsChip(
                        label = option.label,
                        selected = theme == option,
                        onClick = { onThemeChange(option) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            Text(
                if (theme == AppTheme.SWITCH) {
                    "OneMEmu Switch: yatay oyun kartları, alt simge menüsü ve konsol kartlarıyla Switch ana menüsü tarzı."
                } else {
                    "Yeşil vurgulu nötr koyu OneMEmu teması."
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp
            )
        }
        SettingsCard("Yerleşim") {
            Text(
                "Yatay ekranda bölümler yan menüde, dikey ekranda üst sekmede gösterilir.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            content()
        }
    }
}

@Composable
private fun SettingsChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primary,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
        )
    )
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(
                subtitle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp
            )
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
