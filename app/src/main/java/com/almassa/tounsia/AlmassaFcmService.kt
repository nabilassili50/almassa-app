package com.almassa.tounsia

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlin.random.Random

/**
 * يستقبل إشعارات Firebase (مهمة تمت الموافقة عليها، سحب تم تنفيذه، رسالة جديدة...)
 * ويعرضها كإشعار نظام عادي، وينقل المستخدم لصفحة الموقع المناسبة عند الضغط عليه.
 */
class AlmassaFcmService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        // يُعاد إرسال التوكن للموقع في كل مرة يفتح فيها المستخدم التطبيق (من MainActivity)،
        // هذا فقط احتياطي لتحديثه فور تغيّره دون انتظار فتح التطبيق.
        AlmassaApp.pendingFcmToken = token
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val title = message.notification?.title ?: message.data["title"] ?: getString(R.string.app_name)
        val body = message.notification?.body ?: message.data["body"] ?: ""
        val page = message.data["page"] // اسم الصفحة التي نفتحها عند الضغط على الإشعار، مثلاً "wallet"
        showNotification(title, body, page)
    }

    private fun showNotification(title: String, body: String, page: String?) {
        val channelId = "almassa_default_channel"
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId, "إشعارات الماسة التونسية", NotificationManager.IMPORTANCE_HIGH
            )
            channel.description = "تنبيهات المهام والمحفظة والرسائل"
            nm.createNotificationChannel(channel)
        }

        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            if (!page.isNullOrBlank()) putExtra("open_page", page)
        }
        val pendingIntent = PendingIntent.getActivity(
            this, Random.nextInt(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(this, R.color.brand_accent))
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()

        nm.notify(System.currentTimeMillis().toInt(), notification)
    }
}
