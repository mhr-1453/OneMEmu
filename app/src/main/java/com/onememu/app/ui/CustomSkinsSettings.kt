package com.onememu.app.ui

import android.content.ClipData
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.onememu.app.data.CustomSkinMetadata
import com.onememu.app.data.CustomSkinStore
import com.onememu.app.data.GamepadSkin
import com.onememu.app.data.Platform
import com.onememu.app.data.Settings
import com.onememu.app.data.SkinAspectRatio
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun CustomSkinsSection(
    selectedId: String,
    onSelect: (String) -> Unit
) {
    val context = LocalContext.current
    val store = remember { CustomSkinStore(context) }
    val scope = rememberCoroutineScope()
    var skins by remember { mutableStateOf(emptyList<CustomSkinMetadata>()) }
    var message by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    var createPlatform by remember { mutableStateOf<Platform?>(null) }
    var createRatio by remember { mutableStateOf(SkinAspectRatio.PORTRAIT_9_16) }

    LaunchedEffect(Unit) {
        skins = withContext(Dispatchers.IO) { store.list() }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching { store.importPackage(uri) }
                }
                skins = withContext(Dispatchers.IO) { store.list() }
                message = result.fold(
                    { skin -> "Skin içe aktarıldı: ${skin.name}" },
                    { error -> "İçe aktarma başarısız: ${error.message ?: "Bilinmeyen hata"}" }
                )
            }
        }
    }

    val createLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching { store.createFromImage(uri, createPlatform, createRatio) }
                }
                skins = withContext(Dispatchers.IO) { store.list() }
                result.fold(
                    { skin ->
                        onSelect(Settings.CUSTOM_SKIN_PREFIX + skin.id)
                        creating = false
                        message = "Skin oluşturuldu: ${skin.name}"
                    },
                    { error ->
                        message = "Skin oluşturulamadı: ${error.message ?: "Bilinmeyen hata"}"
                    }
                )
            }
        }
    }

    val shareSkin: (CustomSkinMetadata) -> Unit = { skin ->
        scope.launch {
            try {
                val file = withContext(Dispatchers.IO) { store.exportPackage(skin.id) }
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file
                )
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/octet-stream"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, skin.name)
                    clipData = ClipData.newUri(context.contentResolver, skin.name, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val chooser = Intent.createChooser(intent, "Skin paylaş")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                context.startActivity(chooser)
                message = "Skin paketi hazırlandı"
            } catch (error: Exception) {
                message = "Paylaşım başarısız: ${error.message ?: "Bilinmeyen hata"}"
            }
        }
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(top = 16.dp)
    ) {
        Text(
            "Özel kaplama skinleri",
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            "Rehberli yol: konsol ve ekran oranı seç, sonra gallery’den PNG, WebP veya JPEG seç. Görsel seçilen orana göre kırpılır ve paket otomatik oluşur. ZIP/JSON gerekmez. Şeffaf PNG önerilir.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp
        )
        Button(onClick = { creating = !creating }) {
            Text(if (creating) "Oluşturmayı kapat" else "Özel skin oluştur")
        }
        if (creating) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("1. Konsol seç", fontWeight = FontWeight.SemiBold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf<Platform?>(null) + Platform.entries) { platform ->
                        FilterChip(
                            shape = RoundedCornerShape(20.dp),
                            selected = createPlatform == platform,
                            onClick = { createPlatform = platform },
                            label = { Text(platform?.label ?: "Tümü") }
                        )
                    }
                }
                Text("2. Ekran oranı seç", fontWeight = FontWeight.SemiBold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SkinAspectRatio.entries) { ratio ->
                        FilterChip(
                            shape = RoundedCornerShape(20.dp),
                            selected = createRatio == ratio,
                            onClick = { createRatio = ratio },
                            label = { Text(ratio.label) }
                        )
                    }
                }
                Text(
                    "Seçilen konsolun base kaplaması ve dokunma bölgeleri kullanılır. Tümü seçilirse overlay her konsolda uygulanır. Ayrı şablon adımı yok; konsol seçimi base şablonunu otomatik seçer.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp
                )
                Button(onClick = { createLauncher.launch(arrayOf("image/*")) }) {
                    Text("3. Görsel seç ve skin oluştur")
                }
            }
        }
        Button(
            onClick = {
                importLauncher.launch(
                    arrayOf(
                        "application/zip",
                        "application/x-zip-compressed",
                        "application/octet-stream",
                        "text/plain"
                    )
                )
            }
        ) {
            Text("ZIP skin içe aktar")
        }
        if (skins.isEmpty()) {
            Text(
                "Henüz özel skin yok. Özel skin oluştur veya ZIP paketi içe aktar.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp
            )
        }
        skins.forEach { skin ->
            val customId = Settings.CUSTOM_SKIN_PREFIX + skin.id
            val selected = selectedId == customId
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(12.dp)
                ) {
                    Text(skin.name, fontWeight = FontWeight.SemiBold)
                    if (skin.author.isNotBlank()) {
                        Text(
                            skin.author,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp
                        )
                    }
                    skin.platform?.let { platform ->
                        Text(
                            "Konsol: ${platform.label}",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            shape = RoundedCornerShape(20.dp),
                            selected = selected,
                            onClick = { onSelect(customId) },
                            label = { Text(if (selected) "Seçili" else "Kullan") }
                        )
                        TextButton(onClick = { shareSkin(skin) }) {
                            Text("Paylaş")
                        }
                        TextButton(
                            onClick = {
                                scope.launch {
                                    withContext(Dispatchers.IO) { store.deletePackage(skin.id) }
                                    skins = withContext(Dispatchers.IO) { store.list() }
                                    if (selected) onSelect(GamepadSkin.ONEMEMU.id)
                                    message = "Skin silindi"
                                }
                            }
                        ) {
                            Text("Sil")
                        }
                    }
                }
            }
        }
        message?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp
            )
        }
    }
}
