/*
 * SPDX-FileCopyrightText: 2026 Reseam contributors <https://reseam.app>
 * SPDX-License-Identifier: Apache-2.0
 */

package org.microg.gms.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build.VERSION.SDK_INT
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.PendingIntentCompat
import androidx.core.content.getSystemService
import com.google.android.gms.BuildConfig
import com.google.android.gms.R
import org.json.JSONObject
import java.net.URL
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

private const val TAG = "GmsUpdateCheck"
private const val JOB_ID = 0x5e5e
private const val CHANNEL_ID = "updates"
private const val NOTIFICATION_ID = 1
private const val PREFS = "update_check"
private const val PREF_NOTIFIED_VERSION = "notified_version"
private const val TIMEOUT_MS = 30_000

// Matches release tags (0.3.18.252432-r1) and the version names built from them, which append
// build details such as -user, -hw or -dirty.
private val VERSION = Regex("""^(\d+)\.(\d+)\.(\d+)\.(\d+)(?:-r(\d+))?""")

private class Release(val version: String, val downloadUrl: String)

// Only the user and Huawei builds are released.
private val hasReleases = BuildConfig.FLAVOR_target in setOf("user", "huawei")

fun scheduleUpdateCheck(context: Context) {
    if (SDK_INT < 21 || !hasReleases) return
    val scheduler = context.getSystemService<JobScheduler>()!!
    if (scheduler.allPendingJobs.any { it.id == JOB_ID }) return
    scheduler.schedule(
        JobInfo.Builder(JOB_ID, ComponentName(context, UpdateCheckJobService::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(TimeUnit.DAYS.toMillis(1))
            .setPersisted(true)
            .apply { if (SDK_INT >= 26) setRequiresBatteryNotLow(true) }
            .build()
    )
}

private fun versionParts(version: String): List<Long>? =
    VERSION.find(version)?.groupValues?.drop(1)?.map { it.ifEmpty { "0" }.toLong() }

private fun isNewer(version: String, than: String): Boolean {
    val candidate = versionParts(version) ?: return false
    val current = versionParts(than) ?: return false
    return candidate.zip(current).firstOrNull { (a, b) -> a != b }?.let { (a, b) -> a > b } ?: false
}

private fun fetchLatestRelease(): Release? {
    val index = URL(BuildConfig.UPDATE_INDEX_URL).openConnection().run {
        connectTimeout = TIMEOUT_MS
        readTimeout = TIMEOUT_MS
        getInputStream().bufferedReader().use { it.readText() }
    }
    val releases = JSONObject(index).getJSONArray("releases")
    val release = (0 until releases.length()).map { releases.getJSONObject(it) }.firstOrNull { !it.optBoolean("prerelease") } ?: return null
    return Release(release.getString("version"), release.getString("download_url"))
}

private fun Context.notifyUpdate(release: Release) {
    val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    if (prefs.getString(PREF_NOTIFIED_VERSION, null) == release.version) return
    val notifications = NotificationManagerCompat.from(this)
    if (!notifications.areNotificationsEnabled()) return
    if (SDK_INT >= 26) {
        getSystemService<NotificationManager>()!!.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.update_notification_channel), NotificationManager.IMPORTANCE_DEFAULT)
        )
    }
    val download = Intent(Intent.ACTION_VIEW, Uri.parse(release.downloadUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val notification = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_cloud_bell)
        .setContentTitle(getString(R.string.update_notification_title))
        .setContentText(getString(R.string.update_notification_text, release.version))
        .setContentIntent(PendingIntentCompat.getActivity(this, 0, download, PendingIntent.FLAG_UPDATE_CURRENT, false))
        .setAutoCancel(true)
        .build()
    notifications.notify(NOTIFICATION_ID, notification)
    prefs.edit().putString(PREF_NOTIFIED_VERSION, release.version).apply()
}

@RequiresApi(21)
class UpdateCheckJobService : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        if (!hasReleases) return false
        thread {
            val release = runCatching { fetchLatestRelease() }
                .onFailure { Log.w(TAG, "Update check failed", it) }
                .getOrNull()
            if (release != null && isNewer(release.version, BuildConfig.VERSION_NAME)) notifyUpdate(release)
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true
}

class UpdateCheckScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        scheduleUpdateCheck(context)
    }
}
