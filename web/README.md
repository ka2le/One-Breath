# One Breath for the browser

Run the static companion with Node 24 from this directory using `npm start`, then open http://127.0.0.1:4178/One-Breath/. Run `npm test` for the model and asset checks. No package installation or build is needed. The Pages workflow publishes the runtime files, fonts and audio under `/One-Breath/`. Keep its file list and the shell list in `sw.js` in sync. Bump the shell cache version whenever a runtime file changes.

## Practice

The selected name opens a list of snapshots. Select one to stop playback and load its settings. Changes to the clock or cues become a custom setup. Use Save as new preset for a separate copy. The pen renames or deletes a preset. Undo restores the latest deletion. Older saved versions and distinct working copies are kept during the upgrade.

Tap the clock to switch between Chimes, Breath, Body Scan, Vision, Sound, Split attention, One at a Time and Deep Breath. Glen guides all seven practices in English. Breath and Body Scan also offer Henry. Play varies compatible sections. Resume and restored checkpoints preserve the selected route. Glen's default is exactly ten minutes, or fourteen for Body Scan. The average pause control adjusts the distribution of quiet time. Less guidance keeps the required passages and uses a short closing. A minute shortcut restores all sections. While paused, return to the original settings before leaving the clock to keep your place.

Deep Breath has one web reading. Glen cues both inhales in a single phrase at 0:18 and the slow exhale at 0:23. The first seven seconds of quiet and the twenty-second comparison midway stay fixed when the pause slider moves. At full guidance and the default duration, the comparison runs from 5:00 to 5:20. Reducing guidance keeps the introduction, chest comparison, return to deep breaths and closing.

Open the clock for a guided practice and select **Copy preset link** beside Download. If the clipboard is unavailable, copy the selected text. The URL fragment contains the practice and voice, pause length, guidance level and exact passage choices. It excludes names, audio, playback position, reminders and history. The recipient can download the same WAV directly or choose **Use preset** to open the setup without playing it. During a session the link offers **Save as new preset** instead, leaving the current session intact. A shared mix keeps its reading across reloads and pause edits. Changing the amount of guidance selects a new mix.

Download the complete WAV from the clock. Guided downloads include both Double cues. Timer downloads include the current chime rotation and leave vibrations silent. A cue list can include repeated sounds and vibrations. Each event advances by one entry. Use a grip to drag, move by keyboard, or transfer an entry between sections. Preview leaves the queue in place. Undo restores a removed step before another edit or dismissal. Turning off intervals preserves that list.

The Deep Breath WAV files in `audio/deep-breath` are named for their cue times in seconds. Seven match the Android recordings, and 21 use the revised web script. `tools/import-studio.py` measures the complete 44.1 kHz mono phrases, verifies reused recordings against the Android hashes, and rebuilds the catalogue and provenance manifest. Playback and WAV download use the same timeline.

## History and settings

History shows local daily practice time, completions and registrations across seven or thirty days. Select a day to inspect it. Missing data differs from zero. Percentage changes require two complete series with a nonzero previous total. Streaks count distinct completion days and use a configurable calendar-day distance from 1 to 30. The default of three connects Monday and Thursday. Register meditation adds an outside session without adding minutes. Choose its date to add another or remove one. A brief Undo reverses the latest manual change.

In Settings, Reminders has independent local times, weekday choices, day thresholds and switches. Undo a new reminder before editing, or restore the latest removal. A zero threshold checks for no completed meditation today. Otherwise the threshold counts calendar days since the last completion or first enabled reminder. A completion or registration today suppresses today's reminders. The page checks the current minute while running and does not replay missed dates. Optional browser notifications require permission requested through the reminder controls. Closing or suspending the tab can prevent delivery.

Use Settings → How it works → App language for English or Svenska. Starter labels follow the interface. Custom names and narration stay unchanged. Settings also includes fullscreen where available and explicit JSON export and restore. Browser storage uses `one-breath.meditation.v1`. No accounts, analytics, raw activity timeline, automatic phone sync, Android app blocking or app usage tracking.

## Audio and offline use

Load a preset or choose **Use preset** on a shared link while connected. **Preset offline** lets you reopen [One Breath](https://ka2le.github.io/One-Breath/) in the same browser to play, resume or download the selected WAV offline. Keep the page open until **All practices offline** for every practice, voice, guidance level and chime. The last setup, its upcoming reading and any paused checkpoint stay in local storage. No Play is needed to prepare a preset. Opening a shared link alone leaves the current selection intact.

The scoped service worker keeps the page, scripts, artwork, font and audio in browser Cache Storage. The selected audio gets priority. A timer includes all chimes, a guided practice includes its alternate takes and short ending, and a shared reading needs just the linked phrases and bells. The worker verifies recordings against their published hashes and checks the inventory on reopening.

After a preset is loaded, the remaining library downloads in the background. The total is 291 MB for 510 playable files, including audio already saved. Pause or resume beside the preset or in Settings → How it works. Pausing survives reload. Data Saver, reported metering, cellular or slow connections and unknown mobile connection types defer the larger transfer until a suitable connection or an explicit **Save all**. Some browsers cannot detect metering. Opening the initial timer alone does not trigger the full download. A browser can evict data or deny storage. Export a backup before clearing site data. A backup contains settings and practice data only.

The player places complete mono 44,100 Hz PCM clips at exact frame offsets with digital silence between them. The studio routes follow Android's StudioPractice and StudioCatalog, including linked choices and cumulative integer frame distribution. The original catalogue remains available to pre-update checkpoints. Henry Breath varies the openings and eligible middle order. Henry Body Scan remains ordered. The timer uses an exact-duration silent WAV at 8 kHz, with Web Audio cues. Completion wins over coincident intervals. Media position determines elapsed practice. An interrupted or failed session is resumable and reopening never starts playback automatically.

Keep the page open. Screen lock and browser background policies can interrupt playback. Screen wake, headphone handling and vibration support vary by browser. There is no Android foreground service.

## Asset provenance

The original 197 files remain unchanged. `python tools/import-studio.py <android-root>` imports only the 287 Android studio WAVs referenced in StudioCatalog and OneAtATimeCatalog, checks hashes against the Android studio manifest, validates PCM and section lengths, and writes `studio.js` and `audio/provenance.json`. The two older importers are historical. The app uses only approved runtime assets. It contains no voice references, authoring archives, synthesis or processing tools. No independent voice/model or third-party redistribution licence is granted.

Roboto is bundled locally from the official google/fonts ofl/roboto distribution under SIL OFL 1.1. See `fonts/OFL.txt`. [Verification history](VERIFICATION.md) distinguishes past deliveries from current checks.
