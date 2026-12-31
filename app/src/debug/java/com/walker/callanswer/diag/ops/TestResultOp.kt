package com.walker.callanswer.diag.ops

import android.content.Context
import android.content.Intent

internal object TestResultOp : DiagOp {
    override suspend fun run(appContext: Context, intent: Intent) {
        report(
            appContext, "testresult",
            "${com.walker.callanswer.capture.CaptureDaemon.testResult(appContext)}",
        )
    }
}
