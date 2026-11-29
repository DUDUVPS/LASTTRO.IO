package br.app.lasttro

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
import android.util.Log
import java.util.Calendar
import androidx.core.content.ContextCompat

private const val JOB_ID = 1212
private const val FIRST_JOB_ID = 1213
private const val CHANNEL_ID = "lasttro_reminders"
private const val REPEAT_MS = 60L * 60 * 1000
private const val SAME_ALERT_GAP_MS = 24L * 60 * 60 * 1000

internal object NativeAlerts {
    fun preferences(context: Context) = context.getSharedPreferences(
        "lasttro_alerts_${(SessionStore(context).get("email") ?: "anonymous").hashCode()}", Context.MODE_PRIVATE
    )

    fun dismissed(context: Context): Set<String> = preferences(context).getStringSet("dismissed", emptySet()) ?: emptySet()

    fun dismiss(context: Context, id: String) {
        preferences(context).edit().putStringSet("dismissed", dismissed(context) + id).apply()
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(id.hashCode())
    }

    fun schedule(context: Context) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        try {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
            if (scheduler.getPendingJob(JOB_ID)?.intervalMillis == REPEAT_MS) return
            val job = JobInfo.Builder(JOB_ID, ComponentName(context, NotificationJobService::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(REPEAT_MS)
                .setPersisted(true)
                .build()
            scheduler.schedule(job)
            scheduler.schedule(JobInfo.Builder(FIRST_JOB_ID, ComponentName(context, NotificationJobService::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build())
        } catch (cause: RuntimeException) {
            Log.w("LasttroAlerts", "Could not schedule notifications", cause)
        }
    }

    fun cancel(context: Context) {
        val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
        scheduler.cancel(JOB_ID)
        scheduler.cancel(FIRST_JOB_ID)
    }
}

class NotificationJobService : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Thread {
            try {
                val token = SessionStore(this).get("token") ?: return@Thread
                val alerts = ApiClient.get("/api/mobile/alerts", token).optJSONArray("alerts")?.objects().orEmpty()
                val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "Avisos do Lasttro", NotificationManager.IMPORTANCE_DEFAULT)
                )
                val preferences = NativeAlerts.preferences(this)
                val dismissed = NativeAlerts.dismissed(this)
                val now = System.currentTimeMillis()
                val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                if (hour !in 8..21) return@Thread
                alerts.filterNot { it.optString("id").startsWith("general-") }.take(3).forEach { alert ->
                    val id = alert.optString("id")
                    if (id.isBlank() || id in dismissed || now - preferences.getLong("sent-$id", 0) < SAME_ALERT_GAP_MS) return@forEach
                    val intent = Intent(this, MainActivity::class.java)
                    val pending = PendingIntent.getActivity(this, id.hashCode(), intent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                    val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this)
                    val notification = builder.setSmallIcon(R.mipmap.ic_launcher)
                        .setContentTitle(alert.optString("title"))
                        .setContentText(alert.optString("body"))
                        .setStyle(Notification.BigTextStyle().bigText(alert.optString("body")))
                        .setContentIntent(pending)
                        .setAutoCancel(true)
                        .build()
                    manager.notify(id.hashCode(), notification)
                    preferences.edit().putLong("sent-$id", now).apply()
                }
            } catch (_: Exception) {
                // A network failure is retried at the next scheduled check.
            } finally { jobFinished(params, false) }
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true
}
