package com.walker.callanswer.diag.ops

import android.content.Context
import android.content.Intent
import androidx.core.content.edit
import com.walker.callanswer.diag.DiagPrefs
import com.walker.callanswer.diag.HIDE_SETTINGS_KEY

// Act like a Pixel on Android 17 that hides USB debugging
// and Developer options from apps: --ez on true|false.
// Kept across restarts; see DemoProvider.
internal object HideSettingsOp : DiagOp {
    override suspend fun run(appContext: Context, intent: Intent) {
        val on = intent.getBooleanExtra("on", true)
        DiagPrefs.of(appContext).edit { putBoolean(HIDE_SETTINGS_KEY, on) }
        com.walker.callanswer.system.GlobalSettings.actAsHidden = on
        report(appContext, "hidesettings", "acting as if hidden: $on")
    }
}
