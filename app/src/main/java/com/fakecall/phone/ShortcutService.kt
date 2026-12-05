package com.fakecall.phone

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * Listens to the volume buttons (also while the screen is off) and starts the fake call
 * when the configured button was pressed the configured number of times.
 */
class ShortcutService : AccessibilityService() {

    private var count = 0
    private var last = 0L
    private val handler = Handler(Looper.getMainLooper())

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onKeyEvent(ev: KeyEvent): Boolean {
        val k = ev.keyCode
        if (k != KeyEvent.KEYCODE_VOLUME_DOWN && k != KeyEvent.KEYCODE_VOLUME_UP) return false

        val sp = getSharedPreferences("sc", MODE_PRIVATE)
        if (!sp.getBoolean("on", true)) return false

        val screenOff = !(getSystemService(POWER_SERVICE) as PowerManager).isInteractive
        if (sp.getBoolean("off", true) && !screenOff) return false

        val btn = sp.getString("btn", "down")
        val match = btn == "any" ||
            (btn == "down" && k == KeyEvent.KEYCODE_VOLUME_DOWN) ||
            (btn == "up" && k == KeyEvent.KEYCODE_VOLUME_UP)
        if (!match) return false

        if (ev.action == KeyEvent.ACTION_DOWN && ev.repeatCount == 0) {
            val now = SystemClock.uptimeMillis()
            count = if (now - last <= 800) count + 1 else 1
            last = now
            if (count >= sp.getInt("cnt", 2)) {
                count = 0
                val delayMs = (sp.getFloat("delay", 1f) * 1000).toLong()
                handler.removeCallbacksAndMessages(null)
                handler.postDelayed({ launchCall() }, delayMs)
            }
        }
        // While the screen is off, swallow the key so the volume does not change.
        return screenOff
    }

    @Suppress("DEPRECATION")
    private fun launchCall() {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        val wl = pm.newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
            "phone:wake"
        )
        wl.acquire(5000)

        val i = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("fake_call", true)
        try { startActivity(i) } catch (e: Exception) { }

        // Fallback: full-screen notification, like a real incoming call.
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel("call", "Incoming call", NotificationManager.IMPORTANCE_HIGH)
        )
        val pi = PendingIntent.getActivity(
            this, 1, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, "call")
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle("Incoming call")
            .setCategory(Notification.CATEGORY_CALL)
            .setFullScreenIntent(pi, true)
            .setAutoCancel(true)
            .build()
        nm.notify(1, n)
    }
}
