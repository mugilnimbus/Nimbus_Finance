package com.nimbus.finance

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.nimbus.finance.data.FinanceRepository
import com.nimbus.finance.data.accountName
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit

class PaymentReminderWorker(context: Context, parameters: WorkerParameters) : Worker(context, parameters) {
    override fun doWork(): Result {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return Result.success()
        }
        createChannel(applicationContext)
        val state = FinanceRepository.get(applicationContext).state.value
        val today = LocalDate.now()
        val preferences = applicationContext.getSharedPreferences("payment_reminders", Context.MODE_PRIVATE)
        val notifications = NotificationManagerCompat.from(applicationContext)
        upcomingPayments(state, today).forEach { payment ->
            val days = ChronoUnit.DAYS.between(today, payment.dueDate)
            if (days <= payment.reminderDaysBefore) {
                val fingerprint = "${payment.key}:$today"
                if (preferences.getString("last:${payment.key}", null) != fingerprint) {
                    val timing = when {
                        days < 0 -> "Overdue by ${-days} day${if (days == -1L) "" else "s"}"
                        days == 0L -> "Due today"
                        days == 1L -> "Due tomorrow"
                        else -> "Due in $days days"
                    }
                    val direction = if (payment.incoming) "Expected" else "Payment"
                    notifications.notify(payment.key.hashCode(), notification("${payment.title} • $timing", "$direction ${state.currencyCode} ${minorText(payment.amountMinor)} from ${state.accountName(payment.account)}"))
                    preferences.edit().putString("last:${payment.key}", fingerprint).apply()
                }
            }
        }
        val tomorrowTotal = upcomingPayments(state, today).filter { !it.incoming && it.dueDate == today.plusDays(1) }.sumOf { it.amountMinor }
        if (tomorrowTotal > overallBalance(state)) {
            val key = "low-balance:$today"
            if (preferences.getString("low-balance", null) != key) {
                notifications.notify(LOW_BALANCE_ID, notification("Tomorrow's payments need attention", "Available balance is lower than the payments due tomorrow."))
                preferences.edit().putString("low-balance", key).apply()
            }
        }
        return Result.success()
    }

    private fun notification(title: String, text: String) = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
        .setSmallIcon(com.nimbus.finance.R.mipmap.ic_launcher)
        .setContentTitle(title)
        .setContentText(text)
        .setStyle(NotificationCompat.BigTextStyle().bigText(text))
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setAutoCancel(true)
        .build()

    private fun minorText(amount: Long) = "%.2f".format(amount / 100.0)

    companion object {
        private const val CHANNEL_ID = "scheduled_payments"
        private const val LOW_BALANCE_ID = 911_001

        fun createChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Payments and subscriptions", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Loan, subscription and scheduled-payment reminders"
            })
        }
    }
}

object PaymentReminderScheduler {
    fun schedule(context: Context) {
        PaymentReminderWorker.createChannel(context)
        val work = WorkManager.getInstance(context)
        work.enqueueUniquePeriodicWork(
            "nimbus-payment-reminders",
            ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<PaymentReminderWorker>(24, TimeUnit.HOURS).build()
        )
        work.enqueueUniqueWork(
            "nimbus-payment-reminder-check",
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<PaymentReminderWorker>().build()
        )
    }
}
