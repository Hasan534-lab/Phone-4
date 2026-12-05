package com.fakecall.phone

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var web: WebView
    private var fileCb: ValueCallback<Array<Uri>>? = null
    private var ring: Ringtone? = null
    private var prox: PowerManager.WakeLock? = null
    private var pageReady = false
    private var pendingCall = false
    private var byShortcut = false
    private var lastFire = 0L

    private val pickFile =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            fileCb?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data))
            fileCb = null
        }
    private val askPerms =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = WebView(this)
        setContentView(web)

        val needed = mutableListOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) needed.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = needed.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) askPerms.launch(missing.toTypedArray())

        with(web.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
        }
        WebView.setWebContentsDebuggingEnabled(true)
        web.setBackgroundColor(0xFF000000.toInt())

        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                pageReady = true
                if (pendingCall) {
                    pendingCall = false
                    fireCall()
                }
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                runOnUiThread { request.grant(request.resources) }
            }

            override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                    Toast.makeText(this@MainActivity, "JS error: " + m.message(), Toast.LENGTH_LONG).show()
                }
                return true
            }

            override fun onShowFileChooser(
                w: WebView, cb: ValueCallback<Array<Uri>>, p: FileChooserParams
            ): Boolean {
                fileCb?.onReceiveValue(null)
                fileCb = cb
                return try {
                    pickFile.launch(p.createIntent())
                    true
                } catch (e: Exception) {
                    fileCb = null
                    false
                }
            }
        }
        web.addJavascriptInterface(Bridge(), "Android")
        val html = try {
            assets.open("index.html").bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: Exception) {
            null
        }
        if (html != null) {
            web.loadDataWithBaseURL(
                "https://appassets.androidx.net/assets/index.html", html,
                "text/html", "UTF-8", null
            )
        } else {
            web.loadData(
                "<body style='background:#000;color:#fff;font:18px sans-serif;padding:24px'>" +
                    "index.html is missing from app/src/main/assets/</body>",
                "text/html", "UTF-8"
            )
        }
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        if (i?.getBooleanExtra("fake_call", false) != true) return
        i.removeExtra("fake_call")
        val now = SystemClock.elapsedRealtime()
        if (now - lastFire < 3000) return   // ignore duplicate launches
        lastFire = now
        byShortcut = true
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        NotificationManagerCompat.from(this).cancel(1)
        if (pageReady) fireCall() else pendingCall = true
    }

    private fun fireCall() {
        web.evaluateJavascript("window.shortcutCall&&window.shortcutCall()", null)
    }

    private fun setProximity(on: Boolean) {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (on) {
            if (prox == null &&
                pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)
            ) {
                prox = pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "phone:prox")
                prox?.acquire(60 * 60 * 1000L)
            }
        } else {
            prox?.let { if (it.isHeld) it.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY) }
            prox = null
        }
    }

    private fun setCallAudio(on: Boolean) {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (on) {
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = false
        } else {
            am.mode = AudioManager.MODE_NORMAL
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = false
        }
    }

    inner class Bridge {
        @JavascriptInterface
        fun saveShortcut(on: Boolean, btn: String, count: Int, onlyOff: Boolean, delay: Double) {
            getSharedPreferences("sc", MODE_PRIVATE).edit()
                .putBoolean("on", on)
                .putString("btn", btn)
                .putInt("cnt", count)
                .putBoolean("off", onlyOff)
                .putFloat("delay", delay.toFloat())
                .apply()
        }

        @JavascriptInterface
        fun isServiceEnabled(): Boolean {
            val s = Settings.Secure.getString(
                contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            return s.contains(packageName) && s.contains("ShortcutService")
        }

        @JavascriptInterface
        fun openAccessibilitySettings() {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }

        @JavascriptInterface
        fun openBatterySettings() {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (e: Exception) {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            }
        }

        @JavascriptInterface
        fun ringStart() {
            runOnUiThread {
                ring?.stop()
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ring = RingtoneManager.getRingtone(this@MainActivity, uri)
                if (Build.VERSION.SDK_INT >= 28) ring?.isLooping = true
                ring?.play()
            }
        }

        @JavascriptInterface
        fun ringStop() {
            runOnUiThread {
                ring?.stop()
                ring = null
            }
        }

        @JavascriptInterface
        fun callState(active: Boolean) {
            runOnUiThread {
                setProximity(active)
                setCallAudio(active)
                if (!active && byShortcut) {
                    byShortcut = false
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    if (Build.VERSION.SDK_INT >= 27) {
                        setShowWhenLocked(false)
                        setTurnScreenOn(false)
                    }
                    moveTaskToBack(true)
                }
            }
        }

        @JavascriptInterface
        fun setSpeaker(on: Boolean) {
            runOnUiThread {
                val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = on
            }
        }
    }

    override fun onDestroy() {
        ring?.stop()
        setProximity(false)
        setCallAudio(false)
        web.destroy()
        super.onDestroy()
    }
}
