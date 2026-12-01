/*
 * SPDX-FileCopyrightText: 2026 Reseam contributors <https://reseam.app>
 * SPDX-License-Identifier: Apache-2.0
 */

package org.microg.gms.ui

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build.VERSION.SDK_INT
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.PendingIntentCompat
import androidx.core.content.getSystemService
import com.google.android.gms.R

private const val CHANNEL_ID = "battery_optimizations"
private const val NOTIFICATION_ID = 1

// Android opens the one-tap exemption dialog only for the caller's own package, so client apps ask
// here. The result code tells an ordered broadcast's sender whether the user was asked.
class BatteryOptimizationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        resultCode = if (context.requestBatteryOptimizationExemption()) Activity.RESULT_OK else Activity.RESULT_CANCELED
    }
}

private fun Context.requestBatteryOptimizationExemption(): Boolean {
    if (SDK_INT < 23 || getSystemService<PowerManager>()!!.isIgnoringBatteryOptimizations(packageName)) return true
    val notifications = NotificationManagerCompat.from(this)
    if (!notifications.areNotificationsEnabled()) return false
    if (SDK_INT >= 26) {
        getSystemService<NotificationManager>()!!.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.service_name_mcs), NotificationManager.IMPORTANCE_DEFAULT)
        )
    }
    val request = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
    val notification = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_cloud_bell)
        .setContentTitle(getString(R.string.cond_gcm_bat_title))
        .setContentText(getString(R.string.cond_gcm_bat_summary))
        .setStyle(NotificationCompat.BigTextStyle().bigText(getString(R.string.cond_gcm_bat_summary)))
        .setContentIntent(PendingIntentCompat.getActivity(this, 0, request, PendingIntent.FLAG_UPDATE_CURRENT, false))
        .setOnlyAlertOnce(true)
        .setAutoCancel(true)
        .build()
    notifications.notify(NOTIFICATION_ID, notification)
    return true
}
