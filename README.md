<div align="center">

<img src="docs/icon.png" width="96" alt="ReplayEar icon">

# ReplayEar

### The "dashcam" for conversations. Never ask *"wait, what were we just talking about?"* again.

ReplayEar keeps the last few minutes of audio in your phone's memory. When you need it, one tap saves it, so you can replay what was just said.

![Platform](https://img.shields.io/badge/platform-Android-3DDC84?logo=android&logoColor=white)
![Language](https://img.shields.io/badge/language-Kotlin-7F52FF?logo=kotlin&logoColor=white)
![UI](https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?logo=jetpackcompose&logoColor=white)
![Min SDK](https://img.shields.io/badge/minSdk-26-blue)
![Status](https://img.shields.io/badge/status-MVP-orange)

<br>

<img src="docs/screenshot-main.jpg" width="280" alt="ReplayEar main screen: listening, buffer meter, save button and a saved clip">

</div>

---

## 💡 The idea

Tools like NVIDIA Instant Replay and AMD ReLive let you save the last few minutes of your *screen* after something great happens. ReplayEar does the same for *sound*.

You are in a conversation. Someone says something, the topic drifts, and suddenly nobody remembers what was said. Open ReplayEar (or tap the Quick Settings tile) and the last few minutes are right there, ready to replay.

**Nothing is stored unless you choose to save it.** The rolling audio lives only in RAM and is constantly overwritten.

## ✨ Features

| | Feature | Details |
|---|---|---|
| 🔁 | **Rolling buffer** | Continuously keeps only the last *N* minutes of audio in memory |
| ⏱️ | **Adjustable length** | Choose 1, 2, 3, 5 or 10 minutes, or set any custom length from 1 to 20 minutes |
| 💾 | **One-tap save** | Save the buffer as a playable `.wav` clip from the app or the notification |
| ⚡ | **Quick Settings tile** | Save a clip from the notification shade without opening the app |
| 🔔 | **Foreground service** | A visible notification while listening, with *Save* and *Stop* actions |
| 📂 | **Clip library** | Play back or delete saved clips inside the app |
| ▶️ | **Built-in player** | Seek bar, pause and resume, 10-second skip back and forward, and 1x / 1.5x / 2x speed |
| 📤 | **Share and export** | Share a clip to any app, or copy it to `Downloads/ReplayEar`, only when you choose |
| ✂️ | **Trim clips** | Pick a start and end on a waveform, preview the selection, then save it as a new clip or replace the original |
| 📊 | **Live buffer meter** | See at a glance how much audio is currently held |
| ⏰ | **Scheduled reminder** | Pick a time and days. A notification appears with a one-tap **Start listening** button |
| 🔍 | **Peek and pick** | Open a frozen copy of the live buffer as a waveform, drag a range, play it from memory, and save only that part. Nothing is written to storage until you tap Save |
| 💾 | **Auto-save** | While listening, save the new audio as a clip every 5 minutes to 1 hour. Auto-saved clips are deleted after 7 days |
| ⏲️ | **Auto-stop timer** | Listen for 30 minutes up to 8 hours, then stop on its own to save battery |
| 🔒 | **Private by design** | No network access, no accounts, no cloud. Everything stays on your phone |

## 🧠 How it works

```mermaid
flowchart LR
    MIC[🎤 Microphone] --> AR[AudioRecord<br/>16 kHz · mono · 16-bit]
    AR --> RB[(RingBuffer<br/>last N minutes in RAM)]
    RB -- "tap Save" --> SNAP[Snapshot<br/>oldest → newest]
    SNAP --> WAV[WavWriter]
    WAV --> FILE[📁 clip_YYYYMMDD_HHMMSS.wav]
    FILE --> UI[Clip list · Play · Delete]
```

1. A **foreground service** reads microphone audio in small chunks.
2. Each chunk goes into a **circular buffer**. When it is full, the oldest audio is overwritten.
3. When you tap **Save**, the buffer is copied in chronological order and written out as a standard WAV file.

**Why 16 kHz mono?** It is plenty for speech, and it keeps memory use tiny: roughly **1.9 MB per minute**, so a 3-minute buffer uses about **5.8 MB of RAM**.

## 🚀 Getting started

### Requirements

- [Android Studio](https://developer.android.com/studio) (current stable release)
- An Android phone running **Android 8.0 (API 26)** or newer, or an emulator
- A USB cable and **USB debugging** enabled on your phone (Settings → About phone → tap *Build number* 7 times → Developer options → USB debugging)

### Run it

```bash
git clone https://github.com/amitrockks/ReplayEar.git
cd ReplayEar
```

1. Open the folder in Android Studio and wait for the Gradle sync to finish.
2. Select your phone in the device dropdown.
3. Press **Run ▶**.

### Add the Quick Settings tile

1. Swipe down twice to open the full Quick Settings panel.
2. Tap the **pencil / edit** icon.
3. Drag **Save last clip** into the active tiles.

## 📱 Usage

1. Open the app and tap **Start listening**. Allow the microphone and notification permissions.
2. Pick how much audio to keep (1 to 10 minutes).
3. Go about your day. A notification shows that ReplayEar is listening.
4. When you need to catch up, tap **Save last N min** in the app, in the notification, or on the Quick Settings tile.
5. Open the app and tap **Play** on the new clip.

> **Tip:** When the app is stopped, the tile opens the app instead. Android only allows the microphone to start while an app is visible, so you press *Start listening* once per session.

## 🗂️ Project structure

```
app/src/main/
├── java/com/example/replayear/
│   ├── MainActivity.kt        # Compose UI: controls, length picker, clip list
│   ├── ScheduleSection.kt     # Reminder and auto-stop settings card
│   ├── Reminders.kt           # Alarm scheduling, reminder notification, boot receiver
│   ├── ScheduleMath.kt        # Pure logic: next reminder time, day masks, time labels
│   ├── PeekDialog.kt          # Peek and pick screen: waveform, range selection, preview, save
│   ├── MemoryPlayer.kt        # Plays raw audio straight from memory (AudioTrack), no file
│   ├── PcmTools.kt            # Pure logic: slice, waveform peaks, time labels, unique file names
│   ├── AutoSaveMath.kt        # Pure logic: what to auto-save, expiry of old auto-saves
│   ├── RecorderService.kt     # Foreground service: mic capture, save, notification
│   ├── RingBuffer.kt          # Thread-safe circular byte buffer
│   ├── WavWriter.kt           # Writes raw PCM to a playable .wav file
│   ├── WavTrimmer.kt          # Cuts a time range out of a clip, and computes the waveform
│   ├── SaveTileService.kt     # Quick Settings tile
│   ├── ClipExport.kt          # Share and save-to-Downloads helpers
│   └── ReplayEarTheme.kt      # Colors and typography (dark theme)
├── res/drawable/
│   └── ic_tile_mic.xml        # Tile icon
├── res/xml/
│   └── file_paths.xml         # FileProvider paths used for sharing
└── AndroidManifest.xml

app/src/test/java/com/example/replayear/
├── RingBufferTest.kt          # Unit tests for the circular buffer
├── WavTrimmerTest.kt          # Unit tests for trimming and waveform peaks
├── ScheduleMathTest.kt        # Unit tests for reminder timing, days, time zones and DST
├── PcmToolsTest.kt            # Unit tests for slicing, peaks, labels and file names
└── AutoSaveMathTest.kt        # Unit tests for auto-save slicing, expiry and gap warning
```

## 🧪 Testing

The core logic is covered by JUnit 4 tests that run on your computer, with no phone or emulator needed: 16 tests for `RingBuffer`, 20 for `WavTrimmer` (exact sample slicing, valid WAV headers, clamping, safe in-place replacement, and waveform peaks), 14 for `ScheduleMath` (next reminder time, chosen days, time zones and daylight-saving gaps), 15 for `AutoSaveMath` (no gaps or repeats between auto-saves, large counters, expiry of old auto-saves) and 18 for `PcmTools` (exact slicing, waveform peaks, labels, unique file names).

```bash
./gradlew test
```

Or in Android Studio: right-click `RingBufferTest` → **Run 'RingBufferTest'**. An HTML report is written to `app/build/reports/tests/testDebugUnitTest/index.html`.

| Area | What is checked |
|---|---|
| **Basics** | Empty buffer, partial fill, exact fill, snapshots are copies and don't consume the buffer |
| **Wrap-around** | Oldest bytes are dropped, and audio always comes back in chronological order |
| **Edge cases** | One write larger than the whole buffer, offset and length handling, zero or negative lengths, 1-byte capacity, zero capacity rejected |
| **Randomized** | 300 random writes (some larger than the buffer) compared against a simple "append, keep the last N bytes" model |
| **Concurrency** | One thread writes continuously while another takes snapshots. Every snapshot must be one unbroken run of data, never a half-written mix |

**Manual testing:** recording, saving and playback, saving a clip from the Quick Settings tile with the app closed, and a one-hour run with the screen locked, all on a Samsung phone. The service, notification and tile depend on the Android system, so they are checked on real devices rather than in unit tests.

## 🔐 Permissions

| Permission | Why it is needed |
|---|---|
| `RECORD_AUDIO` | To listen to the microphone |
| `FOREGROUND_SERVICE` | To keep listening while the app is in the background |
| `FOREGROUND_SERVICE_MICROPHONE` | Required by Android 14+ for a microphone foreground service |
| `POST_NOTIFICATIONS` | To show the "listening" and reminder notifications on Android 13+ |
| `SCHEDULE_EXACT_ALARM` | Optional. Lets the reminder fire at the exact minute. Without it, Android may delay it by a few minutes |
| `RECEIVE_BOOT_COMPLETED` | To set the next reminder again after the phone restarts. It does not start the microphone |

ReplayEar does **not** request internet access.

## ⚠️ Known limitations

- **Android restricts background microphone use.** Since Android 12 and 14, the app must be opened by you to start listening. After a reboot or if the system kills the service, reopen the app.
- **Aggressive battery managers** (Xiaomi, Oppo, Vivo, Realme, some Samsung) may stop the service. Set the app's battery usage to **Unrestricted** if that happens.
- **Phone and VoIP calls** can take over the microphone, so the buffer may go silent during a call.
- **Reminders can't start the microphone by themselves.** Android doesn't allow a microphone service to be created from the background, even by an exact alarm. The reminder shows a notification, and tapping **Start listening** in it begins listening.
- **Auto-save records everything while it is on**, so it adds up to about 2.7 GB a day if left running around the clock. That is why auto-saved clips expire after 7 days, and why it pairs well with the auto-stop timer.
- **Previewing in Peek and pick plays through the speaker, and the microphone can hear it.** Use headphones so the live buffer stays clean.
- **Buffer length, auto-stop and auto-save changes** apply the next time you start listening.
- Clips are saved as **uncompressed WAV**, which is simple and reliable but larger than compressed formats.

## 🗺️ Roadmap

- [ ] Long-running stability tests across phone brands
- [ ] Automatic recovery after interruptions such as calls
- [ ] Speech-to-text on saved clips. Google's on-device engine was tried, but its Hindi accuracy was too poor, so it was dropped for now
- [ ] Rename clips
- [ ] Auto-delete clips older than a chosen number of days
- [ ] Compressed clips (AAC) to cut storage by about 4x
- [ ] Home-screen widget
- [ ] Voice-activity detection to save battery in silence

## ⚖️ Privacy and responsible use

Recording other people has legal and ethical consequences. Laws differ by country and region, and some require the consent of everyone being recorded.

- ReplayEar is meant for **remembering your own conversations**, such as "what were we just discussing?".
- Only keep clips of people who know and are fine with it, and follow the recording laws where you live.
- The rolling buffer is never written to disk. Only clips you explicitly save are stored, in the app's private storage (`filesDir`), which other apps cannot read. Android backups are turned off for the app (`allowBackup="false"`), so clips are not copied to your Google account, and they are deleted if you uninstall the app. Clips are not encrypted. Sharing a clip, or saving a copy to Downloads, is always your choice, and a copy in Downloads is no longer private to the app.
## 🛠️ Built with

- [Kotlin](https://kotlinlang.org/)
- [Jetpack Compose](https://developer.android.com/jetpack/compose) with Material 3
- Android `AudioRecord`, foreground services, and `TileService`

## 🤝 Contributing

This is an early-stage project. Ideas, bug reports and pull requests are welcome. To contribute, open an issue to discuss the change first, then submit a pull request.

## 📄 License

No license has been chosen yet. Until one is added, all rights are reserved by the author.

---

<div align="center">

Made with ❤️ by [@amitrockks](https://github.com/amitrockks)

</div>
