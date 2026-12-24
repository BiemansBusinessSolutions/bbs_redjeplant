package nl.redjeplant.app.reminders

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import nl.redjeplant.app.MainActivity
import nl.redjeplant.app.R
import nl.redjeplant.app.ui.Labels

/** One task to show: what to do ("Water") for which plant. */
data class DueTask(val task: String, val plant: String)

/** The daily notification with everything that is due. Made on the device; nothing is sent anywhere. */
object ReminderNotifications {
    const val CHANNEL = "reminders"
    const val ID = 1

    fun createChannel(context: Context) {
        val channel = NotificationChannel(CHANNEL, context.getString(R.string.notify_title), NotificationManager.IMPORTANCE_DEFAULT)
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    /** Whether Android will show our reminders: the permission, the app's switch and the channel's switch. */
    fun enabled(context: Context): Boolean {
        val manager = NotificationManagerCompat.from(context)
        return manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun show(context: Context, due: List<DueTask>) {
        if (due.isEmpty()) return
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!granted) return
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val lines = due.map { "${it.plant}: ${Labels.inSentence(it.task)}" }
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(open)
            .setAutoCancel(true)
        if (due.size == 1) {
            builder.setContentTitle(due[0].plant).setContentText(due[0].task)
        } else {
            builder.setContentTitle(context.getString(R.string.notify_body, due.size.toString()))
                .setContentText(due.map { it.plant }.distinct().joinToString())
                .setStyle(NotificationCompat.InboxStyle().also { style -> lines.forEach(style::addLine) })
        }
        NotificationManagerCompat.from(context).notify(ID, builder.build())
    }
}
