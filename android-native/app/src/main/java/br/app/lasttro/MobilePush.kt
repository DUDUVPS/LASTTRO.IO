package br.app.lasttro

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.installations.FirebaseInstallations
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import org.json.JSONObject

private const val CHANNEL_ID = "lasttro_reminders"

internal object MobilePush {
    fun available(context: Context): Boolean = FirebaseApp.getApps(context).isNotEmpty()

    fun register(context: Context) {
        if (!available(context) || !notificationsAllowed(context)) return
        FirebaseInstallations.getInstance().id.addOnSuccessListener { fid ->
            registerFid(context, fid)
        }.addOnFailureListener { error ->
            Log.w("LasttroPush", "Firebase nao registrou este aparelho", error)
        }
    }

    fun registerFid(context: Context, fid: String) {
        val store = SessionStore(context)
        val token = store.get("token") ?: return
        if (fid.isBlank() || !notificationsAllowed(context)) return
        store.put("fid", fid)
        Thread {
            try {
                val result = ApiClient.post("/api/mobile/push/register", JSONObject().put("fid", fid), token)
                if (result.optBoolean("configured")) NativeAlerts.cancel(context)
                else NativeAlerts.schedule(context)
            } catch (error: Exception) {
                Log.w("LasttroPush", "Nao foi possivel registrar o aparelho", error)
                NativeAlerts.schedule(context)
            }
        }.start()
    }

    fun notificationsAllowed(context: Context): Boolean = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Avisos do Lasttro", NotificationManager.IMPORTANCE_DEFAULT))
        }
    }

    fun show(context: Context, id: String, title: String, body: String) {
        if (!notificationsAllowed(context) || id in NativeAlerts.dismissed(context)) return
        ensureChannel(context)
        val intent = Intent(context, MainActivity::class.java)
        val pending = PendingIntent.getActivity(context, id.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        @Suppress("DEPRECATION")
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(context, CHANNEL_ID) else Notification.Builder(context)
        val notification = builder.setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title).setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(pending).setAutoCancel(true).build()
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(id.hashCode(), notification)
    }
}

class LasttroMessagingService : FirebaseMessagingService() {
    override fun onRegistered(installationId: String) {
        MobilePush.registerFid(this, installationId)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val title = message.notification?.title ?: message.data["title"] ?: return
        val body = message.notification?.body ?: message.data["body"] ?: return
        val id = message.data["alertId"] ?: message.messageId ?: "lasttro-alert"
        MobilePush.show(this, id, title, body)
    }
}
