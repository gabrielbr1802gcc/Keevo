package app.keevo.reminders

import android.Manifest
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.*
import app.keevo.MainActivity
import app.keevo.R
import app.keevo.core.Reminders
import app.keevo.data.LedgerStore
import java.util.concurrent.TimeUnit

object ReminderScheduler {
    fun refresh(context: Context, enabled: Boolean) {
        if (!enabled) { WorkManager.getInstance(context).cancelUniqueWork("keevo-reminder-check"); WorkManager.getInstance(context).cancelUniqueWork("keevo-reminders"); return }
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("keevo-reminders", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<ReminderWorker>(24, TimeUnit.HOURS).build())
        WorkManager.getInstance(context).enqueueUniqueWork("keevo-reminder-check", ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<ReminderWorker>().build())
    }
}
class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (Build.VERSION.SDK_INT >= 33 && applicationContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return Result.success()
        val manager = NotificationManagerCompat.from(applicationContext)
        if (!manager.areNotificationsEnabled()) return Result.success()
        val store = LedgerStore.create(applicationContext)
        return try {
            val ledger = store.load()
            if (!ledger.preferences.notificationsEnabled) return Result.success()
            manager.createNotificationChannel(NotificationChannel("reminders", "Lembretes", NotificationManager.IMPORTANCE_DEFAULT))
            val sent = applicationContext.getSharedPreferences("reminder-delivery", Context.MODE_PRIVATE)
            ledger.reminders.filter { Reminders.isNear(ledger, it) }.forEach { reminder ->
                val key = "${reminder.id}:${reminder.dueDate}:${reminder.dueOdometer}"
                if (!sent.getBoolean(key, false)) {
                    val intent = PendingIntent.getActivity(applicationContext, 0, Intent(applicationContext, MainActivity::class.java).putExtra("showReminders", true), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                    val notification = NotificationCompat.Builder(applicationContext, "reminders").setSmallIcon(R.drawable.ic_reminder)
                        .setContentTitle("Lembrete do Keevo").setContentText("Você tem um lembrete para conferir no app.")
                        .setContentIntent(intent).setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build()
                    @Suppress("MissingPermission")
                    manager.notify(reminder.id, 1, notification)
                    sent.edit().putBoolean(key, true).apply()
                }
            }
            Result.success()
        } catch (_: Exception) { Result.retry() } finally { store.close() }
    }
}
