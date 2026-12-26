package com.onememu.app.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onememu.app.CrashReportDialog
import com.onememu.app.data.GamepadSkin
import com.onememu.app.data.RetroArchShader
import com.onememu.app.data.Settings

class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            OneMEmuTheme {
                SettingsScreen(onBack = { finish() })
            }
        }
        CrashReportDialog.showStored(this)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current

    var audio by remember { mutableStateOf(Settings.audioEnabled(context)) }
    var smooth by remember { mutableStateOf(Settings.bilinear(context)) }
    var haptics by remember { mutableStateOf(Settings.haptics(context)) }
    var frameSkip by remember { mutableStateOf(Settings.frameSkip(context)) }
    var gamepadSkin by remember { mutableStateOf(Settings.gamepadSkin(context)) }
    var shader by remember { mutableStateOf(Settings.retroShader(context)) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Ayarlar", fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            SettingsCard(title = "Ses") {
                SwitchRow(
                    title = "Oyun sesi",
                    subtitle = "Sistemin ses çıkışı",
                    checked = audio
                ) {
                    audio = it
                    Settings.setAudioEnabled(context, it)
                }
            }

            SettingsCard(title = "Görüntü") {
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

            SettingsCard(title = "Kontroller") {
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
                                    selected = gamepadSkin == skin,
                                    onClick = {
                                        gamepadSkin = skin
                                        Settings.setGamepadSkin(context, skin)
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
            }

            Text(
                "İpucu: Oyun içindeki menü düğmesinden (sağ üst) \"Hızlı ileri\"yi " +
                    "açarak oyunu normalden daha hızlı oynayabilirsin.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.06f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp)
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
