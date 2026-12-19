package dev.triplog.fleet

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.edit
import dev.triplog.MainActivity
import dev.triplog.R
import kotlinx.coroutines.*
import org.json.JSONObject

object FleetNotifications {
    private const val CHANNEL = "rider-assignments"
    private const val JOB_ID = 1201
    private const val NOTIFICATION_ID = 1202

    @Synchronized
    fun sync(context: Context, state: JSONObject, demo: Boolean) {
        val client = FleetClient(context)
        if (!client.signedIn || client.isDemo != demo || state.optString("phone") != client.accountPhone) return
        if (state.optString("role") != "rider") {
            clear(context)
            return
        }

        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        if (demo) {
            scheduler.cancel(JOB_ID)
        } else if (scheduler.getPendingJob(JOB_ID) == null) {
            val job = JobInfo.Builder(JOB_ID, ComponentName(context, AssignmentJob::class.java))
                .setPeriodic(15 * 60 * 1000L)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .build()
            scheduler.schedule(job)
        }

        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val prefs = context.getSharedPreferences("rider-alerts", Context.MODE_PRIVATE)
        val key = "${client.serverUrl}|${client.accountPhone}"
        val seen = prefs.getStringSet(key, emptySet()).orEmpty().toMutableSet()
        val trips = state.getJSONArray("trips")
        val pending = mutableMapOf<String, JSONObject>()
        for (i in 0 until trips.length()) {
            val trip = trips.getJSONObject(i)
            if (trip.getString("status") == "assigned") pending[trip.getString("id")] = trip
        }
        for (id in seen - pending.keys) manager.cancel(id, NOTIFICATION_ID)
        seen.retainAll(pending.keys)

        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Trip assignments", NotificationManager.IMPORTANCE_DEFAULT),
        )
        val denied = Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (denied || !manager.areNotificationsEnabled() ||
            manager.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE
        ) return

        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        for ((id, trip) in pending) {
            if (id in seen) continue
            val alert = Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_trip_log)
                .setContentTitle("New trip assigned")
                .setContentText("${trip.getString("pickup")} → ${trip.getString("destination")}")
                .setContentIntent(open)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setAutoCancel(true)
                .build()
            try {
                manager.notify(id, NOTIFICATION_ID, alert)
                seen.add(id)
            } catch (_: SecurityException) {
                // The user can revoke permission between the check and the post.
                break
            }
        }
        prefs.edit { putStringSet(key, seen) }
    }

    @Synchronized
    fun clear(context: Context) {
        context.getSystemService(JobScheduler::class.java)?.cancel(JOB_ID)
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.activeNotifications.filter { it.id == NOTIFICATION_ID }.forEach { manager.cancel(it.tag, it.id) }
    }
}

class AssignmentJob : JobService() {
    private var poll: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val client = FleetClient(this)
        if (!client.signedIn || client.isDemo) {
            FleetNotifications.clear(this)
            return false
        }
        poll = CoroutineScope(Dispatchers.Main).launch {
            try {
                val state = client.call("state")
                FleetNotifications.sync(this@AssignmentJob, state, demo = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Offline failures retry at the next scheduled poll. Expired sessions must stop polling.
                if (!client.signedIn) FleetNotifications.clear(this@AssignmentJob)
            } finally {
                if (isActive) jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        poll?.cancel()
        return false
    }
}
