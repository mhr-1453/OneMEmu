package com.onememu.app.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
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

private enum class SettingsSection(val label: String) {
    DISPLAY("Görüntü"),
    CONTROLS("Kontroller"),
    THEME("Tema")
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
                title = { Text("Ayarlar", fontWeight = FontWeight.Bold) },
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
                    modifier = Modifier.fillMaxSize().padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    SettingsNavigation(
                        selected = selectedSection,
                        onSelect = { selectedSection = it },
                        vertical = true,
                        modifier = Modifier.width(180.dp)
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
                        modifier = Modifier.fillMaxWidth().padding(16.dp)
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
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SettingsSection.entries.forEach { section ->
                FilterChip(
                    selected = selected == section,
                    onClick = { onSelect(section) },
                    label = { Text(section.label) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                    )
                )
            }
        }
    } else {
        Row(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SettingsSection.entries.forEach { section ->
                FilterChip(
                    selected = selected == section,
                    onClick = { onSelect(section) },
                    label = { Text(section.label) },
                    shape = RoundedCornerShape(16.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                    )
                )
            }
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
    SettingsCard(
        title = section.label,
        modifier = modifier.verticalScroll(rememberScrollState())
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

    SwitchRow(
        title = "Oyun sesi",
        subtitle = "Sistemin ses çıkışı",
        checked = audio
    ) {
        audio = it
        Settings.setAudioEnabled(context, it)
    }
    SwitchRow(
        title = "Yumuşatma",
        subtitle = "Kapalı: keskin piksel görünümü (önerilen)",
        checked = smooth
    ) {
        smooth = it
        Settings.setBilinear(context, it)
    }
    Text(
        "Kare atlama",
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 12.dp, bottom = 2.dp)
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(0 to "Kapalı", 1 to "1", 2 to "2", 3 to "3").forEach { (value, label) ->
            FilterChip(
                shape = RoundedCornerShape(20.dp),
                selected = frameSkip == value,
                onClick = {
                    frameSkip = value
                    Settings.setFrameSkip(context, value)
                },
                label = { Text(label) }
            )
        }
    }
    Text(
        "Zayıf cihazlarda daha akıcı görünüm için bazı kareleri göstermez.",
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 12.sp
    )
    Text(
        "OneMEmu shaderları",
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 12.dp, bottom = 2.dp)
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RetroArchShader.entries.chunked(2).forEach { presets ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                presets.forEach { preset ->
                    FilterChip(
                        shape = RoundedCornerShape(20.dp),
                        selected = shader == preset,
                        onClick = {
                            shader = preset
                            Settings.setRetroShader(context, preset)
                        },
                        label = { Text(preset.label) }
                    )
                }
            }
        }
    }
    Text(
        "Kendi yazdığımız GLSL efektleri: CRT eğriliği, ışık, scanline, mask ve vignette.",
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 12.sp
    )
}

@Composable
private fun ControlsSettings() {
    val context = LocalContext.current
    var haptics by remember { mutableStateOf(Settings.haptics(context)) }
    var skinSelection by remember { mutableStateOf(Settings.gamepadSkinId(context)) }

    SwitchRow(
        title = "Dokunma titreşimi",
        subtitle = "Düğmelere basınca titrer",
        checked = haptics
    ) {
        haptics = it
        Settings.setHaptics(context, it)
    }
    Text(
        "Kontrol skini",
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 12.dp, bottom = 2.dp)
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GamepadSkin.entries.chunked(2).forEach { skins ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                skins.forEach { skin ->
                    FilterChip(
                        shape = RoundedCornerShape(20.dp),
                        selected = skinSelection == skin.id,
                        onClick = {
                            skinSelection = skin.id
                            Settings.setGamepadSkinId(context, skin.id)
                        },
                        label = { Text(skin.label) }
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
    CustomSkinsSection(
        selectedId = skinSelection,
        onSelect = { id ->
            skinSelection = id
            Settings.setGamepadSkinId(context, id)
        }
    )
}

@Composable
private fun ThemeSettings(
    theme: AppTheme,
    onThemeChange: (AppTheme) -> Unit
) {
    Text(
        "Arayüz teması",
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AppTheme.entries.forEach { option ->
            FilterChip(
                shape = RoundedCornerShape(20.dp),
                selected = theme == option,
                onClick = { onThemeChange(option) },
                label = { Text(option.label) },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
    Text(
        if (theme == AppTheme.SWITCH) {
            "OneMEmu Switch: yatay oyun kartları, alt simge menüsü ve konsol kartlarıyla Switch ana menüsü tarzı."
        } else {
            "Nötr koyu zemin ve mor vurgulu OneMEmu teması."
        },
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 12.sp
    )
    Text(
        "Yatay ekranda bölümler yan menüde, dikey ekranda üst sekmede gösterilir.",
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 12.sp
    )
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
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp)
            Text(
                subtitle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp
            )
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
