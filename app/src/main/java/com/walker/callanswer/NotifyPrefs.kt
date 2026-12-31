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

    private const val KEY_GREETING_VOICE = "greeting_voice"

    /** Preferred TTS voice id for spoken greetings, or null for first-available. */
    fun greetingVoice(context: Context): String? =
        Prefs.of(context).getString(KEY_GREETING_VOICE, null)

    private const val KEY_FLOAT_RECORD = "float_record_enabled"

    /** Floating REC button during live calls that passed screening. Default on. */
    private const val KEY_AUTO_RECORD_PASSED = "auto_record_passed"

    /** Record calls that pass Call Valet screening (answered normally). Default on. */
    fun autoRecordPassed(context: Context): Boolean =
        Prefs.of(context).getBoolean(KEY_AUTO_RECORD_PASSED, true)

    fun setAutoRecordPassed(context: Context, enabled: Boolean) {
        Prefs.of(context).edit().putBoolean(KEY_AUTO_RECORD_PASSED, enabled).apply()
    }

    fun floatRecordEnabled(context: Context): Boolean =
        Prefs.of(context).getBoolean(KEY_FLOAT_RECORD, true)

    fun setFloatRecordEnabled(context: Context, enabled: Boolean) {
        Prefs.of(context).edit().putBoolean(KEY_FLOAT_RECORD, enabled).apply()
    }

    fun setGreetingVoice(context: Context, voiceId: String?) {
        val edit = Prefs.of(context).edit()
        if (voiceId == null) edit.remove(KEY_GREETING_VOICE) else edit.putString(KEY_GREETING_VOICE, voiceId)
        edit.apply()
    }
}
