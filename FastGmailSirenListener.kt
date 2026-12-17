package com.stans.stanshield

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.TextUtils
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private var isDialogShowing = false

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) checkNextPermissions()
        else denyAndExitApp("Notification permission is required for alerts!")
    }

    private val alertReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val payload = intent?.getStringExtra("alert_json") ?: return
            val escaped = JSONObject.quote(payload)
            webView.post {
                webView.evaluateJavascript("window.onNativeBankAlert && window.onNativeBankAlert($escaped);", null)
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        webView = findViewById(R.id.surakshaWebView)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                syncPermissionsToWeb()
            }
        }
        webView.addJavascriptInterface(AndroidBridge(), "AndroidBridge")
        webView.loadUrl("file:///android_asset/index.html")

        ContextCompat.registerReceiver(
            this,
            alertReceiver,
            IntentFilter("com.stans.stanshield.NEW_BANK_ALERT"),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        checkNextPermissions()
    }

    override fun onResume() {
        super.onResume()
        checkNextPermissions()
        syncPermissionsToWeb()
    }

    override fun onDestroy() {
        super.onDestroy()
        try { unregisterReceiver(alertReceiver) } catch (_: Exception) {}
    }

    private fun syncPermissionsToWeb() {
        val statusJson = JSONObject().apply {
            put("notif", hasPostNotifPermission())
            put("listener", isNotificationListenerEnabled())
            put("alarm", hasExactAlarmPermission())
            put("battery", isBatteryUnrestricted())
        }.toString()
        val quoted = JSONObject.quote(statusJson)
        webView.post {
            webView.evaluateJavascript("window.onNativePermissionSync && window.onNativePermissionSync($quoted);", null)
        }
    }

    private fun hasPostNotifPermission(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true

    private fun hasExactAlarmPermission(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(Context.ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms()
        } else true

    private fun isBatteryUnrestricted(): Boolean =
        (getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(packageName)

    private fun checkNextPermissions() {
        if (isDialogShowing) return

        if (!hasPostNotifPermission() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }

        if (!isNotificationListenerEnabled()) {
            showMandatoryDialog(
                "Bank & UPI Alert Reader Permission",
                "Allow Notification Access to ring the 3-second 🚨 siren on Gmail, PhonePe, GPay and Paytm debits."
            ) { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            return
        }

        if (!hasExactAlarmPermission() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            showMandatoryDialog(
                "Exact Cut Alarm Permission",
                "Allow Alarm permission to trigger exact alerts before scheduled cuts."
            ) {
                startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                    data = Uri.parse("package:$packageName")
                })
            }
            return
        }

        if (!isBatteryUnrestricted()) {
            showMandatoryDialog(
                "Background Suraksha (0.2s Speed)",
                "Allow Battery Optimization exemption for instant alerts even when screen is locked."
            ) {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:$packageName")
                })
            }
            return
        }

        syncPermissionsToWeb()
    }

    private fun showMandatoryDialog(title: String, message: String, onAllow: () -> Unit) {
        isDialogShowing = true
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setCancelable(false)
            .setPositiveButton("Allow") { _, _ ->
                isDialogShowing = false
                onAllow()
            }
            .setNegativeButton("Deny") { _, _ ->
                isDialogShowing = false
                denyAndExitApp("STANSHIELD cannot work without required permissions.")
            }
            .show()
    }

    private fun isNotificationListenerEnabled(): Boolean {
        val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
        if (!TextUtils.isEmpty(flat)) {
            for (name in flat.split(":")) {
                val cn = ComponentName.unflattenFromString(name)
                if (cn != null && TextUtils.equals(packageName, cn.packageName)) return true
            }
        }
        return false
    }

    private fun denyAndExitApp(reason: String) {
        Toast.makeText(this, reason, Toast.LENGTH_LONG).show()
        finishAffinity()
    }

    inner class AndroidBridge {
        @JavascriptInterface
        fun updateLimits(upiLimit: Double, nonUpiLimit: Double) {
            getSharedPreferences("suraksha_prefs", Context.MODE_PRIVATE).edit()
                .putFloat("upi_limit", upiLimit.toFloat())
                .putFloat("non_upi_limit", nonUpiLimit.toFloat())
                .apply()
        }

        @JavascriptInterface
        fun updateSoundPrefs(sirenId: String, upiId: String, hardEnabled: Boolean, softEnabled: Boolean) {
            getSharedPreferences("suraksha_prefs", Context.MODE_PRIVATE).edit()
                .putString("siren_sound", sirenId)
                .putString("upi_sound", upiId)
                .putBoolean("hard_siren_enabled", hardEnabled)
                .putBoolean("soft_chime_enabled", softEnabled)
                .apply()
        }

        @JavascriptInterface
        fun saveFamilyMember(slotId: String, name: String, mobile: String, gmail: String, last4: String) {
            FamilyProfileManager.saveMember(
                this@MainActivity,
                FamilyMember(slotId, name, mobile, gmail, last4)
            )
        }

        @JavascriptInterface
        fun requestPermissionsCheck() {
            runOnUiThread { checkNextPermissions() }
        }
    }
}