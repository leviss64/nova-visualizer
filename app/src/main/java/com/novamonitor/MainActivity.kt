package com.novamonitor

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.core.content.ContextCompat
import com.novamonitor.data.SecurePrefs
import com.novamonitor.service.MonitorService
import com.novamonitor.ui.ImmersiveController
import com.novamonitor.ui.LocalImmersive
import com.novamonitor.ui.NovaApp
import com.novamonitor.util.LocaleHelper

class MainActivity : ComponentActivity() {

    private val immersive by lazy { ImmersiveController(this) }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.apply(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
        }

        setContent {
            CompositionLocalProvider(LocalImmersive provides immersive) {
                NovaApp()
            }
        }

        val prefs = SecurePrefs.get(this)
        if (prefs.getString("user", "")!!.isNotEmpty()) {
            startForegroundService(Intent(this, MonitorService::class.java))
        }
    }
}
