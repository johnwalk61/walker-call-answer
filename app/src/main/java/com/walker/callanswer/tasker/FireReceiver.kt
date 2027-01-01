package com.walker.callanswer.tasker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import com.walker.callanswer.NotifyPrefs
import com.walker.callanswer.Prefs
import com.walker.callanswer.answering.AnswerGreetings
import com.walker.callanswer.answering.AnswerProfiles
import com.walker.callanswer.answering.AnsweringMachine
import com.walker.callanswer.answering.Greeting
import com.walker.callanswer.calling.CallingGreetings
import com.walker.callanswer.contacts.ContactDatabase
import com.walker.callanswer.calling.CallingProfiles
import com.walker.callanswer.calling.CallingMark
import com.walker.callanswer.capture.CaptureDaemon
import com.walker.callanswer.recorder.RecorderSwitch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The Locale plugin's fire end. Tasker sends the config we wrote in the edit
 * activity; we apply it and let the app's own paths do the work.
 *
 * The main action uses the disk-backed snapshot (Temporary) so Revert works.
 * The answering action is a one-shot: it answers the call ringing now with
 * in-memory settings (OneShot) and never writes the app's real settings.
 */
class FireReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "AMCallAssistant"
        private val work = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        private const val TIMEOUT_MS = 5 * 60_000L

        /** The greeting the capsule in the edit screen chose. Both fields may
         *  hold a value; the chosen one wins. An old action has no choice
         *  saved, so it keeps its old order: audio file before written text.
         *  If the chosen field is blank after Tasker's substitution, the other
         *  one is still used rather than leaving the call without a greeting. */
        private suspend fun greetingPcm(
            context: Context,
            config: PluginContract.Config,
            text: String,
            audio: String,
        ): ByteArray? {
            val textFirst = config.greetingKind == PluginContract.GREETING_TEXT
            return when {
                textFirst && text.isNotBlank() -> GreetingMaker.make(context, text, config.voiceId)
                !textFirst && audio.isNotBlank() -> GreetingMaker.fromAudio(context, audio)
                text.isNotBlank() -> GreetingMaker.make(context, text, config.voiceId)
                else -> GreetingMaker.fromAudio(context, audio)
            }
        }


        // ---- Prerecorded greeting cache ----------------------------------
        // A spoken greeting is synthesized once per (text, voice) and cached
        // as PCM; later identical fires upload instantly with no TTS latency
        // on the call path. Re-recorded only when text or voice changes.
        private fun resolvedVoiceKey(context: Context, voiceId: String?): String =
            voiceId?.takeIf { it.isNotBlank() && it != "default" }
                ?: NotifyPrefs.greetingVoice(context) ?: ""

        private fun greetingCacheFile(context: Context, text: String, voiceId: String?): java.io.File {
            val key = java.security.MessageDigest.getInstance("SHA-256")
                .digest((resolvedVoiceKey(context, voiceId) + "\n" + text).toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }.take(24)
            return java.io.File(java.io.File(context.filesDir, "greeting-cache"), "$key.pcm")
        }

        internal fun cachedGreeting(context: Context, text: String, voiceId: String?): ByteArray? =
            runCatching {
                val file = greetingCacheFile(context, text, voiceId)
                if (file.isFile) file.readBytes() else null
            }.getOrNull()

        internal fun storeGreeting(context: Context, text: String, voiceId: String?, pcm: ByteArray) {
            runCatching {
                val file = greetingCacheFile(context, text, voiceId)
                file.parentFile?.mkdirs()
                file.writeBytes(pcm)
            }
        }

        /** Re-prerecords the last-used greeting text with [voiceId] (called
         *  when the picker choice changes): caches the PCM and overwrites
         *  Call Valet's prerecorded MediaStore file so its file-mode fires
         *  use the new voice too. */
        suspend fun prerecordLastWithVoice(context: Context, voiceId: String?) {
            val text = NotifyPrefs.lastGreetingText(context)?.takeIf { it.isNotBlank() } ?: return
            val pcm = GreetingMaker.make(context, text, voiceId) ?: return
            storeGreeting(context, text, voiceId, pcm)
            runCatching {
                val collection = android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                val name = "callvalet-greeting.wav"
                val existing = runCatching {
                    context.contentResolver.query(
                        collection,
                        arrayOf(android.provider.MediaStore.Audio.Media._ID),
                        "${android.provider.MediaStore.Audio.Media.DISPLAY_NAME} = ?",
                        arrayOf(name), null,
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            android.content.ContentUris.withAppendedId(collection, cursor.getLong(0))
                        } else null
                    }
                }.getOrNull()
                val wav = wavWrap(pcm)
                if (existing != null) {
                    context.contentResolver.openOutputStream(existing, "wt")?.use { it.write(wav) }
                } else {
                    val values = android.content.ContentValues().apply {
                        put(android.provider.MediaStore.Audio.Media.DISPLAY_NAME, name)
                        put(android.provider.MediaStore.Audio.Media.MIME_TYPE, "audio/x-wav")
                        put(android.provider.MediaStore.Audio.Media.RELATIVE_PATH, "Music/CallValet")
                        put(android.provider.MediaStore.Audio.Media.IS_PENDING, 1)
                    }
                    val uri = context.contentResolver.insert(collection, values)
                    if (uri != null) {
                        context.contentResolver.openOutputStream(uri)?.use { it.write(wav) }
                        val done = android.content.ContentValues()
                            .apply { put(android.provider.MediaStore.Audio.Media.IS_PENDING, 0) }
                        context.contentResolver.update(uri, done, null, null)
                    }
                }
            }
        }

        private fun wavWrap(pcm: ByteArray): ByteArray {
            val rate = com.walker.callanswer.answering.Greeting.RATE
            val header = java.io.ByteArrayOutputStream(44)
            fun u32(v: Int) { header.write(v and 0xff); header.write((v shr 8) and 0xff); header.write((v shr 16) and 0xff); header.write((v shr 24) and 0xff) }
            fun u16(v: Int) { header.write(v and 0xff); header.write((v shr 8) and 0xff) }
            header.write("RIFF".toByteArray()); u32(36 + pcm.size); header.write("WAVE".toByteArray())
            header.write("fmt ".toByteArray()); u32(16); u16(1); u16(1); u32(rate); u32(rate * 2); u16(2); u16(16)
            header.write("data".toByteArray()); u32(pcm.size)
            return header.toByteArray() + pcm
        }

        /** Clear the override and restore the daemon from the app's real
         *  settings. Called when the one-shot call ends (or the guard fires). */
        fun clearOneShot(context: Context) {
            if (!OneShot.isActive()) return
            OneShot.clear()
            work.launch {
                // The real greeting from the app's file, not the typed one.
                runCatching {
                    Greeting.file(context).takeIf { it.isFile }?.readBytes()?.let {
                        CaptureDaemon.uploadGreeting(context, it)
                    }
                }
                runCatching { CaptureDaemon.setAnswering(context) }
                Log.i(TAG, "tasker: one-shot answer finished; app settings untouched")
            }
        }
    }

    /**
     * Read the variables Tasker sends with the fire intent. It uses
     * `net.dinglisch.android.tasker.extras.VARIABLES` (a Bundle of bare names
     * to values); older Locale hosts may use the twofortyfouram name. Return
     * a single Map so [PluginContract.substitute] can work on it regardless.
     */
    private fun readVariables(intent: Intent): Map<String, String> {
        val out = HashMap<String, String>()
        for (key in listOf(PluginContract.EXTRA_VARIABLES, PluginContract.EXTRA_VARIABLES_LEGACY)) {
            val raw = intent.extras?.let { extras ->
                @Suppress("DEPRECATION")
                runCatching { extras.get(key) }.getOrNull()
            } ?: continue
            when (raw) {
                is android.os.Bundle -> {
                    // Bundle.get works on a real phone; keySet is not reliable
                    // in Robolectric, but this code runs on the device.
                    val keys = runCatching { raw.keySet() }.getOrNull().orEmpty()
                    for (name in keys) {
                        val value = runCatching { raw.get(name) }.getOrNull()
                            ?: runCatching { raw.getString(name) }.getOrNull()
                        if (value != null) out[PluginContract.normalise(name)] = value.toString()
                    }
                }
                is Map<*, *> -> for ((k, v) in raw) {
                    if (k is String && v != null) out[PluginContract.normalise(k)] = v.toString()
                }
                is Array<*> -> for (item in raw) {
                    // Some hosts send "NAME=value" strings.
                    val text = item?.toString() ?: continue
                    val at = text.indexOf('=')
                    if (at > 0) out[PluginContract.normalise(text.substring(0, at))] = text.substring(at + 1)
                }
            }
        }
        return out
    }

    /** The whole of the Query action: resolve the input with Tasker's
     *  variables, look it up in our contact copy, and return its fields. */
    internal fun queryVariables(context: Context, config: PluginContract.Config, intent: Intent): Bundle {
        val passed = readVariables(intent)
        val query = PluginContract.substitute(config.callNumber, passed)
        val contact = ContactDatabase.lookup(context, query)
        Log.i(TAG, "tasker: query [$query] found=${contact != null}")
        return ContactDatabase.variablesBundle(contact)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != PluginContract.ACTION_FIRE) return
        val app = context.applicationContext
        val bundle: Bundle = intent.getBundleExtra(PluginContract.EXTRA_BUNDLE) ?: run {
            return
        }
        val rawConfig = bundle.getString(PluginContract.FIELD_CONFIG)
        val config = PluginContract.Config.parse(rawConfig) ?: run {
            return
        }

        // Query is small and must be over before Tasker starts the next
        // action: a coroutine plus a completion intent raced the following
        // action, so the variables were set too late (or not at all on a
        // second run). Answer in onReceive, through both result extras and
        // a completion intent if the host supplied one.
        if (config.kind == PluginContract.KIND_QUERY) {
            val vars = queryVariables(app, config, intent)
            val extras = runCatching { getResultExtras(true) }.getOrNull() ?: Bundle()
            TaskerResult.addVariables(extras, vars)
            runCatching { setResultExtras(extras) }
            if (TaskerResult.hasCompletion(intent)) {
                TaskerResult.finish(app, intent, TaskerResult.OK, vars)
            }
            if (isOrderedBroadcast) runCatching { setResultCode(TaskerResult.OK) }
            return
        }

        val pending = goAsync()
        val ordered = isOrderedBroadcast
        // The completion intent is the host's promise to accept a later
        // result. Capability flags are not always present on a fire intent,
        // so asking about them here silently dropped the variables.
        val completion = TaskerResult.hasCompletion(intent)
        if (completion && ordered) setResultCode(TaskerResult.PENDING)
        work.launch {
            var variables: Bundle? = null
            try {
                variables = when (config.kind) {
                    PluginContract.KIND_MAIN -> {
                        main(app, config)
                        null
                    }
                    PluginContract.KIND_ANSWER -> answerNow(app, config, intent)
                    PluginContract.KIND_CALL -> callNow(app, config, intent)
                    else -> null
                }
            } catch (e: Exception) {
                Log.w(TAG, "tasker: the action failed", e)
                OneShot.clear()
            } finally {
                try {
                    // Every action told Tasker PENDING must be finished, even
                    // the ones with no variables. Leaving an answering action
                    // pending made Tasker abandon it before the call was taken.
                    if (completion) {
                        TaskerResult.finish(app, intent, TaskerResult.OK, variables)
                    } else if (ordered && variables != null) {
                        // Also send them in the result for a host that
                        // waits without a completion intent.
                        TaskerResult.addVariables(getResultExtras(true), variables)
                    }
                } finally {
                    pending.finish()
                }
            }
        }
    }

    /** Calling Machine: place a call now, with this action's greeting and
     *  duration. Nothing in the app's own calling settings changes. */
    private suspend fun callNow(context: Context, config: PluginContract.Config, intent: Intent): Bundle? {
        var effective = config
        var profilePcm: ByteArray? = null
        var delayMs = 0L
        val id = config.callProfileId
        if (id.isNotBlank() && id != PluginContract.PROFILE_CUSTOM) {
            val profile = CallingProfiles.get(context, id)
            if (profile == null) {
                Log.w(TAG, "tasker: calling machine profile $id no longer exists")
                return null
            }
            if (profile.whenMode == "date") {
                // An absolute time means nothing when an action runs later.
                Log.w(TAG, "tasker: a picked date and time is not supported by the action")
                return null
            }
            delayMs = when (profile.whenMode) {
                "minutes" -> (profile.delayAmount.toLongOrNull() ?: 0L) * 60_000L
                "seconds" -> (profile.delayAmount.toLongOrNull() ?: 0L) * 1_000L
                else -> 0L // "tasker" - place the call as the action fires
            }.coerceAtLeast(0L)
            profilePcm = CallingGreetings.pcm(context, profile.id)
            // Use the profile's values as they are now, not a copy made when
            // the action was edited: changing a field in the editor would have
            // switched the dropdown back to Custom anyway.
            effective = config.copy(
                callNumber = profile.number,
                callDuration = profile.duration,
                callDelayMs = profile.greetingDelayMs,
                greetingText = profile.text,
                audioPath = profile.audioPath,
                voiceId = profile.voiceId,
            )
        }
        // Relative times start when the action runs, not when it was saved.
        if (delayMs > 0L) delay(delayMs)
        val variables = readVariables(intent)
        val number = PluginContract.substitute(effective.callNumber, variables)
        if (number.isBlank()) {
            Log.w(TAG, "tasker: calling machine had no number")
            return null
        }
        val text = PluginContract.substitute(effective.greetingText, variables)
        val audio = PluginContract.substitute(effective.audioPath, variables)
        CallingGreetings.begin()
        // A Tasker action cannot make a recording; only a chosen profile's
        // existing one is used.
        val recordedPcm = if (effective.greetingKind == PluginContract.GREETING_RECORD) profilePcm else null
        val pcm = recordedPcm ?: greetingPcm(context, effective, text, audio)
            ?: Greeting.file(context).takeIf { it.isFile && it.length() > 0 }?.readBytes()
        if (pcm == null || pcm.isEmpty()) {
            CallingGreetings.end()
            Log.w(TAG, "tasker: calling machine had no greeting for $number")
            return null
        }
        CaptureDaemon.uploadGreeting(context, pcm)
        val seconds = when (effective.callDuration) {
            "none" -> 0
            "message" -> pcm.size.toLong().div(2 * Greeting.RATE).toInt().coerceAtLeast(1)
            else -> effective.callDuration.toIntOrNull() ?: 60
        }
        CallingMark.mark(context)
        val state = runCatching {
            CaptureDaemon.callNow(context, number, seconds, effective.callDelayMs)
        }.getOrNull()
        Log.i(TAG, "tasker: call now -> $number, $state, ${seconds}s")
        // Put the app's answering greeting back on the recorder afterwards,
        // unless a newer call has armed a greeting of its own by then.
        CallingGreetings.scheduleRestore(context, seconds)
        return null
    }

    private suspend fun main(context: Context, config: PluginContract.Config) {
        if (config.revert) {
            Temporary.revertMain(context)
            return
        }
        Temporary.snapshotMain(context)
        RecorderSwitch.turnInBackground(context, config.mainOn)
    }

    /** Answer the ringing call now, with the config's values, once. Nothing
     *  here writes the app's answering settings. */
    private suspend fun answerNow(context: Context, config: PluginContract.Config, intent: Intent): Bundle? {
        // A second fire supersedes the first: clear any earlier one-shot.
        OneShot.clear()

        var effective = config
        var profilePcm: ByteArray? = null
        val id = config.answerProfileId
        if (id.isNotBlank() && id != PluginContract.PROFILE_CUSTOM) {
            val profile = AnswerProfiles.get(context, id)
            if (profile == null) {
                Log.w(TAG, "tasker: answering machine profile $id no longer exists")
                return null
            }
            profilePcm = AnswerGreetings.pcm(context, profile.id)
            effective = config.copy(
                delay = profile.delay.toString(),
                dnd = if (profile.dndShort) PluginContract.Dnd.SHORT.wire else PluginContract.Dnd.SAME.wire,
                longest = profile.longest.toString(),
                greetingText = profile.text,
                audioPath = profile.audioPath,
                voiceId = profile.voiceId,
            )
        }

        // Tasker normally substitutes variables in the stored bundle before
        // firing, so the greeting text is already "Battery 49" here. The
        // variables bundle is only a fallback for hosts that pass values
        // separately; read it too so neither path can leave a %name behind.
        val variables = readVariables(intent)
        val text = PluginContract.substitute(effective.greetingText, variables)
        val audio = PluginContract.substitute(effective.audioPath, variables)
        if (text.isNotBlank()) NotifyPrefs.setLastGreetingText(context, text)

        // The capsule chosen in the edit screen says which greeting this
        // action uses, even when the other field also holds a value. It is
        // uploaded for this call only; the app's own greeting is left alone.
        // A Tasker action cannot make a recording; only a chosen profile's
        // existing one is used.
        val recordedPcm = if (effective.greetingKind == PluginContract.GREETING_RECORD) profilePcm else null
        // Fork: a spoken greeting is synthesized by TTS (~0.5s). Synthesizing
        // it before accepting loses a race with the dialer's ringing manager,
        // which starts its own ringtone+vibration ~0.4s after the call is
        // answered externally and then plays for the whole call (measured
        // 2026-12-31). Accept first; synthesize during the daemon's
        // greeting-delay window (>=1.5s) and upload before it plays.
        // File greetings are fast reads and keep the original order.
        val spokenTextFirst = recordedPcm == null &&
            effective.greetingKind == PluginContract.GREETING_TEXT && text.isNotBlank()
        // Prerecorded cache hit: upload instantly, before accepting.
        val cachedPcm = if (spokenTextFirst) {
            cachedGreeting(context, text, effective.voiceId)
        } else null
        var pcm: ByteArray? = cachedPcm ?: recordedPcm
        if (pcm == null && !spokenTextFirst) {
            // File/recorded greetings decode fast normally, but a hung
            // decode must never stall the accept (measured 2026-12-31: a
            // MediaStore WAV decode never returned and the call rang out).
            // Bound the pre-accept attempt; anything unfinished finishes
            // after accepting, inside the greeting-delay window.
            pcm = withTimeoutOrNull(700) { greetingPcm(context, effective, text, audio) }
        }
        val acceptFirst = pcm == null
        if (pcm != null) {
            runCatching { CaptureDaemon.uploadGreeting(context, pcm) }
        } else {
            // The daemon machine refuses to answer with no greeting stored
            // ("no greeting here - not answering", measured 2026-12-31).
            // Park a second of silence so it answers; the real greeting
            // replaces it inside the greeting-delay window.
            runCatching { CaptureDaemon.uploadGreeting(context, ByteArray(48000 * 2)) }
        }

        // A profile may hold any positive number; the old sentinel and a
        // Tasker variable still follow the app's current setting.
        // Fork requirement: answer immediately, no ring delay (the config's
        // delay is parsed for compatibility but deliberately not honoured).
        val delay = 0
        val dnd = PluginContract.resolveDnd(effective.dnd, AnsweringMachine.realDndShort(context))
        val longest = effective.longest.toIntOrNull()?.takeIf { it >= 0 }
            ?: PluginContract.resolveLongest(effective.longest, AnsweringMachine.realLongest(context))

        // Remember why Call Valet fired this, for the saved recording's name.
        if (effective.reason.isNotBlank()) {
            Prefs.of(context).edit()
                .putString("intercept_reason", effective.reason)
                .putLong("intercept_reason_at", System.currentTimeMillis())
                .apply()
        }

        OneShot.start(
            OneShot.Values(
                enabled = true,
                delay = delay,
                dndShort = dnd,
                longest = longest,
                greeting = pcm,
                firedAt = SystemClock.elapsedRealtime(),
            ),
        )

        // The dedicated 'M' command accepts the ring in progress at once,
        // even though the app's own machine was off when the ring began (the
        // ordinary 'Y' go-ahead would be ignored as refused in that case).
        val state = runCatching { CaptureDaemon.answerNow(context, longest) }.getOrNull()
        Log.i(TAG, "tasker: answer now -> $state")

        if (state == null || state == "GO none") {
            // No recorder, or no call: nothing to revert, leave no override.
            clearOneShot(context)
            return null
        }

        if (acceptFirst) {
            // Accepted already: finish the greeting inside the daemon's
            // greeting-delay window and refresh the one-shot with it. A
            // failed/hung file decode falls back to synthesizing the text.
            pcm = withTimeoutOrNull(8000) { greetingPcm(context, effective, text, audio) }
                ?: if (text.isNotBlank()) {
                    withTimeoutOrNull(8000) { GreetingMaker.make(context, text, effective.voiceId) }
                } else null
            if (pcm != null) {
                if (text.isNotBlank()) storeGreeting(context, text, effective.voiceId, pcm)
                runCatching { CaptureDaemon.uploadGreeting(context, pcm) }
                OneShot.start(
                    OneShot.Values(
                        enabled = true,
                        delay = delay,
                        dndShort = dnd,
                        longest = longest,
                        greeting = pcm,
                        firedAt = SystemClock.elapsedRealtime(),
                    ),
                )
            }
        }

        // Watch for the call ending, then put the daemon back on the real
        // settings and the app's real greeting. The timeout is a guard for a
        // call that never reports an end.
        val fired = SystemClock.elapsedRealtime()
        work.launch {
            while (OneShot.isActive() && SystemClock.elapsedRealtime() - fired < TIMEOUT_MS) {
                delay(500)
            }
            if (OneShot.isActive()) clearOneShot(context)
        }
        return null
    }
}
