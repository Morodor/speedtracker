package com.speedtracker.data

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object AppSubscriptionManager {
    private const val PREFS_NAME = "vbtlab_subscription_prefs"
    private const val KEY_COACH_NAME = "coach_name"
    private const val KEY_WELCOME_DONE = "welcome_onboarding_done"
    private const val KEY_HIDE_LIVE_CAMERA_TUTORIAL = "hide_live_camera_tutorial"
    private const val KEY_IS_PRO = "is_pro_entitled"
    private const val KEY_PDF_DATE = "pdf_count_date"
    private const val KEY_PDF_COUNT = "pdf_count_today"

    const val FREE_DAILY_PDF_LIMIT = 3
    const val FREE_MAX_ATHLETES = 2
    const val FREE_HISTORY_LIMIT = 5

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun todayKey(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    fun getCoachName(context: Context): String =
        prefs(context).getString(KEY_COACH_NAME, "")?.trim() ?: ""

    fun setCoachName(context: Context, name: String) {
        prefs(context).edit().putString(KEY_COACH_NAME, name.trim()).apply()
    }

    fun hasCompletedWelcome(context: Context): Boolean =
        prefs(context).getBoolean(KEY_WELCOME_DONE, false)

    fun setWelcomeCompleted(context: Context) {
        prefs(context).edit().putBoolean(KEY_WELCOME_DONE, true).apply()
    }

    fun shouldShowLiveCameraTutorial(context: Context): Boolean =
        !prefs(context).getBoolean(KEY_HIDE_LIVE_CAMERA_TUTORIAL, false)

    fun setHideLiveCameraTutorial(context: Context, hide: Boolean) {
        prefs(context).edit().putBoolean(KEY_HIDE_LIVE_CAMERA_TUTORIAL, hide).apply()
    }

    fun isPro(context: Context): Boolean =
        prefs(context).getBoolean(KEY_IS_PRO, false)

    fun setPro(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_IS_PRO, enabled).apply()
    }

    fun getPdfsGeneratedToday(context: Context): Int {
        val p = prefs(context)
        val savedDate = p.getString(KEY_PDF_DATE, null)
        val today = todayKey()
        if (savedDate != today) {
            p.edit().putString(KEY_PDF_DATE, today).putInt(KEY_PDF_COUNT, 0).apply()
            return 0
        }
        return p.getInt(KEY_PDF_COUNT, 0)
    }

    fun getRemainingFreePdfsToday(context: Context): Int {
        if (isPro(context)) return Int.MAX_VALUE
        return (FREE_DAILY_PDF_LIMIT - getPdfsGeneratedToday(context)).coerceAtLeast(0)
    }

    fun canGeneratePdf(context: Context): Boolean {
        return isPro(context) || getPdfsGeneratedToday(context) < FREE_DAILY_PDF_LIMIT
    }

    fun canCreateAthlete(context: Context, currentAthleteCount: Int): Boolean {
        return isPro(context) || currentAthleteCount < FREE_MAX_ATHLETES
    }

    fun recordPdfGenerated(context: Context) {
        if (isPro(context)) return
        val p = prefs(context)
        val today = todayKey()
        val current = getPdfsGeneratedToday(context)
        p.edit()
            .putString(KEY_PDF_DATE, today)
            .putInt(KEY_PDF_COUNT, current + 1)
            .apply()
    }
}
