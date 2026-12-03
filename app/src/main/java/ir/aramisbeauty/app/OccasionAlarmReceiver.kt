package ir.aramisbeauty.app

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/**
 * v1.6.24: "یادآور مناسبت‌ها" — birthday / anniversary / other
 * occasions stored as Jalali month+day, reminded on the day itself
 * and (optionally) 3 days before, fully on-device (no server).
 *
 * Occasions live in SharedPreferences ("aramis_occasions").
 * [schedule] registers a daily inexact alarm at 09:00; the alarm is
 * inexact on purpose — an occasion reminder does not need
 * exact-alarm permission. After a reboot the alarm is gone, so
 * BOOT_COMPLETED re-registers it. Notifications are deduped per
 * occasion per Jalali day, so a re-delivered alarm never double
 * notifies.
 */
class OccasionAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED -> schedule(context)
            ACTION_REMIND -> checkToday(context)
        }
    }

    /** Check every occasion against today; notify for "in 3 days"
     * (when remind3 is on) and for "today". */
    /** Public so MainActivity can check today's occasions on app open. */
    fun checkToday(context: Context) {
        val today = jalaliTodayString()
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        loadOccasions(context).forEach { occasion ->
            when (daysUntil(occasion.day, occasion.month)) {
                3 -> {
                    if (!occasion.remind3) return@forEach
                    notifyOnce(
                        context, prefs, occasion, today,
                        title = "۳ روز دیگه ${occasion.name}",
                        text = "وقتشه هدیه‌ش رو انتخاب کنی 🎁"
                    )
                }
                0 -> notifyOnce(
                    context, prefs, occasion, today,
                    title = "امروز ${occasion.name}ه! 🎉",
                    text = "امروز روزشه — یه هدیه‌ی خوب براش پیدا کن 🎁"
                )
                else -> Unit
            }
        }
    }

    /** Notify once per occasion per Jalali day; skip when this
     * occasion was already notified today. */
    private fun notifyOnce(
        context: Context,
        prefs: android.content.SharedPreferences,
        occasion: Occasion,
        today: String,
        title: String,
        text: String
    ) {
        val key = "notified_${occasion.id}_$today"
        if (prefs.getBoolean(key, false)) return
        prefs.edit().putBoolean(key, true).apply()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE)
            as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "یادآور مناسبت‌ها",
                    NotificationManager.IMPORTANCE_DEFAULT
                )
            )
        }
        val notificationId = 9100 + (occasion.id % 1000).toInt()
        val openIntent = Intent(context, OccasionsActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val contentPending = PendingIntent.getActivity(
            context, notificationId, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val giftIntent = Intent(context, GiftGuideActivity::class.java)
        val giftPending = PendingIntent.getActivity(
            context, notificationId + 10000, giftIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(contentPending)
            .addAction(0, "هدیه بخر", giftPending)
            .build()
        nm.notify(notificationId, notification)
    }

    /** One saved occasion: a Jalali month+day that recurs every year. */
    data class Occasion(
        val id: Long,
        val name: String,
        val day: Int,
        val month: Int,
        val type: String,
        val remind3: Boolean
    )

    companion object {
        const val ACTION_REMIND = "ir.aramisbeauty.app.ACTION_OCCASION_REMINDER"
        const val CHANNEL_ID = "aramis_occasions"
        private const val PREFS = "aramis_occasions"
        private const val KEY_JSON = "occasions_json"
        private const val REQUEST_CODE = 9102

        const val TYPE_BIRTHDAY = "birthday"
        const val TYPE_ANNIVERSARY = "anniversary"
        const val TYPE_OTHER = "other"

        /** Jalali month names, same order as DailyTips. */
        val MONTHS = arrayOf(
            "فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور",
            "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند"
        )

        /** Load the saved occasions, or an empty list when none exist. */
        fun loadOccasions(context: Context): List<Occasion> {
            val json = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_JSON, null) ?: return emptyList()
            return try {
                val arr = JSONArray(json)
                val list = ArrayList<Occasion>(arr.length())
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    list.add(
                        Occasion(
                            id = o.getLong("id"),
                            name = o.getString("name"),
                            day = o.getInt("day"),
                            month = o.getInt("month"),
                            type = o.optString("type", TYPE_OTHER),
                            remind3 = o.optBoolean("remind3", true)
                        )
                    )
                }
                list
            } catch (_: Exception) {
                emptyList()
            }
        }

        /** Persist the occasions (empty list clears them). */
        fun saveOccasions(context: Context, occasions: List<Occasion>) {
            val arr = JSONArray()
            occasions.forEach { occasion ->
                arr.put(JSONObject().apply {
                    put("id", occasion.id)
                    put("name", occasion.name)
                    put("day", occasion.day)
                    put("month", occasion.month)
                    put("type", occasion.type)
                    put("remind3", occasion.remind3)
                })
            }
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_JSON, arr.toString()).apply()
        }

        /** Days from today until the next occurrence of a Jalali
         * (month, day): this Jalali year when it is today or later,
         * otherwise next Jalali year. Day 30 of اسفند is clamped to
         * 29 so the date always exists. */
        fun daysUntil(day: Int, month: Int): Int {
            val cal = android.icu.util.Calendar.getInstance(
                android.icu.util.ULocale("fa_IR@calendar=persian")
            )
            cal.set(
                android.icu.util.Calendar.HOUR_OF_DAY, 0
            )
            cal.set(android.icu.util.Calendar.MINUTE, 0)
            cal.set(android.icu.util.Calendar.SECOND, 0)
            cal.set(android.icu.util.Calendar.MILLISECOND, 0)
            val todayMillis = cal.timeInMillis

            val maxDay = when (month) {
                in 1..6 -> 31
                in 7..11 -> 30
                else -> 29
            }
            val clampedDay = day.coerceIn(1, maxDay)
            val occurrence = cal.clone() as android.icu.util.Calendar
            // Day first: setting the month while the day is 31 would
            // roll a 30-day month forward before the day is clamped.
            occurrence.set(android.icu.util.Calendar.DAY_OF_MONTH, 1)
            occurrence.set(android.icu.util.Calendar.MONTH, month - 1)
            occurrence.set(android.icu.util.Calendar.DAY_OF_MONTH, clampedDay)
            if (occurrence.timeInMillis < todayMillis) {
                occurrence.add(android.icu.util.Calendar.YEAR, 1)
            }
            return ((occurrence.timeInMillis - todayMillis) / 86400000L).toInt()
        }

        /** Today's Jalali date as "1405/09/12" (Latin digits) — used
         * only as a dedupe key, never shown to the user. */
        fun jalaliTodayString(): String {
            val cal = android.icu.util.Calendar.getInstance(
                android.icu.util.ULocale("fa_IR@calendar=persian")
            )
            val year = cal.get(android.icu.util.Calendar.YEAR)
            val month = cal.get(android.icu.util.Calendar.MONTH) + 1
            val day = cal.get(android.icu.util.Calendar.DAY_OF_MONTH)
            return "%04d/%02d/%02d".format(year, month, day)
        }

        /** Register (or re-register) the daily 09:00 alarm; cancels
         * it when there are no occasions saved. */
        fun schedule(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val pi = pendingIntent(context)
            if (loadOccasions(context).isEmpty()) {
                am.cancel(pi)
                return
            }
            val first = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 9)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (timeInMillis <= System.currentTimeMillis()) {
                    add(Calendar.DAY_OF_YEAR, 1)
                }
            }
            am.setInexactRepeating(
                AlarmManager.RTC_WAKEUP,
                first.timeInMillis,
                AlarmManager.INTERVAL_DAY,
                pi
            )
        }

        fun cancel(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            am.cancel(pendingIntent(context))
        }

        private fun pendingIntent(context: Context): PendingIntent {
            val intent = Intent(context, OccasionAlarmReceiver::class.java).apply {
                action = ACTION_REMIND
            }
            return PendingIntent.getBroadcast(
                context, REQUEST_CODE, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}
