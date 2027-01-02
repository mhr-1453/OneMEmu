package com.onememu.app.ui

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Button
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onememu.app.CrashReportDialog
import com.onememu.app.BuildConfig
import com.onememu.app.QrScannerActivity
import com.onememu.app.isTvDevice
import com.onememu.app.data.AppLanguage
import com.onememu.app.data.AppTheme
import com.onememu.app.data.GamepadSkin
import com.onememu.app.data.Platform
import com.onememu.app.data.RetroArchShader
import com.onememu.app.data.Settings
import com.onememu.app.data.TvPairingManager
import com.onememu.app.view.TouchControllerView
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsActivity : ComponentActivity() {
    private val themeState = mutableStateOf(AppTheme.ONEMEMU)
    private var currentSection by mutableStateOf(SettingsSection.HOME)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        syncLanguage(this)
        themeState.value = Settings.appTheme(this)
        setContent {
            OneMEmuTheme(themeState.value) {
                SettingsScreen(
                    theme = themeState.value,
                    onThemeChange = { newTheme ->
                        themeState.value = newTheme
                        Settings.setAppTheme(this@SettingsActivity, newTheme)
                    },
                    selectedSection = currentSection,
                    onSectionChange = { currentSection = it },
                    onBack = { goBack() }
                )
            }
        }
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    goBack()
                }
            }
        )
        CrashReportDialog.showStored(this)
    }

    private fun goBack() {
        if (currentSection == SettingsSection.HOME) {
            finish()
        } else {
            currentSection = SettingsSection.HOME
        }
    }

}

private enum class SettingsSection(val trLabel: String, val enLabel: String, val icon: ImageVector) {
    HOME("Ana sayfa", "Home", Icons.Filled.Home),
    DISPLAY("Görüntü", "Display", Icons.Filled.Tv),
    CONTROLS("Kontroller", "Controls", Icons.Filled.Gamepad),
    DEVICES("Bağlı cihazlar", "Connected devices", Icons.Filled.Bluetooth),
    LANGUAGE("Dil", "Language", Icons.Filled.Translate);
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScreen(
    theme: AppTheme,
    onThemeChange: (AppTheme) -> Unit,
    selectedSection: SettingsSection,
    onSectionChange: (SettingsSection) -> Unit,
    onBack: () -> Unit
) {

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(text("Ayarlar", "Settings"), fontWeight = FontWeight.Bold, fontSize = 22.sp)
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = text("Geri", "Back"))
                    }
                }
            )
        }
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val landscape = maxWidth > maxHeight
            SettingsSectionBody(
                section = selectedSection,
                theme = theme,
                onThemeChange = onThemeChange,
                onSectionChange = onSectionChange,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        horizontal = if (landscape) 20.dp else 16.dp,
                        vertical = 12.dp
                    )
            )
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
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(selected) {
        runCatching { focusRequester.requestFocus() }
    }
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
                    modifier = Modifier.fillMaxWidth(),
                    focusRequester = if (section == SettingsSection.entries.first()) focusRequester else null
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
                    modifier = Modifier.width(150.dp),
                    focusRequester = if (section == SettingsSection.entries.first()) focusRequester else null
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
    modifier: Modifier,
    focusRequester: FocusRequester? = null
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    Card(
        modifier = modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick),
        shape = shape,
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(
            if (focused) 2.dp else 1.dp,
            if (focused || selected) MaterialTheme.colorScheme.primary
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
                text(section.trLabel, section.enLabel),
                color = if (selected) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onSurface,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            )
        }
    }
}

@Composable
private fun SettingsHome(onSelect: (SettingsSection) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf(
            SettingsSection.DISPLAY,
            SettingsSection.CONTROLS,
            SettingsSection.DEVICES,
            SettingsSection.LANGUAGE
        ).forEach { section ->
            SettingsNavItem(
                section = section,
                selected = false,
                onClick = { onSelect(section) },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun SettingsSectionBody(
    section: SettingsSection,
    theme: AppTheme,
    onThemeChange: (AppTheme) -> Unit,
    onSectionChange: (SettingsSection) -> Unit,
    modifier: Modifier
) {
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        when (section) {
            SettingsSection.HOME -> SettingsHome(onSectionChange)
            SettingsSection.DISPLAY -> DisplaySettings()
            SettingsSection.CONTROLS -> ControlsSettings()
            SettingsSection.DEVICES -> ExternalDevicesSettings()
            SettingsSection.LANGUAGE -> LanguageSettings()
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
        SettingsCard(text("Genel", "General")) {
            SwitchRow(
                title = text("Oyun sesi", "Game audio"),
                subtitle = text("Sistemin ses çıkışı", "System audio output"),
                checked = audio,
                onChange = {
                    audio = it
                    Settings.setAudioEnabled(context, it)
                }
            )
            SwitchRow(
                title = text("Yumuşatma", "Smoothing"),
                subtitle = text("Kapalı: keskin piksel görünümü (önerilen)", "Off: sharp pixel look (recommended)"),
                checked = smooth,
                onChange = {
                    smooth = it
                    Settings.setBilinear(context, it)
                }
            )
        }
        SettingsCard(text("Kare atlama", "Frame skip")) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0 to text("Kapalı", "Off"), 1 to "1", 2 to "2", 3 to "3").forEach { (value, label) ->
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
                text("Zayıf cihazlarda daha akıcı görünüm için bazı kareleri göstermez.", "On weaker devices, some frames may be skipped for smoother playback."),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp
            )
        }
        SettingsCard(text("OneMEmu shaderları", "OneMEmu shaders")) {
            Text(
                text("Kendi yazdığımız GLSL efektleri: CRT eğriliği, ışık, scanline, mask ve vignette.", "Our own GLSL effects: CRT curvature, glow, scanlines, mask and vignette."),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RetroArchShader.entries.chunked(2).forEach { presets ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        presets.forEach { preset ->
                            SettingsChip(
                                label = text(preset.trLabel, preset.enLabel),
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
    val tvVariant = BuildConfig.FLAVOR == "tv"
    var haptics by remember { mutableStateOf(Settings.haptics(context)) }
    var skinSelection by remember { mutableStateOf(Settings.gamepadSkinId(context)) }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (!tvVariant) {
            SettingsCard(text("Dokunma", "Touch")) {
                SwitchRow(
                    title = text("Dokunma titreşimi", "Touch vibration"),
                    subtitle = text("Düğmelere basınca titrer", "Vibrates when buttons are pressed"),
                    checked = haptics,
                    onChange = {
                        haptics = it
                        Settings.setHaptics(context, it)
                    }
                )
            }
        }
        SettingsCard(text("Kontrol skini", "Control skin")) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                (if (tvVariant) listOf(GamepadSkin.NONE) else GamepadSkin.entries.filterNot { it == GamepadSkin.NEON }).chunked(2).forEach { skins ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        skins.forEach { skin ->
                            SettingsChip(
                                label = text(skin.trLabel, skin.enLabel),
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
                if (tvVariant) {
                    text("TV sürümünde yalnızca skin olmadan oynanır.", "TV version plays without a control skin.")
                } else {
                    text("Konsol tasarımlı, klasik veya skin olmadan oynayabilirsin.", "Play with a console design, classic, or no skin.")
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun LanguageSettings() {
    val context = LocalContext.current
    var language by remember { mutableStateOf(Settings.language(context)) }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SettingsCard(text("Dil", "Language")) {
            Text(
                text("Arayüz dilini seç.", "Choose the interface language."),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppLanguage.entries.forEach { option ->
                    SettingsChip(
                        label = option.label,
                        selected = language == option,
                        onClick = {
                            language = option
                            setLanguage(context, option)
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            Text(
                text("Değişiklikler hemen uygulanır.", "Changes apply immediately."),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun ExternalDevicesSettings() {
    val context = LocalContext.current
    val tvVariant = BuildConfig.FLAVOR == "tv"
    var bluetoothDevices by remember { mutableStateOf(bondedBluetoothDevices(context)) }
    var usbDevices by remember { mutableStateOf(usbDeviceNames(context)) }
    val scope = rememberCoroutineScope()
    var pairedInfo by remember { mutableStateOf(TvPairingManager.connectedInfo) }
    var pairedPlatform by remember { mutableStateOf(TvPairingManager.remotePlatform) }
    var hostingInfo by remember { mutableStateOf(TvPairingManager.currentServerInfo()) }
    var pairingMessage by remember { mutableStateOf<String?>(null) }
    val bluetoothPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) bluetoothDevices = bondedBluetoothDevices(context)
    }
    val qrLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val payload = result.data?.getStringExtra(QrScannerActivity.EXTRA_QR_PAYLOAD)
        if (result.resultCode == Activity.RESULT_OK && payload != null) {
            scope.launch {
                val info = withContext(Dispatchers.IO) { TvPairingManager.parsePayload(payload) }
                if (info == null) {
                    pairingMessage = text("Geçersiz TV QR kodu", "Invalid TV QR code")
                    return@launch
                }
                val connected = withContext(Dispatchers.IO) { TvPairingManager.connect(info) }
                pairedInfo = if (connected) info else null
                pairingMessage = if (connected) {
                    text("TV’ye bağlanıldı. Klasik gamepad hazır.", "Connected to TV. Classic gamepad is ready.")
                } else {
                    text("TV’ye bağlanılamadı.", "Could not connect to TV.")
                }
            }
        }
    }
    DisposableEffect(Unit) {
        TvPairingManager.platformListener = { platform ->
            scope.launch { pairedPlatform = platform }
        }
        pairedPlatform = TvPairingManager.remotePlatform
        onDispose { TvPairingManager.platformListener = null }
    }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            text("Bağlı cihazlar", "Connected devices"),
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text(
                "Gamepad, Bluetooth, USB ve TV QR eşleştirme durumları.",
                "Gamepad, Bluetooth, USB and TV QR pairing status."
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 13.sp
        )
        if (isTvDevice(context) || tvVariant) {
            SettingsCard(
                if (tvVariant) text("TV QR kodu", "TV QR code") else text("TV eşleştir", "Pair TV")
            ) {
                Text(
                    text("Telefon, bu TV’nin QR kodunu tarayarak klasik oyun kolu olabilir.", "Your phone can scan this TV’s QR code to become a classic gamepad."),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp
                )
                Text(
                    text(
                        if (hostingInfo != null) "QR kodu gösteriliyor." else "QR kod göster butonuyla eşleştirmeyi başlat.",
                        if (hostingInfo != null) "QR code is visible." else "Start pairing with Show QR code."
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 13.sp
                )
                Button(onClick = {
                    scope.launch {
                        if (TvPairingManager.isServerRunning()) {
                            withContext(Dispatchers.IO) { TvPairingManager.stopServer() }
                            hostingInfo = null
                            pairingMessage = text("Eşleştirme durduruldu", "Pairing stopped")
                        } else {
                            try {
                                hostingInfo = withContext(Dispatchers.IO) { TvPairingManager.startServer() }
                                pairingMessage = text("TV QR kodu hazır", "TV QR code is ready")
                            } catch (error: Exception) {
                                pairingMessage = error.message ?: text("Eşleştirme başlatılamadı", "Could not start pairing")
                            }
                        }
                    }
                }) {
                    Text(
                        when {
                            tvVariant && hostingInfo != null -> text("QR kodunu gizle", "Hide QR code")
                            tvVariant -> text("QR kod göster", "Show QR code")
                            hostingInfo != null -> text("Eşleştirmeyi durdur", "Stop pairing")
                            else -> text("TV eşleştir", "Pair TV")
                        }
                    )
                }
                hostingInfo?.let { info ->
                    QrCodeImage(info.payload())
                    Text(
                        text("Telefonda Bağlı cihazlar > TV QR kodu tara seçeneğini kullan.", "On your phone, open Connected devices > Scan TV QR code."),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp
                    )
                }
                pairingMessage?.let {
                    Text(it, color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp)
                }
            }
        } else {
            SettingsCard(text("TV oyun kolu", "TV gamepad")) {
                Text(
                    text("TV’nin QR kodunu tarayarak telefonu klasik oyun koluna çevir.", "Scan the TV’s QR code to turn this phone into a classic gamepad."),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp
                )
                Button(onClick = {
                    qrLauncher.launch(Intent(context, QrScannerActivity::class.java))
                }) {
                    Text(text("TV QR kodu tara", "Scan TV QR code"))
                }
                pairingMessage?.let {
                    Text(it, color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp)
                }
                pairedInfo?.let { info ->
                    Text(
                        text(
                            "Klasik gamepad bağlı: ${info.host} • ${pairedPlatform?.label ?: Platform.NES.label}",
                            "Classic gamepad connected: ${info.host} • ${pairedPlatform?.label ?: Platform.NES.label}"
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 13.sp
                    )
                    AndroidView(
                        factory = { ctx ->
                            TouchControllerView(ctx).apply {
                                skin = GamepadSkin.CLASSIC
                                platform = pairedPlatform ?: Platform.NES
                                hapticsEnabled = false
                                onMaskChange = { mask -> TvPairingManager.sendMask(mask) }
                            }
                        },
                        update = { view ->
                            view.platform = pairedPlatform ?: Platform.NES
                        },
                        modifier = Modifier.fillMaxWidth().height(420.dp),
                        onReset = {
                            it.onMaskChange = null
                            TvPairingManager.sendMask(0)
                        }
                    )
                }
            }
        }
        SettingsCard(text("Bluetooth gamepad", "Bluetooth gamepad")) {
            Text(
                text("Bluetooth gamepad'i eşleştirmek için sistemin Bluetooth ayarlarını açabilirsin.", "You can open system Bluetooth settings to pair a Bluetooth gamepad."),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        context.startActivity(Intent(AndroidSettings.ACTION_BLUETOOTH_SETTINGS))
                    }
                ) {
                    Text(text("Bluetooth ayarları", "Bluetooth settings"))
                }
                Button(
                    onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
                        ) {
                            bluetoothPermission.launch(Manifest.permission.BLUETOOTH_CONNECT)
                        } else {
                            bluetoothDevices = bondedBluetoothDevices(context)
                        }
                    }
                ) {
                    Text(text("Cihazları listele", "List devices"))
                }
            }
            if (bluetoothDevices.isNotEmpty()) {
                Text(
                    text("Eşleştirilmiş: ${bluetoothDevices.joinToString(", ")}", "Paired: ${bluetoothDevices.joinToString(", ")}"),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 13.sp
                )
            } else {
                Text(
                    text("Eşleştirilmiş Bluetooth cihazı bulunamadı.", "No paired Bluetooth device found."),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp
                )
            }
        }
        SettingsCard(text("Kablolu gamepad", "Wired gamepad")) {
            Text(
                text("USB gamepad'i tak; algılanan cihazlar aşağıda listelenir.", "Connect a USB gamepad; detected devices are listed below."),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp
            )
            Button(onClick = { usbDevices = usbDeviceNames(context) }) {
                Text(text("Yenile", "Refresh"))
            }
            Text(
                if (usbDevices.isEmpty()) text("Bağlı USB cihazı bulunamadı.", "No connected USB device found.")
                else usbDevices.joinToString("\n"),
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 13.sp
            )
        }
    }
}

@Composable
private fun QrCodeImage(payload: String) {
    val bitmap = remember(payload) { createQrBitmap(payload) }
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = text("TV eşleştirme QR kodu", "TV pairing QR code"),
            modifier = Modifier
                .size(220.dp)
                .background(Color.White)
                .padding(8.dp)
        )
    }
}

private fun createQrBitmap(payload: String): Bitmap? {
    return try {
        val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, 512, 512)
        val pixels = IntArray(512 * 512) { index ->
            val x = index % 512
            val y = index / 512
            if (matrix[x, y]) AndroidColor.BLACK else AndroidColor.WHITE
        }
        Bitmap.createBitmap(pixels, 512, 512, Bitmap.Config.ARGB_8888)
    } catch (_: Exception) {
        null
    }
}

private fun bondedBluetoothDevices(context: Context): List<String> {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
    ) return emptyList()
    val manager = context.getSystemService(BluetoothManager::class.java) ?: return emptyList()
    val adapter = manager.adapter ?: return emptyList()
    return try {
        adapter.bondedDevices.mapNotNull { it.name ?: it.address }
    } catch (_: SecurityException) {
        emptyList()
    }
}

private fun usbDeviceNames(context: Context): List<String> {
    val manager = context.getSystemService(UsbManager::class.java) ?: return emptyList()
    return try {
        manager.deviceList.values.map { device ->
            val name = device.productName ?: "USB gamepad"
            "$name (${device.deviceName})"
        }
    } catch (_: Exception) {
        emptyList()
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
    var focused by remember { mutableStateOf(false) }
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        modifier = modifier
            .onFocusChanged { focused = it.isFocused }
            .then(
                if (focused) {
                    Modifier.border(
                        BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                        RoundedCornerShape(14.dp)
                    )
                } else {
                    Modifier
                }
            ),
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
    var focused by remember { mutableStateOf(false) }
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
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            modifier = Modifier
                .onFocusChanged { focused = it.isFocused }
                .then(
                    if (focused) {
                        Modifier.border(
                            BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                            RoundedCornerShape(14.dp)
                        )
                    } else {
                        Modifier
                    }
                )
        )
    }
}
