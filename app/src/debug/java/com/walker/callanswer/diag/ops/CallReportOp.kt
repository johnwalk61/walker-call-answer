package com.walker.callanswer.diag.ops

import android.content.Context
import android.content.Intent
import com.walker.callanswer.capture.CaptureDaemon
import com.walker.callanswer.capture.LastCallReport
import com.walker.callanswer.ui.appVersion

// What Copy a report on Diagnostics copies (LastCallReport).
internal object CallReportOp : DiagOp {
    override suspend fun run(appContext: Context, intent: Intent) {
        val recorder = CaptureDaemon.callReport(appContext)
        report(appContext, "callreport", LastCallReport.text(appContext, appVersion(appContext), recorder))
    }
}
