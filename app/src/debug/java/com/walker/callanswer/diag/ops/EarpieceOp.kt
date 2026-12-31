package com.walker.callanswer.diag.ops

import android.content.Context
import android.content.Intent
import androidx.core.content.edit
import com.walker.callanswer.diag.DiagPrefs
import com.walker.callanswer.diag.EARPIECE_KEY

// Act as if the phone had an earpiece - an emulator has
// none - so a recording can be raised to an ear there:
// --ez on true|false. Kept across restarts; see
// DemoProvider. The screen reads it as it opens: open
// AM Call Assistant again after.
internal object EarpieceOp : DiagOp {
    override suspend fun run(appContext: Context, intent: Intent) {
        val on = intent.getBooleanExtra("on", true)
        DiagPrefs.of(appContext).edit { putBoolean(EARPIECE_KEY, on) }
        com.walker.callanswer.ui.EarWatch.actAsEarpiece = on
        report(appContext, "earpiece", "acting as if the phone had an earpiece: $on")
    }
}
