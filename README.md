# Walker Call Answer

A stripped fork of [AM Call Assistant](https://github.com/adiraimaji/AMCallAssistant)
(Apache-2.0; itself a fork of [JemRec](https://github.com/jemcik/JemRec) by
Yevhen Yemchynskyi) that does exactly one job: **answer and record calls at
Call Valet's request.**

It is the answering/recording companion for
[Call Valet](https://github.com/johnwalk61/call-valet): Call Valet's Assistant
block type fires its one-shot answering action, Walker Call Answer accepts the
ring immediately (no delay), plays the configured greeting (silent, spoken
text, or audio file), and records the call. A Tasker one-shot action works too.

It never answers on its own: automatic recording ("record every call") is
locked off, and there are no auto-answer rules, messenger recording, profiles
or prompts.

## Notifications

Off by default, configurable in the one settings screen:

- Master "Show notifications" switch (default **off**) gates every notice.
- When off, the during-call foreground-service notice is deferred and
  detached — nothing appears.
- Separate sub-switches for call-ended summaries (default off) and recording
  problems when the master is on.
- A dedicated **"Notify on new messages"** toggle posts a shade-only alert
  (low-importance channel, no popup) when a caller leaves a message on an
  intercepted call — even with the master switch off.

## Answering details

- Pickup is instant; during interceptions all notices are suppressed
  (hidden foreground-service channel), so nothing shows in the shade.
- The greeting starts in a quiet gap after pickup (tone-aware wait for
  carrier ringback, capped), the ringtone/vibration is silenced right
  after accepting, and incoming audio mode is held for capture then
  released at hangup.
- Spoken greetings are prerecorded and cached per (text, voice) — by Call
  Valet at entry time and by this app on first use — so no synthesis
  latency sits on the call path. Changing the voice re-prerecords at once.
- Answered calls that pass Call Valet screening can record automatically
  ("Record calls that pass screening", on by default); intercepted calls
  always record, tagged with the filter reason that caught them.

## Setup

Shizuku only (the wireless-debugging pairing route was stripped). Grant
Shizuku permission from the app's status card, then start the recorder. The
shell-side daemon (`shellserver/`, built by the app's Gradle build with
JDK 21) listens on loopback port 29472 by default and steps aside to the next
free port if a foreign daemon holds it, so it can coexist with AM Call
Assistant during transition.

Recordings are saved to `Recordings/Walker Call Answer` and listed in-app.

## Attribution

Licensed Apache-2.0 — see `LICENSE` and `NOTICE.md`. The daemon and answering
core are retained from AM Call Assistant / JemRec under that license; this
fork strips the UI and features down to Call Valet-triggered answering,
rebrands the app, and adds the notification defaults above.

Part of the Walker app suite (Climate, Capsule, FrigDroid, Call Valet, PKM).
