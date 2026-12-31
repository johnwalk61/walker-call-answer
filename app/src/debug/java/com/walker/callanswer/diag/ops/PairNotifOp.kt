package com.walker.callanswer.diag.ops

import android.content.Context
import android.content.Intent

internal object PairNotifOp : DiagOp {
    override suspend fun run(appContext: Context, intent: Intent) {
        com.walker.callanswer.setup.PairingNotification.show(appContext)
        kotlinx.coroutines.delay(1_500)
        report(appContext, "pairnotif", "pairing notification posted")
    }
}
