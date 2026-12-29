package ru.podl1z.fragment

import android.accessibilityservice.AccessibilityService
import android.app.*
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.service.quicksettings.*

class ClipTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            subtitle = if (ClipService.connected.value == null) "Разовый снимок" else "Выделить"
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) unlockAndRun(::runTile) else runTile()
    }

    private fun runTile() {
        val service = ClipService.connected.value
        if (service != null && Build.VERSION.SDK_INT >= 31 &&
            service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)) {
            service.capture(shade = true)
            return
        }
        val destination = if (service == null) SingleCaptureActivity::class.java else CollapseActivity::class.java
        val intent = Intent(this, destination).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else collapseLegacy(intent)
    }

    // Only the Intent overload exists on Android 11–13.
    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun collapseLegacy(intent: Intent) {
        check(Build.VERSION.SDK_INT < 34)
        startActivityAndCollapse(intent)
    }
}

class CollapseActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ClipService.connected.value?.capture(shade = true)
        finish()
    }
}
