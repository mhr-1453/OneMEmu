package com.onememu.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.onememu.app.data.AppTheme
import com.onememu.app.data.GameEntry
import com.onememu.app.data.GameLibrary
import com.onememu.app.data.Platform
import com.onememu.app.ui.OneMEmuTheme
import com.onememu.app.ui.syncLanguage
import com.onememu.app.ui.text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class TvFileBrowserActivity : ComponentActivity() {

    private var hasAccess by mutableStateOf(false)
    private var currentDir by mutableStateOf<File?>(null)
    private var refreshKey by mutableStateOf(0)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        hasAccess = hasFileAccess()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        syncLanguage(this)
        setContent {
            OneMEmuTheme(AppTheme.ONEMEMU) {
                TvFileBrowserScreen(
                    hasAccess = hasAccess,
                    currentDir = currentDir,
                    refreshKey = refreshKey,
                    onRequestAccess = { requestFileAccess() },
                    onNavigate = { currentDir = it },
                    onImportFile = { file -> importFiles(listOf(file)) },
                    onScanFolder = { dir ->
                        val roms = dir.walkTopDown()
                            .filter { it.isFile && isRomFile(it) }
                            .toList()
                        importFiles(roms)
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        hasAccess = hasFileAccess()
        if (hasAccess && currentDir == null) {
            currentDir = Environment.getExternalStorageDirectory() ?: filesDir
        }
    }

    private fun hasFileAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun requestFileAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val intent = try {
                Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            } catch (_: Exception) {
                Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
            }
            try {
                startActivity(intent)
            } catch (_: Exception) {
                Toast.makeText(
                    this,
                    text("Dosya erişimi ayarları açılamadı", "Could not open file access settings"),
                    Toast.LENGTH_SHORT
                ).show()
            }
        } else {
            permissionLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    private fun importFiles(files: List<File>) {
        if (files.isEmpty()) {
            Toast.makeText(
                this,
                text("Bu klasörde ROM bulunamadı", "No ROM files found in this folder"),
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        lifecycleScope.launch {
            val count = withContext(Dispatchers.IO) { files.count { importRomFile(it) } }
            refreshKey++
            Toast.makeText(
                this@TvFileBrowserActivity,
                text("$count oyun kütüphaneye eklendi", "$count games added to the library"),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun importRomFile(source: File): Boolean {
        val platform = Platform.fromExtension(source.extension.lowercase()) ?: return false
        val dest = File(filesDir, "roms/" + source.name).apply { parentFile?.mkdirs() }
        if (dest.exists()) return false
        try {
            source.inputStream().use { input ->
                dest.outputStream().use { output -> input.copyTo(output) }
            }
        } catch (_: Exception) {
            return false
        }
        val games = GameLibrary.load(this)
        games.add(GameEntry(dest.nameWithoutExtension, dest.absolutePath, platform))
        GameLibrary.save(this, games)
        return true
    }
}

private fun isRomFile(file: File): Boolean =
    Platform.fromExtension(file.extension.lowercase()) != null

private fun listDir(dir: File): List<File> = try {
    dir.listFiles()
        ?.filter { !it.name.startsWith(".") && (it.isDirectory || isRomFile(it)) }
        ?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
        ?: emptyList()
} catch (_: Exception) {
    emptyList()
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TvFileBrowserScreen(
    hasAccess: Boolean,
    currentDir: File?,
    refreshKey: Int,
    onRequestAccess: () -> Unit,
    onNavigate: (File) -> Unit,
    onImportFile: (File) -> Unit,
    onScanFolder: (File) -> Unit
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(hasAccess, currentDir) {
        runCatching { focusRequester.requestFocus() }
    }
    if (!hasAccess || currentDir == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.padding(32.dp)
            ) {
                Text(
                    text("Dosya erişimi gerekli", "File access required"),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text(
                        "ROM dosyalarını seçebilmek için depolama alanına erişim ver.",
                        "Grant storage access to browse folders and import ROM files."
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 18.sp,
                    textAlign = TextAlign.Center
                )
                TvBrowserButton(
                    label = text("Dosya erişimine izin ver", "Grant file access"),
                    onClick = onRequestAccess,
                    focusRequester = focusRequester
                )
            }
        }
        return
    }
    val dir = currentDir
    BackHandler(enabled = dir.parentFile != null) {
        dir.parentFile?.let(onNavigate)
    }
    val entries = remember(dir, refreshKey) { listDir(dir) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp, vertical = 24.dp)
    ) {
        Text(
            text("Dosya yöneticisi", "File manager"),
            color = MaterialTheme.colorScheme.primary,
            fontSize = 30.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            dir.absolutePath,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 16.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text("Klasöre dokun: alt klasörleriyle tara", "Tap a folder to scan it and its subfolders"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp
        )
        Spacer(Modifier.height(16.dp))
        Row {
            TvBrowserButton(
                label = text("Bu klasörü tara", "Scan this folder"),
                onClick = { onScanFolder(dir) },
                focusRequester = focusRequester
            )
        }
        Spacer(Modifier.height(16.dp))
        LazyColumn(
            modifier = Modifier.fillMaxSize().focusRestorer(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (dir.parentFile != null) {
                item(key = "up") {
                    TvBrowserButton(
                        label = text(".. (üst klasör)", ".. (parent folder)"),
                        onClick = { onNavigate(dir.parentFile) }
                    )
                }
            }
            items(entries, key = { it.absolutePath }) { file ->
                TvBrowserButton(
                    label = if (file.isDirectory) file.name + "/" else file.name,
                    onClick = {
                        if (file.isDirectory) onScanFolder(file) else onImportFile(file)
                    }
                )
            }
        }
    }
}

@Composable
private fun TvBrowserButton(
    label: String,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .clip(shape)
            .background(
                if (focused) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surfaceVariant
            )
            .border(
                BorderStroke(
                    if (focused) 3.dp else 2.dp,
                    if (focused) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outlineVariant
                ),
                shape
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            color = if (focused) MaterialTheme.colorScheme.onPrimary
            else MaterialTheme.colorScheme.onSurface,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
