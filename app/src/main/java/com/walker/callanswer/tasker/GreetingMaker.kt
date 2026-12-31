package com.walker.callanswer.tasker

import android.content.Context
import android.util.Log
import com.walker.callanswer.answering.AudioGreeting
import com.walker.callanswer.answering.Greeting
import com.walker.callanswer.answering.GreetingSpeaker
import com.walker.callanswer.answering.TextToSpeechGreeting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Turns typed words into the PCM the recorder plays, off the main thread,
 * using the same engine and the same path a written greeting in the app uses.
 * Kept out of the screen so a Tasker action can use it too.
 */
object GreetingMaker {
    private const val TAG = "AMCallAssistant"

    /** An audio file as the greeting: its path may hold a Tasker variable that
     *  has already been replaced before the action fired. */
    suspend fun fromAudio(context: Context, path: String): ByteArray? {
        if (path.isBlank()) return null
        return runCatching {
            AudioGreeting.pcm(context.applicationContext, AudioGreeting.uri(path))
        }.onFailure { Log.w(TAG, "tasker: the audio greeting could not be read", it) }.getOrNull()
    }

    suspend fun make(context: Context, text: String, voiceId: String?): ByteArray? {
        if (text.isBlank()) return null
        val speaker: GreetingSpeaker = TextToSpeechGreeting(context.applicationContext)
        try {
            val voices = runCatching { speaker.voices() }.getOrDefault(emptyList())
            val prefVoice = com.walker.callanswer.NotifyPrefs.greetingVoice(context)
            // Fallback order: config voice, picker choice, English (US) voice
            // (the phone's own default may be another locale's novelty voice),
            // then null = the engine's default voice.
            val enUs = voices.filter { it.label.startsWith("English (United States)") }
            val chosen = voiceId?.takeIf { it.isNotEmpty() && it != PluginContract.DEFAULT }
                ?.let { id -> voices.firstOrNull { it.id == id } }
                ?: voices.firstOrNull { it.id == prefVoice }
                ?: enUs.firstOrNull { it.id.contains("female", ignoreCase = true) }
                ?: enUs.firstOrNull()
            val pcm = speaker.speak(text, chosen?.id)
            return when (val processed = withContext(Dispatchers.Default) { Greeting.process(pcm) }) {
                is Greeting.Take.Usable -> processed.pcm
                else -> {
                    Log.w(TAG, "tasker: the typed greeting had no usable speech")
                    null
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "tasker: text to speech failed for the greeting", e)
            return null
        } finally {
            speaker.close()
        }
    }
}
