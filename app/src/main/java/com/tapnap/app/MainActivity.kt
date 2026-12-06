package com.tapnap.app

import android.Manifest
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Everything the screen needs to know about the outside world, refreshed on resume. */
data class AppStatus(
    val serviceOn: Boolean = false,
    val serviceStopped: Boolean = false,
    val conflict: Boolean = false,
    val homeChecked: Boolean = false,
    val lockScreenChecked: Boolean = false,
    val drawerChecked: Boolean = false,
    val checksDismissed: Boolean = false,
)

class MainActivity : ComponentActivity() {

    private var status by mutableStateOf(AppStatus())

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Watchdog.schedule(this)
        setContent {
            TapNapTheme {
                TapNapScreen(
                    status = status,
                    onOpenAccessibility = {
                        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    },
                    onAddTile = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        { addTile() }
                    } else {
                        null
                    },
                    onLockNow = { TapNapService.lockOrPrompt(this) },
                    onRemindChanged = { on -> if (on) askForNotifications() },
                    onDismissChecks = {
                        QuickChecks.dismiss(this)
                        refreshStatus()
                    },
                )
            }
        }
        if (Prefs.remind(this)) askForNotifications()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        Watchdog.check(this)
    }

    private fun refreshStatus() {
        val on = AccessibilityStatus.isTapNapEnabled(this)
        status = AppStatus(
            serviceOn = on,
            serviceStopped = on && Watchdog.state(this) == Watchdog.State.STOPPED,
            conflict = AccessibilityStatus.hasConflict(this),
            homeChecked = QuickChecks.isDone(this, QuickChecks.Item.HOME),
            lockScreenChecked = QuickChecks.isDone(this, QuickChecks.Item.LOCK_SCREEN),
            drawerChecked = QuickChecks.isDone(this, QuickChecks.Item.DRAWER),
            checksDismissed = QuickChecks.isDismissed(this),
        )
    }

    private fun askForNotifications() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) return
        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun addTile() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        getSystemService(StatusBarManager::class.java).requestAddTileService(
            ComponentName(this, TapNapTile::class.java),
            getString(R.string.tile_label),
            Icon.createWithResource(this, R.drawable.ic_tile_lock),
            mainExecutor,
        ) { }
    }
}
