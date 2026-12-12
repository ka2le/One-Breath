# One Breath for the browser

Run the static companion with Node 24 from this directory using `npm start`, then open http://127.0.0.1:4178/One-Breath/. Run `npm test` for the model and asset checks. No package installation or build is needed. The Pages workflow publishes the runtime files, fonts and audio under `/One-Breath/`. Keep its file list and the shell list in `sw.js` in sync. Bump the shell cache version whenever a runtime file changes.

## Practice

The preset name opens the current setups. Choose a row to stop an existing practice and load the selected one without starting it. Elapsed time still counts. Use the pen to rename or delete, + to copy, Save to update a baseline, or Reset to restore it. Undo restores the latest deleted preset. Each preset has its own current and saved setup. The timer, Breath, Body Scan, Vision, Sound and Together starters can all be deleted.

Tap the clock to change the type, pause or duration. Glen guides all five practices in English. Breath and Body Scan can also use Henry. A fresh Play varies compatible sections automatically. Pause, Resume and restored checkpoints preserve the selected route. Glen's default is exactly ten minutes, or fourteen for Body Scan. The average pause control adjusts the distribution of quiet time. Instructions, linked visual or sound passages, cue tails and closing pauses stay intact. The idle clock previews the total. The running clock follows the actual selected audio.

Chime timers use ordered lists of sounds and vibrations. Each event advances by one entry. Use a grip to drag, move by keyboard, or transfer an entry between sections. Duplicate entries keep separate positions. Preview does not advance the queue. Guided practices use Double at the start and end, with no interval cues.

## History and settings

History shows local daily practice time, completions and registrations across seven or thirty days. Select a day to inspect it. Missing data differs from zero. Percentage changes require two complete series with a nonzero previous total. Streaks count distinct completion days and use a configurable calendar-day distance from 1 to 30. The default of three connects Monday and Thursday. Register meditation adds an outside session without adding minutes. Undo survives reloading and removes just the latest registration.

In Settings, Reminders has independent local times, weekday choices, day thresholds and switches. A zero threshold checks for no completed meditation today. Otherwise the threshold counts calendar days since the last completion or first enabled reminder. A completion or registration today suppresses today's reminders. The page checks the current minute while running and does not replay missed dates. Optional browser notifications require permission requested through the reminder controls. Closing or suspending the tab can prevent delivery.

Use Settings → How it works → App language for English or Svenska. Starter labels follow the interface. Custom names and narration stay unchanged. Settings also includes fullscreen where available and explicit JSON export and restore. Browser storage uses `one-breath.meditation.v1`. No accounts, analytics, raw activity timeline, automatic phone sync, Android app blocking or app usage tracking.

## Audio and offline use

The scoped service worker caches the app shell and audio fetched during use. For all variations, use Settings → How it works → Download audio for offline use while connected. The complete playable set is about 250 MB. A browser can evict cached data or deny storage. Export a backup before clearing site data.

The player places complete mono 44,100 Hz PCM clips at exact frame offsets with digital silence between them. The 12 December studio routes follow Android's StudioPractice and StudioCatalog, including linked choices and cumulative integer frame distribution. The original catalogue remains available to pre-update checkpoints. Henry Breath varies the openings and eligible middle order. Henry Body Scan remains ordered. The timer uses an exact-duration silent WAV at 8 kHz, with Web Audio cues. Completion wins over coincident intervals. Media position determines elapsed practice. An interrupted or failed session is resumable and reopening never starts playback automatically.

Keep the page open. Screen lock and browser background policies can interrupt playback. Screen wake, headphone handling and vibration support vary by browser. There is no Android foreground service.

## Asset provenance

The original 197 files remain unchanged. `python tools/import-studio.py <android-root>` imports only the 247 Android studio WAVs referenced in StudioCatalog, checks hashes against the Android studio manifest, validates PCM and section lengths, and writes `studio.js` and `audio/provenance.json`. The two older importers are historical. The app uses only approved runtime assets. It contains no voice references, authoring archives, synthesis or processing tools. No independent voice/model or third-party redistribution licence is granted.

Roboto is bundled locally from the official google/fonts ofl/roboto distribution under SIL OFL 1.1. See `fonts/OFL.txt`. [Verification history](VERIFICATION.md) distinguishes past deliveries from current checks.
