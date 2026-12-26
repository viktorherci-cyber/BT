package com.example.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.example.R
import com.example.data.ReportItem

/**
 * Provides subtle non-intrusive sound and vibration cues on new reports.
 * Push/banner report notifications are intentionally disabled per user request;
 * only the silent minimum-importance foreground service channel exists for Android OS stability.
 */
class AlertNotifier(
    private val context: Context,
    private val soundFx: SoundFxManager = SoundFxManager()
) {

    init {
        createChannels()
    }

    fun createChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return

            val serviceChannel = NotificationChannel(
                CHANNEL_SERVICE,
                context.getString(R.string.notification_channel_service),
                NotificationManager.IMPORTANCE_MIN
            ).apply {
                description = context.getString(R.string.notification_channel_service_desc)
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
                enableLights(false)
            }
            manager.createNotificationChannel(serviceChannel)
            // Remove legacy report popup channel if it was created earlier
            runCatching { manager.deleteNotificationChannel(CHANNEL_REPORTS) }
        }
    }

    fun notifyNewReport(report: ReportItem, playSound: Boolean, vibrate: Boolean) {
        if (playSound) {
            soundFx.playNewReport()
        }

        if (vibrate) {
            runCatching {
                val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    context.getSystemService(VibratorManager::class.java)?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator?.vibrate(VibrationEffect.createOneShot(90L, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator?.vibrate(90L)
                }
            }
        }
    }

    companion object {
        const val CHANNEL_SERVICE = "baran_overlay_service_silent"
        const val CHANNEL_REPORTS = "baran_reports_alerts"
        const val SERVICE_NOTIFICATION_ID = 4100
    }
}
