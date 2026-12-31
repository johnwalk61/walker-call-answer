package com.walker.callanswer.system

import android.content.Context
import com.walker.callanswer.adb.AdbTransport
import com.walker.callanswer.setup.Setup

/** One shell command, over whichever bootstrap the user chose in setup. */
object Shell {
    /** Set at process start; lets low-level daemon helpers use the chosen
     *  bootstrap without threading a Context through every shell call. */
    @Volatile
    var appContext: Context? = null

    suspend fun exec(context: Context, command: String): Result<String> =
        if (Setup.method(context) == Setup.METHOD_SHIZUKU && ShizukuShell.granted()) {
            ShizukuShell.exec(command)
        } else {
            AdbTransport.exec(command)
        }
}
