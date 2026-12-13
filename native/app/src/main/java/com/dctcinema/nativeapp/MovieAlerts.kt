package com.dctcinema.nativeapp

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

object MovieAlertScheduler {
    private const val PREFS = "dct_movie_release_alerts"
    private const val PREFIX = "alert:"
    private const val ACTION = "com.dctcinema.dev.MOVIE_RELEASE_ALERT"

    fun schedule(context: Context, payload: JSONObject): String {
        val key = payload.optString("key")
        val movieId = payload.optString("movieId")
        val title = payload.optString("title", "Movie")
        val releaseDate = payload.optString("releaseDate")
        val hour = payload.optInt("hour", 9).coerceIn(0, 23)
        val minute = payload.optInt("minute", 0).coerceIn(0, 59)
        if (key.isBlank() || movieId.isBlank() || title.isBlank() || !releaseDate.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))) {
            return "invalid"
        }

        return try {
            val zone = TimeZone.getTimeZone("Asia/Kolkata")
            val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                isLenient = false
                timeZone = zone
            }
            val release = parser.parse(releaseDate) ?: return "invalid"
            val alarmTime = Calendar.getInstance(zone).apply {
                time = release
                add(Calendar.DAY_OF_MONTH, -1)
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            if (alarmTime.timeInMillis <= System.currentTimeMillis()) {
                val releaseStart = Calendar.getInstance(zone).apply {
                    time = release
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }.timeInMillis
                if (releaseStart <= System.currentTimeMillis()) return "past"
                // If the user enables tomorrow's reminder after their chosen time, notify promptly instead.
                alarmTime.timeInMillis = System.currentTimeMillis() + 5_000L
            }

            val intent = alertIntent(context, key, movieId, title, releaseDate)
            val pending = PendingIntent.getBroadcast(
                context, key.hashCode(), intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val manager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, alarmTime.timeInMillis, pending)
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(PREFIX + key, payload.toString()).apply()
            "scheduled"
        } catch (_: Exception) {
            "error"
        }
    }

    fun cancel(context: Context, key: String) {
        if (key.isBlank()) return
        val intent = Intent(context, MovieReleaseAlertReceiver::class.java).apply {
            action = ACTION
            data = Uri.parse("dctcinema://movie-alert/" + Uri.encode(key))
        }
        val pending = PendingIntent.getBroadcast(
            context, key.hashCode(), intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pending != null) {
            (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending)
            pending.cancel()
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(PREFIX + key).apply()
    }

    fun rescheduleAll(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val saved = prefs.all.toMap()
        saved.forEach { (name, value) ->
            if (name.startsWith(PREFIX) && value is String) {
                val key = name.removePrefix(PREFIX)
                val result = try { schedule(context, JSONObject(value)) } catch (_: Exception) { "invalid" }
                if (result == "past" || result == "invalid" || result == "error") cancel(context, key)
            }
        }
    }

    internal fun alertIntent(context: Context, key: String, movieId: String, title: String, releaseDate: String): Intent =
        Intent(context, MovieReleaseAlertReceiver::class.java).apply {
            action = ACTION
            data = Uri.parse("dctcinema://movie-alert/" + Uri.encode(key))
            putExtra("key", key)
            putExtra("movie_id", movieId)
            putExtra("movie_title", title)
            putExtra("release_date", releaseDate)
        }
}

class MovieReleaseAlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val movieId = intent.getStringExtra("movie_id") ?: return
        val title = intent.getStringExtra("movie_title") ?: "Movie"
        val releaseDate = intent.getStringExtra("release_date") ?: return

        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return
        }

        createNotificationChannel(context)
        val dateText = try {
            val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                isLenient = false
                timeZone = TimeZone.getTimeZone("Asia/Kolkata")
            }
            val date = parser.parse(releaseDate)
            SimpleDateFormat("d MMMM yyyy", Locale("en", "IN")).format(date!!)
        } catch (_: Exception) { releaseDate }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("dct_alert_movie_id", movieId)
        }
        val openPending = PendingIntent.getActivity(
            context, movieId.hashCode(), openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("$title releases tomorrow!")
            .setContentText("India theatrical release · $dateText")
            .setStyle(NotificationCompat.BigTextStyle().bigText(
                "$title releases tomorrow!\nIndia theatrical release: $dateText\nOpen DCT Cinema to view movie details."
            ))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openPending)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(movieId.hashCode(), notification)
        } catch (_: SecurityException) {
            // Permission can be revoked in Android settings after the reminder was scheduled.
        }
    }

    companion object {
        const val CHANNEL_ID = "dct_movie_release_reminders"

        fun createNotificationChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    CHANNEL_ID, "Movie release reminders", NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Reminders for movies you selected in DCT Cinema Calendar"
                }
                (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                    .createNotificationChannel(channel)
            }
        }
    }
}

class MovieAlertBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_TIME_CHANGED ||
            action == Intent.ACTION_TIMEZONE_CHANGED) {
            MovieAlertScheduler.rescheduleAll(context)
        }
    }
}