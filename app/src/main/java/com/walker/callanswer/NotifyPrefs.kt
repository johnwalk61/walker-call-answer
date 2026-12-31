package com.walker.callanswer

import android.content.Context

/**
 * Notification switches for the fork: everything is suppressed unless the
 * user turns it on. The master switch defaults OFF; the two kinds below it
 * default on (so enabling the master restores the familiar notices).
 * Stored in the shared Prefs file alongside everything else.
 */
object NotifyPrefs {

    private const val KEY_MASTER = "notify_master"
    private const val KEY_CALL_ENDED = "notify_call_ended"
    private const val KEY_PROBLEMS = "notify_problems"

    fun masterEnabled(context: Context): Boolean =
        Prefs.of(context).getBoolean(KEY_MASTER, false)

    fun setMasterEnabled(context: Context, enabled: Boolean) {
        Prefs.of(context).edit().putBoolean(KEY_MASTER, enabled).apply()
    }

    fun callEndedEnabled(context: Context): Boolean =
        masterEnabled(context) && callEndedPref(context)

    /** The sub-switch itself, ignoring the master (for the settings UI). */
    fun callEndedPref(context: Context): Boolean =
        Prefs.of(context).getBoolean(KEY_CALL_ENDED, false)

    fun setCallEndedEnabled(context: Context, enabled: Boolean) {
        Prefs.of(context).edit().putBoolean(KEY_CALL_ENDED, enabled).apply()
    }

    fun problemsEnabled(context: Context): Boolean =
        masterEnabled(context) && problemsPref(context)

    /** The sub-switch itself, ignoring the master (for the settings UI). */
    fun problemsPref(context: Context): Boolean =
        Prefs.of(context).getBoolean(KEY_PROBLEMS, true)

    fun setProblemsEnabled(context: Context, enabled: Boolean) {
        Prefs.of(context).edit().putBoolean(KEY_PROBLEMS, enabled).apply()
    }
}
