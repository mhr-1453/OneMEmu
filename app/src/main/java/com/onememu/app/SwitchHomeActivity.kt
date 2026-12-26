package com.onememu.app

import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings as AndroidSettings
import android.view.View
import android.view.WindowInsets
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.onememu.app.data.AppTheme
import com.onememu.app.data.GameEntry
import com.onememu.app.data.GameLibrary
import com.onememu.app.data.Settings
import com.onememu.app.data.ThumbnailStore
import com.onememu.app.switch.Glyph
import com.onememu.app.switch.HomeView
import com.onememu.app.switch.Launch
import com.onememu.app.switch.Metrics
import com.onememu.app.switch.Option
import com.onememu.app.switch.Palette
import com.onememu.app.switch.RoundButton
import com.onememu.app.switch.Sfx
import com.onememu.app.switch.Tile
import com.onememu.app.ui.SettingsActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

class SwitchHomeActivity : ComponentActivity() {
    private lateinit var home: HomeView
    private lateinit var sfx: Sfx
    private var initialFocus = false

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            lifecycleScope.launch(Dispatchers.IO) {
                GameLibrary.importFrom(this@SwitchHomeActivity, uri)
                withContext(Dispatchers.Main) { reload() }
            }
        }
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!::home.isInitialized) return
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            if (level >= 0) home.battery = level * 100 / scale
            home.charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            home.invalidate()
        }
    }

    private val connectivity by lazy { getSystemService(ConnectivityManager::class.java) }
    private val wifiCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = setWifi()
        override fun onLost(network: Network) = setWifi()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Settings.appTheme(this) != AppTheme.SWITCH) {
            openMain()
            return
        }
        sfx = Sfx()
        home = HomeView(
            context = this,
            pal = Palette.DARK,
            sfx = sfx,
            onLaunch = ::onLaunch,
            optionsFor = ::optionsFor,
            renderArt = ::renderArt,
        )
        home.userName = "User"
        home.userLaunch = Launch.Action(Intent(this, SettingsActivity::class.java))
        setContentView(home)
        CrashReportDialog.showStored(this)
        hideStatusBar()
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        runCatching { connectivity.registerDefaultNetworkCallback(wifiCallback) }
        runCatching { setWifi() }
        reload()
        home.requestFocus()
    }

    override fun onResume() {
        super.onResume()
        if (Settings.appTheme(this) != AppTheme.SWITCH) {
            openMain()
            return
        }
        if (::home.isInitialized) home.resume()
    }

    override fun onPause() {
        if (::home.isInitialized) home.pause()
        super.onPause()
    }

    override fun onDestroy() {
        if (::home.isInitialized) {
            runCatching { unregisterReceiver(batteryReceiver) }
            runCatching { connectivity.unregisterNetworkCallback(wifiCallback) }
            sfx.release()
        }
        super.onDestroy()
    }

    override fun onBackPressed() {
        if (::home.isInitialized && home.back()) return
        super.onBackPressed()
    }

    private fun openMain() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    @Suppress("DEPRECATION")
    private fun hideStatusBar() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.hide(WindowInsets.Type.statusBars())
        } else {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN
        }
    }

    private fun reload() {
        if (!::home.isInitialized) return
        val games = GameLibrary.load(this)
        val tiles = games.map { game ->
            Tile(
                id = game.path,
                title = game.title,
                launch = Launch.Game(game),
                game = game,
            )
        }
        val recent = tiles
            .filter { (it.game?.lastPlayed ?: 0L) > 0L }
            .sortedByDescending { it.game?.lastPlayed ?: 0L }
        val row = (recent + tiles.filter { it !in recent }).take(Metrics.ROW_APPS)
        home.setContent(row, tiles, buttons())
        if (!initialFocus) {
            home.focusButton("System Settings")
            initialFocus = true
        }
    }

    private fun buttons(): List<RoundButton> {
        val online = packageManager.getLaunchIntentForPackage(PLAY_GAMES)
        return listOfNotNull(
            online?.let {
                RoundButton("Online", Glyph.ONLINE, Launch.Action(it), solid = true)
            },
            RoundButton("News", Glyph.NEWS, Launch.Notifications),
            RoundButton(
                "Shop",
                Glyph.SHOP,
                Launch.Action(
                    Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MARKET)
                ),
            ),
            RoundButton(
                "Album",
                Glyph.ALBUM,
                Launch.Action(
                    Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY)
                ),
            ),
            RoundButton(
                "Controllers",
                Glyph.CONTROLLERS,
                Launch.Action(Intent(AndroidSettings.ACTION_BLUETOOTH_SETTINGS)),
            ),
            RoundButton(
                "System Settings",
                Glyph.SETTINGS,
                Launch.Action(Intent(this, SettingsActivity::class.java)),
            ),
            RoundButton("Sleep Mode", Glyph.POWER, Launch.Power),
        )
    }

    private fun onLaunch(launch: Launch, tile: Tile?) {
        try {
            when (launch) {
                is Launch.Game -> launchGame(launch.game, restart = false)
                is Launch.Action -> startActivity(launch.intent)
                Launch.Notifications -> expandNotifications()
                Launch.Power -> home.showOptions("Power Options", powerOptions())
                Launch.AllSoftware -> Unit
            }
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "Bu işlem için uygun bir uygulama bulunamadı", Toast.LENGTH_SHORT).show()
        } catch (_: SecurityException) {
            Toast.makeText(this, "Bu işlem için izin gerekli", Toast.LENGTH_SHORT).show()
        }
    }

    private fun launchGame(game: GameEntry, restart: Boolean) {
        GameLibrary.markPlayed(this, game.path)
        startActivity(
            Intent(this, EmulatorActivity::class.java)
                .putExtra(EmulatorActivity.EXTRA_ROM_PATH, game.path)
                .putExtra(EmulatorActivity.EXTRA_RESTART, restart)
        )
        reload()
    }

    private fun optionsFor(tile: Tile): List<Option> {
        val game = tile.game ?: return emptyList()
        return listOf(
            Option("Continue") { launchGame(game, restart = false) },
            Option("Restart") { launchGame(game, restart = true) },
            Option(if (game.favorite) "Remove from Favorites" else "Add to Favorites") {
                GameLibrary.setFavorite(this, game.path, !game.favorite)
                reload()
            },
            Option("Pin to Home") { pinGame(this, game) },
            Option("Remove") {
                GameLibrary.remove(this, game)
                reload()
            },
        )
    }

    private fun powerOptions(): List<Option> = listOf(
        Option("Settings") { startActivity(Intent(this, SettingsActivity::class.java)) },
        Option("Add Game") { picker.launch(null) },
        Option("Interface Sounds: ${if (sfx.enabled) "On" else "Off"}") {
            sfx.enabled = !sfx.enabled
            if (sfx.enabled) sfx.play(Sfx.Kind.OPEN)
        },
        Option("Exit") { finishAffinity() },
    )

    private fun renderArt(tile: Tile, px: Int): Bitmap? {
        val game = tile.game ?: return null
        val bitmap = runBlocking { ThumbnailStore.load(this@SwitchHomeActivity, game) } ?: return null
        return if (bitmap.width == px && bitmap.height == px) {
            bitmap
        } else {
            Bitmap.createScaledBitmap(bitmap, px, px, true)
        }
    }

    private fun setWifi() {
        if (!::home.isInitialized) return
        val online = runCatching {
            val caps = connectivity.activeNetwork?.let { connectivity.getNetworkCapabilities(it) }
            caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        }.getOrDefault(false)
        home.post {
            home.wifi = online
            home.invalidate()
        }
    }

    private fun expandNotifications() {
        runCatching {
            val manager = getSystemService("statusbar")
            manager.javaClass.getMethod("expandNotificationsPanel").invoke(manager)
        }.onFailure {
            Toast.makeText(this, "Bildirimleri açmak için bildirim panelini kaydır", Toast.LENGTH_SHORT).show()
        }
    }

    private companion object {
        const val PLAY_GAMES = "com.google.android.play.games"
    }
}
