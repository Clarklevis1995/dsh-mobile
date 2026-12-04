package com.clarklevis.dsh.android.update

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.clarklevis.dsh.android.MainActivity
import com.clarklevis.dsh.android.R
import com.clarklevis.dsh.android.localization.appText
import com.clarklevis.dsh.android.ui.AppearanceSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal sealed interface UpdateDownloadStatus {
    data object Idle : UpdateDownloadStatus
    data class Running(val release: AndroidRelease, val progress: UpdateTransferProgress) : UpdateDownloadStatus
    data class Paused(val release: AndroidRelease, val error: String? = null) : UpdateDownloadStatus
    data class Ready(val apk: DownloadedApk) : UpdateDownloadStatus
}

class AppUpdateDownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val notifications get() = getSystemService(NotificationManager::class.java)
    private var transfer: Job? = null

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppearanceSettings.localizedContext(newBase))
    }

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= 26) {
            notifications.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, appText("下载更新"), NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_PAUSE) {
            pause()
            if (transfer == null) stopSelf()
            return START_NOT_STICKY
        }
        if (transfer != null) return START_NOT_STICKY
        val state = mutableStatus.value as? UpdateDownloadStatus.Running
        if (state == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(state), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } catch (_: RuntimeException) {
            mutableStatus.value = UpdateDownloadStatus.Paused(state.release, appText("无法启动后台下载，请重试"))
            stopSelf()
            return START_NOT_STICKY
        }
        val job = scope.launch(start = CoroutineStart.LAZY) {
            var pendingApk: DownloadedApk? = null
            try {
                withContext(Dispatchers.IO) {
                    pendingApk = AppUpdateTransfer(this@AppUpdateDownloadService).download(state.release) { progress ->
                        withContext(Dispatchers.Main.immediate) {
                            publish(UpdateDownloadStatus.Running(state.release, progress))
                        }
                    }
                }
                publish(UpdateDownloadStatus.Ready(checkNotNull(pendingApk)))
                pendingApk = null
            } catch (_: CancellationException) {
                publish(UpdateDownloadStatus.Paused(state.release))
            } catch (error: Exception) {
                publish(UpdateDownloadStatus.Paused(state.release, error.message ?: appText("下载失败，请检查网络后重试")))
            } finally {
                pendingApk?.lease?.close()
                activeJob = null
                transfer = null
                stopForeground(STOP_FOREGROUND_DETACH)
                stopSelf()
            }
        }
        transfer = job
        activeJob = job
        job.start()
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        transfer?.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun publish(state: UpdateDownloadStatus) {
        mutableStatus.value = state
        runCatching { notifications.notify(NOTIFICATION_ID, notification(state)) }
    }

    private fun notification(state: UpdateDownloadStatus): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).setAction(ACTION_OPEN),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.dsh_orca_mark)
            .setContentTitle(appText("下载更新"))
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setOngoing(state is UpdateDownloadStatus.Running)
            .setAutoCancel(state !is UpdateDownloadStatus.Running)
        when (state) {
            is UpdateDownloadStatus.Running -> {
                val pause = PendingIntent.getService(
                    this, 0, Intent(this, AppUpdateDownloadService::class.java).setAction(ACTION_PAUSE),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                builder.setContentText(state.progress.detail.substringBefore('\n'))
                    .setProgress(100, state.progress.percent ?: 0, state.progress.percent == null)
                    .addAction(0, appText("暂停"), pause)
            }
            is UpdateDownloadStatus.Paused -> builder.setContentText(
                appText(if (state.error == null) "下载已暂停" else "下载失败，请检查网络后重试")
            )
            is UpdateDownloadStatus.Ready -> builder.setContentText(appText("安装包已下载"))
            UpdateDownloadStatus.Idle -> Unit
        }
        return builder.build()
    }

    companion object {
        private const val CHANNEL_ID = "app-update-download"
        private const val NOTIFICATION_ID = 12_002
        private const val ACTION_PAUSE = "com.clarklevis.dsh.android.action.PAUSE_APP_UPDATE"
        private const val ACTION_OPEN = "com.clarklevis.dsh.android.action.OPEN_APP_UPDATE"
        private var activeJob: Job? = null
        private val mutableStatus = MutableStateFlow<UpdateDownloadStatus>(UpdateDownloadStatus.Idle)
        internal val status = mutableStatus.asStateFlow()
        private val mutableOpenRequested = MutableStateFlow(false)
        internal val openRequested = mutableOpenRequested.asStateFlow()

        internal fun start(context: Context, release: AndroidRelease) {
            if (mutableStatus.value is UpdateDownloadStatus.Running || mutableStatus.value is UpdateDownloadStatus.Ready) return
            mutableStatus.value = UpdateDownloadStatus.Running(release, UpdateTransferProgress(appText("正在准备下载…")))
            try {
                ContextCompat.startForegroundService(context, Intent(context, AppUpdateDownloadService::class.java))
            } catch (_: RuntimeException) {
                mutableStatus.value = UpdateDownloadStatus.Paused(release, appText("无法启动后台下载，请重试"))
            }
        }

        internal fun pause() {
            activeJob?.cancel()
        }

        internal fun takeResult(context: Context): DownloadedApk? {
            val ready = mutableStatus.value as? UpdateDownloadStatus.Ready ?: return null
            mutableStatus.value = UpdateDownloadStatus.Idle
            context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
            if (ready.apk.file.isFile) return ready.apk
            ready.apk.lease.close()
            return null
        }

        internal fun openFromNotification(intent: Intent?) {
            if (intent?.action != ACTION_OPEN) return
            intent.action = null
            mutableOpenRequested.value = true
        }

        internal fun consumeOpenRequest(): Boolean = mutableOpenRequested.compareAndSet(expect = true, update = false)
    }
}
