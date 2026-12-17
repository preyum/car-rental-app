package dev.triplog.fleet

import android.Manifest
import android.app.NotificationManager
import android.app.job.JobScheduler
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AssignmentNotificationTest {
    @Test fun deniedAssignmentsCanNotifyLaterAndAreDeduplicatedAcrossRefreshes() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val manager = app.getSystemService(NotificationManager::class.java)!!
        val client = FleetClient(app)
        val phone = "+919000000002"
        val challenge = JSONObject().put("phone", phone)
        val code = client.call("requestOtp", challenge).getString("previewCode")
        client.call("verifyOtp", challenge.put("code", code))
        val trip = JSONObject().put("id", "a").put("pickup", "Office").put("destination", "Airport")
            .put("status", "assigned")
        val state = JSONObject().put("phone", phone).put("trips", JSONArray().put(trip)).put("role", "rider")
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        FleetNotifications.sync(app, state, true)
        assertEquals(0, manager.activeNotifications.size)
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        FleetNotifications.sync(app, state.put("role", "owner"), true)
        assertEquals(0, manager.activeNotifications.size)
        FleetNotifications.sync(app, state.put("role", "rider"), true)
        assertEquals(1, manager.activeNotifications.size)
        manager.cancelAll()
        FleetNotifications.sync(app, state, true)
        assertEquals(0, manager.activeNotifications.size)
        trip.put("id", "b")
        FleetNotifications.sync(app, state, true)
        assertEquals(1, manager.activeNotifications.size)
        assertTrue(app.getSystemService(JobScheduler::class.java)!!.allPendingJobs.isEmpty())
        client.signOut()
        FleetNotifications.clear(app)
        FleetNotifications.sync(app, state, true)
        assertEquals(0, manager.activeNotifications.size)
    }
}
