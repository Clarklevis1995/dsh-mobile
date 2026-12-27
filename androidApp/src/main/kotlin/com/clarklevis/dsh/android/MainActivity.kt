package com.clarklevis.dsh.android

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.clarklevis.dsh.android.ui.AppearanceSettings
import com.clarklevis.dsh.android.update.AppUpdateDownloadService

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppearanceSettings.localizedContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // 启动窗口已由 Starting 主题绘制，Activity 创建后切回常规主题。
        setTheme(R.style.Theme_DeepSeekHarness)
        super.onCreate(savedInstanceState)
        com.clarklevis.dsh.android.AppScreenOrientation.apply(this)
        consumeNotificationIntent(intent)
        if (savedInstanceState == null) (application as DshAndroidApplication).receiveShare(intent)
        enableEdgeToEdge()
        setContent {
            DeepSeekHarnessAndroidApp()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        (application as DshAndroidApplication).receiveShare(intent)
        consumeNotificationIntent(intent)
    }

    private fun consumeNotificationIntent(intent: Intent?) {
        AppUpdateDownloadService.openFromNotification(intent)
        (application as DshAndroidApplication).openNotificationSession(intent)
        intent?.removeExtra(EXTRA_NOTIFICATION_GATEWAY_ID)
        intent?.removeExtra(EXTRA_NOTIFICATION_SESSION_ID)
        intent?.removeExtra(EXTRA_NOTIFICATION_BOT)
        // 重建 Activity 时不重复打开同一链接。
        if (intent?.action == Intent.ACTION_VIEW) intent.data = null
    }
}
