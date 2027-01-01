package com.walker.callanswer.ui

import android.content.Intent
import android.provider.Settings
import android.net.Uri
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.walker.callanswer.BuildConfig
import com.walker.callanswer.NotifyPrefs
import com.walker.callanswer.R
import com.walker.callanswer.answering.VoiceOption
import com.walker.callanswer.capture.CaptureDaemon
import com.walker.callanswer.capture.RecordingMode
import com.walker.callanswer.recordings.RecordingStore
import com.walker.callanswer.recorder.DaemonClient
import com.walker.callanswer.recorder.RecorderLifecycle
import com.walker.callanswer.setup.Setup
import com.walker.callanswer.system.ShizukuShell
import com.walker.callanswer.update.Updater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withTimeoutOrNull
import android.speech.tts.Voice
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class RecItem(val name: String, val date: String, val uri: String)

/**
 * The fork's whole interface: recorder/Shizuku status, notification switches,
 * recordings, About and the updater. Answering itself is triggered by Call
 * Valet (or a Tasker action) — there is nothing else to configure here.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun MinimalScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var daemonRunning by remember { mutableStateOf(false) }
    var daemonPort by remember { mutableStateOf(DaemonClient.port(context)) }
    var shizukuReady by remember { mutableStateOf(ShizukuShell.ready(context)) }
    var master by remember { mutableStateOf(NotifyPrefs.masterEnabled(context)) }
    var callEnded by remember { mutableStateOf(NotifyPrefs.callEndedPref(context)) }
    var problems by remember { mutableStateOf(NotifyPrefs.problemsPref(context)) }
    var notifyMessage by remember { mutableStateOf(NotifyPrefs.notifyMessageEnabled(context)) }
    var recordings by remember { mutableStateOf<List<RecItem>>(emptyList()) }
    var starting by remember { mutableStateOf(false) }
    var granting by remember { mutableStateOf(false) }
    var autoPassed by remember { mutableStateOf(NotifyPrefs.autoRecordPassed(context)) }
    var checking by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var voices by remember { mutableStateOf<List<VoiceOption>>(emptyList()) }
    var greetingVoice by remember { mutableStateOf(NotifyPrefs.greetingVoice(context)) }
    var voiceMenuOpen by remember { mutableStateOf(false) }
    var updateInfo by remember { mutableStateOf<Updater.Release?>(null) }
    var showUpdate by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            val snapshot = withContext(Dispatchers.IO) {
                Pair(
                    CaptureDaemon.isRunningConfirmed(context),
                    ShizukuShell.ready(context),
                )
            }
            daemonRunning = snapshot.first
            shizukuReady = snapshot.second
            daemonPort = DaemonClient.port(context)
            delay(3000)
        }
    }

    LaunchedEffect(Unit) {
        recordings = withContext(Dispatchers.IO) { loadRecordings(context) }
    }

    LaunchedEffect(Unit) {
        voices = withContext(Dispatchers.IO) { loadAllVoices(context) }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Walker Call Answer", style = MaterialTheme.typography.headlineLarge)

        // Recorder + Shizuku status.
        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Recorder", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Automatic recording is off — only calls answered at Call Valet's request are recorded.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Record calls that pass screening", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Answered calls Call Valet let through record automatically; turning this off leaves only intercepted recordings.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = autoPassed, onCheckedChange = { on ->
                        autoPassed = on
                        NotifyPrefs.setAutoRecordPassed(context, on)
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                RecordingMode.set(
                                    context,
                                    if (on) RecordingMode.AUTOMATIC else RecordingMode.ON_DEMAND,
                                )
                                runCatching { CaptureDaemon.pushMode(context) }
                            }
                        }
                    })
                }
                Text(
                    if (daemonRunning) "Daemon running on port $daemonPort"
                    else "Daemon not running",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    if (shizukuReady) "Shizuku ready" else "Shizuku not ready — grant permission or open Shizuku",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        when {
                            ShizukuShell.ready(context) ->
                                Toast.makeText(context, "Shizuku already granted", Toast.LENGTH_SHORT).show()
                            !ShizukuShell.binderAvailable() ->
                                Toast.makeText(context, "Shizuku server not running — open Shizuku to start it", Toast.LENGTH_LONG).show()
                            else -> {
                                ShizukuShell.requestPermission()
                                Toast.makeText(context, "Approve the Shizuku dialog", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }, modifier = Modifier.weight(1f)) {
                        Text("Grant Shizuku")
                    }
                    OutlinedButton(modifier = Modifier.weight(1f), onClick = {
                        val launch = context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                        if (launch != null) context.startActivity(launch)
                        else Toast.makeText(context, "Shizuku app not found", Toast.LENGTH_SHORT).show()
                    }) { Text("Open Shizuku") }
                }
                Button(
                    enabled = !granting,
                    onClick = {
                        granting = true
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                runCatching {
                                    ShizukuShell.exec(SUITE_GRANT_CHAIN)
                                }
                            }
                            granting = false
                            Toast.makeText(
                                context,
                                if (result.isSuccess) "All Walker permissions granted"
                                else "Grant-all failed — is Shizuku granted?",
                                Toast.LENGTH_LONG,
                            ).show()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (granting) CircularProgressIndicator(Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Grant all permissions (suite)")
                }
                if (!daemonRunning) {
                    Button(
                        enabled = !starting,
                        onClick = {
                            starting = true
                            scope.launch {
                                val result = withContext(Dispatchers.IO) { RecorderLifecycle.ensureRunning(context) }
                                starting = false
                                if (result.isSuccess) {
                                    Setup.markComplete(context)
                                    Toast.makeText(context, "Recorder started", Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(
                                        context,
                                        "Recorder did not start: ${result.exceptionOrNull()?.message ?: "unknown error"}",
                                        Toast.LENGTH_LONG,
                                    ).show()
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (starting) CircularProgressIndicator(Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Start recorder now")
                    }
                }
            }
        }

        // Notifications: suppressed unless you turn them on.
        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Notifications", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Off by default. When on, call-ended summaries and recording problems appear below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Show notifications", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Switch(checked = master, onCheckedChange = { on ->
                        master = on
                        NotifyPrefs.setMasterEnabled(context, on)
                    })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Call-ended summaries", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Switch(checked = callEnded, enabled = master, onCheckedChange = { on ->
                        callEnded = on
                        NotifyPrefs.setCallEndedEnabled(context, on)
                    })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Notify on new messages", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Shade alert when a caller leaves a message, even with notifications off above.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = notifyMessage,
                        onCheckedChange = { on ->
                            notifyMessage = on
                            NotifyPrefs.setNotifyMessageEnabled(context, on)
                        },
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Recording problems", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Switch(checked = problems, enabled = master, onCheckedChange = { on ->
                        problems = on
                        NotifyPrefs.setProblemsEnabled(context, on)
                    })
                }
            }
        }

        // Greeting voice (spoken-text greetings only).
        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Greeting voice", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Voice used when Call Valet sends a spoken greeting. " +
                        "The phone's TTS settings (Accessibility → Text-to-speech) supply the voices.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                androidx.compose.material3.ExposedDropdownMenuBox(
                    expanded = voiceMenuOpen,
                    onExpandedChange = { voiceMenuOpen = it },
                ) {
                    val selectedLabel = voices.firstOrNull { it.id == greetingVoice }?.label
                        ?: "English (US) default"
                    OutlinedTextField(
                        value = selectedLabel,
                        onValueChange = {},
                        readOnly = true,
                        singleLine = true,
                        trailingIcon = {
                            androidx.compose.material3.ExposedDropdownMenuDefaults.TrailingIcon(expanded = voiceMenuOpen)
                        },
                        modifier = Modifier.menuAnchor().fillMaxWidth(),
                    )
                    ExposedDropdownMenu(
                        expanded = voiceMenuOpen,
                        onDismissRequest = { voiceMenuOpen = false },
                    ) {
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text("English (US) default") },
                            onClick = {
                                greetingVoice = null
                                NotifyPrefs.setGreetingVoice(context, null)
                                voiceMenuOpen = false
                            },
                        )
                        voices.forEach { voice ->
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text(voice.label) },
                                onClick = {
                                    greetingVoice = voice.id
                                    NotifyPrefs.setGreetingVoice(context, voice.id)
                                    voiceMenuOpen = false
                                    Toast.makeText(context, "Greeting voice saved", Toast.LENGTH_SHORT).show()
                                    // Re-prerecord the greeting in the new voice now,
                                    // so the next call needs no synthesis.
                                    scope.launch(Dispatchers.IO) {
                                        runCatching {
                                            com.walker.callanswer.tasker.FireReceiver.prerecordLastWithVoice(context, voice.id)
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }

        // What this app is for.
        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
            Text(
                "Requires Call Valet. Walker Call Answer answers and records calls only when Call Valet's Assistant block (or a Tasker action you set up) asks it to — immediately, with no ring delay. It never answers on its own.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(16.dp),
            )
        }

        // Recordings.
        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Recordings", style = MaterialTheme.typography.titleMedium)
                if (recordings.isEmpty()) {
                    Text(
                        "None yet — answered calls will appear here (folder: Recordings/Walker Call Answer).",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    recordings.forEach { rec ->
                        Column(
                            Modifier.fillMaxWidth().clickable {
                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(Uri.parse(rec.uri), "audio/*")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                runCatching { context.startActivity(intent) }
                                    .onFailure { Toast.makeText(context, "No player found", Toast.LENGTH_SHORT).show() }
                            }.padding(vertical = 4.dp),
                        ) {
                            Text(rec.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                            Text(rec.date, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        AboutCard()

        OutlinedButton(
            enabled = !checking,
            onClick = {
                if (checking) return@OutlinedButton
                checking = true
                scope.launch {
                    val result = Updater.check(context)
                    checking = false
                    when (result) {
                        is Updater.Result.Available -> {
                            updateInfo = result.release
                            showUpdate = true
                        }
                        Updater.Result.Current ->
                            Toast.makeText(context, "You're on the latest version", Toast.LENGTH_SHORT).show()
                        Updater.Result.Unavailable ->
                            Toast.makeText(context, "Update check failed", Toast.LENGTH_LONG).show()
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (checking) "Checking…" else "Check for updates")
        }
        Spacer(Modifier.height(16.dp))
    }

    val info = updateInfo
    if (showUpdate && info != null) {
        AlertDialog(
            onDismissRequest = { showUpdate = false },
            title = { Text("Update available v" + info.version) },
            text = { Text(info.notes) },
            confirmButton = {
                TextButton(
                    enabled = !downloading,
                    onClick = {
                        downloading = true
                        scope.launch {
                            val apk = Updater.download(context, info) {}
                            downloading = false
                            if (apk != null) {
                                showUpdate = false
                                runCatching {
                                    if (!Updater.canInstall(context)) Updater.askToInstall(context)
                                    else Updater.install(context, apk)
                                }.onFailure {
                                    Toast.makeText(context, "Update install failed", Toast.LENGTH_LONG).show()
                                }
                            } else {
                                Toast.makeText(context, "Update download failed", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                ) { Text(if (downloading) "Downloading update…" else "Install update") }
            },
            dismissButton = {
                TextButton(enabled = !downloading, onClick = { showUpdate = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }
}

private fun loadRecordings(context: android.content.Context): List<RecItem> {
    val folder = RecordingStore.relativePath()
    val projection = arrayOf(
        MediaStore.Audio.Media._ID,
        MediaStore.Audio.Media.DISPLAY_NAME,
        MediaStore.Audio.Media.DATE_ADDED,
    )
    val uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    val items = mutableListOf<RecItem>()
    runCatching {
        context.contentResolver.query(
            uri,
            projection,
            "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?",
            arrayOf("$folder%"),
            "${MediaStore.Audio.Media.DATE_ADDED} DESC",
        )?.use { cursor ->
            val fmt = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
            while (cursor.moveToNext() && items.size < 15) {
                val id = cursor.getLong(0)
                val name = cursor.getString(1).orEmpty()
                val addedSec = cursor.getLong(2)
                val contentUri = Uri.withAppendedPath(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id.toString())
                items += RecItem(name, fmt.format(Date(addedSec * 1000)), contentUri.toString())
            }
        }
    }
    return items
}

@Composable
private fun AboutCard() {
    val context = LocalContext.current
    val tagline = remember {
        val synonyms = listOf("awesome", "brilliant", "fantastic", "superb", "ace", "neat", "sweet", "stellar", "classy", "wonderful")
        "Walker Call Answer is really ${synonyms.random()}"
    }
    Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Walker Call Answer v${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.headlineSmall)
            Text(tagline, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Image(
                painter = painterResource(R.drawable.avatar),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
            )
            Text("Developed by John Walker", style = MaterialTheme.typography.titleSmall)
            Text(
                "Requires Call Valet (Assistant block type) to trigger answers. " +
                    "Forked from AM Call Assistant, itself a fork of JemRec by Yevhen Yemchynskyi — Apache-2.0; daemon and answering code retained under that license.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LinkRow("Walker Climate") { openUrl(context, "https://github.com/johnwalk61/walker-climate/releases") }
            LinkRow("Walker Capsule") { openUrl(context, "https://github.com/johnwalk61/walker-capsule/releases") }
            LinkRow("FrigDroid") { openUrl(context, "https://github.com/johnwalk61/frig-droid/releases") }
            LinkRow("Call Valet") { openUrl(context, "https://github.com/johnwalk61/call-valet/releases") }
            LinkRow("Walker PKM") { openUrl(context, "https://github.com/johnwalk61/walker-pkm/releases") }
        }
    }
}

@Composable
private fun LinkRow(label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick) { Text(label) }
}

private fun openUrl(context: android.content.Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}


/**
 * One-tap suite grants via Shizuku shell: every Walker app's declared runtime
 * permissions, cross-app first (`;`-joined so a missing app no-ops), own
 * package last. Mirrors the Grant-all chains in Walker Climate/Capsule.
 */
private const val SUITE_GRANT_CHAIN =
    "pm grant com.walker.walkercapsule android.permission.POST_NOTIFICATIONS; " +
    "pm grant com.walker.walkercapsule android.permission.READ_CALENDAR; " +
    "pm grant com.walker.walkercapsule android.permission.READ_CONTACTS; " +
    "pm grant com.walker.walkercapsule android.permission.READ_CALL_LOG; " +
    "pm grant com.walker.walkercapsule android.permission.WRITE_CALL_LOG; " +
    "pm grant com.walker.walkercapsule android.permission.BLUETOOTH_CONNECT; " +
    "pm grant com.walker.walkercapsule android.permission.ACCESS_LOCAL_NETWORK; " +
    "pm grant com.walker.walkercapsule android.permission.WRITE_SECURE_SETTINGS; " +
    "pm grant com.walker.walkerclimate android.permission.POST_NOTIFICATIONS; " +
    "pm grant com.walker.walkerclimate android.permission.ACCESS_COARSE_LOCATION; " +
    "pm grant com.walker.walkerclimate android.permission.ACCESS_FINE_LOCATION; " +
    "pm grant com.walker.walkerclimate android.permission.ACCESS_BACKGROUND_LOCATION; " +
    "pm grant com.walker.walkerclimate android.permission.CAMERA; " +
    "pm grant com.walker.walkerfrigdroid android.permission.ACCESS_LOCAL_NETWORK; " +
    "pm grant com.walker.walkerfrigdroid android.permission.RECORD_AUDIO; " +
    "pm grant com.walker.callvalet android.permission.ANSWER_PHONE_CALLS; " +
    "pm grant com.walker.callvalet android.permission.POST_NOTIFICATIONS; " +
    "pm grant com.walker.callvalet android.permission.READ_CALENDAR; " +
    "pm grant com.walker.callvalet android.permission.READ_CALL_LOG; " +
    "pm grant com.walker.callvalet android.permission.READ_CONTACTS; " +
    "pm grant com.walker.callvalet android.permission.READ_PHONE_NUMBERS; " +
    "pm grant com.walker.callvalet android.permission.READ_PHONE_STATE; " +
    "pm grant com.walker.callvalet android.permission.READ_SMS; " +
    "pm grant com.walker.callvalet android.permission.RECEIVE_MMS; " +
    "pm grant com.walker.callvalet android.permission.RECEIVE_SMS; " +
    "pm grant com.walker.callvalet android.permission.SEND_SMS; " +
    "appops set com.walker.callvalet REQUEST_INSTALL_PACKAGES allow; " +
    "appops set com.walker.callvalet SCHEDULE_EXACT_ALARM allow; " +
    "pm grant com.walker.walkerinfo android.permission.POST_NOTIFICATIONS; " +
    "pm grant com.walker.walkerinfo android.permission.READ_CONTACTS; " +
    "pm grant com.walker.walkerinfo com.walker.walkerclimate.permission.READ_WEATHER; " +
    "appops set com.walker.walkerinfo REQUEST_INSTALL_PACKAGES allow; " +
    "pm grant com.walker.walkerpkm android.permission.RECORD_AUDIO; " +
    "appops set com.walker.walkerpkm REQUEST_INSTALL_PACKAGES allow; " +
    "pm grant com.walker.callanswer android.permission.POST_NOTIFICATIONS; " +
    "pm grant com.walker.callanswer android.permission.READ_PHONE_STATE; " +
    "pm grant com.walker.callanswer android.permission.READ_CALL_LOG; " +
    "pm grant com.walker.callanswer android.permission.READ_CONTACTS; " +
    "pm grant com.walker.callanswer android.permission.READ_MEDIA_AUDIO; " +
    "pm grant com.walker.callanswer android.permission.READ_EXTERNAL_STORAGE; " +
    "pm grant com.walker.callanswer android.permission.WRITE_EXTERNAL_STORAGE; " +
    "pm grant com.walker.callanswer android.permission.WRITE_SECURE_SETTINGS; " +
    "appops set com.walker.callanswer POST_NOTIFICATION allow; " +
    "appops set com.walker.callanswer REQUEST_INSTALL_PACKAGES allow"


/** Every voice the TTS engine offers (online + offline), system default first, with readable labels. */
private suspend fun loadAllVoices(context: android.content.Context): List<VoiceOption> =
    withContext(Dispatchers.IO) {
        val ready = kotlinx.coroutines.CompletableDeferred<Boolean>()
        val tts = android.speech.tts.TextToSpeech(context.applicationContext) { status ->
            ready.complete(status == android.speech.tts.TextToSpeech.SUCCESS)
        }
        try {
            if (withTimeoutOrNull(8000) { ready.await() } != true) return@withContext emptyList()
            val all = runCatching { tts.voices.orEmpty() }.getOrDefault(emptySet())
            val defaultName = runCatching { tts.defaultVoice?.name }.getOrNull()
            all.sortedWith(
                compareBy<Voice>(
                    { if (it.name == defaultName) 0 else 1 },
                    { it.locale.displayName },
                    { it.name },
                ),
            ).map { voice ->
                // Gender-first labels: Google voice ids encode it
                // (en-us-x-tpf#female_1-local); leading with it keeps the
                // distinguishing part visible even when the field truncates.
                val genderMatch = Regex("#(female|male)_(\\d+)").find(voice.name)
                val gender = genderMatch?.let { match ->
                    match.groupValues[1].replaceFirstChar { it.uppercase() } + " " + match.groupValues[2]
                }
                val engine = Regex("-x-([a-z]+)").find(voice.name)?.groupValues?.get(1)
                val kind = if (voice.isNetworkConnectionRequired) "online" else "on-device"
                val fallbackTail = voice.name.substringAfter("-x-", voice.name)
                    .replace('#', ' ').replace('-', ' ').replace("_", " ")
                val label = listOfNotNull(
                    if (voice.name == defaultName) "System default" else null,
                    gender,
                    voice.locale.displayName,
                    kind,
                    engine?.let { "voice $it" } ?: fallbackTail.takeIf { gender == null },
                ).joinToString(" · ")
                VoiceOption(voice.name, label)
            }
        } finally {
            runCatching { tts.shutdown() }
        }
    }
