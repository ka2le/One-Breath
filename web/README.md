# One Breath meditation for the browser

Static, meditation-only companion to the native Android app. Android and its APK remain the primary app. This website has no Block/History tabs, usage monitoring, overlay, notification setup, accounts, remote sync, analytics or backend.

Run with Node 24: `cd web` then `npm start`; open http://127.0.0.1:4178/One-Breath/. Run focused checks with `npm test`. No install or build step is needed. Deployment copies only runtime files and approved audio to GitHub Pages under `/One-Breath/`.

The source of truth is the current Android Meditate callers in `MainActivity.kt`, `TimePicker.kt`, `PresetPicker.kt`, `ChimeSettings.kt`, `ChimeIntervals.kt`, `GuidedPauses.kt`, both generated catalogues, and the current-status sections of `GUIDED_MEDITATION.md`. The root Android project and existing native dirty changes are independent of this website.

## Audio and timing

The original 84 approved assets remain immutable for earlier sessions. `tools/import-delivered-voices.py <android-root>` adds the 113 approved delivered/current phrase WAVs from the current Android catalogues; the website now contains 197 runtime assets. The older `import-assets.py` is the historical initial import and must not overwrite those legacy catalogues with newer Android sources. `audio/provenance.json` contains relative source paths and SHA256 hashes. It excludes synthesis requests, source voice references, authoring archives and rejected alternatives. Re-running the importer requires the current local Android runtime files; it never synthesizes or processes audio. The current website is self-contained after checkout.

New guided sessions place complete mono 44,100 Hz PCM phrases at exact sample positions in a WAV Blob. All inserted gaps are zero. Breath chooses its A/B openings and six middle-section ordering once at a new Start; Resume and persisted checkpoints keep the resolved plan. Body Scan retains its complete feet-to-head route. Whole-second pauses are 0–300; 10/15/20/30 minute shortcuts select the nearest pause. Protected closing joins and each recording’s exact tail stay intact (Henry 4s, Glen Breath 362080 frames, Glen Body Scan 584896 frames). The approved fixed MP3 files remain distributed unchanged as reference assets; new sessions use phrase plans. No speech processing, rate multiplier, TTS or new narration is used.

One media element owns the actual practice timeline and emits completion. Guided narration waits for the full approved Double start recording; end feedback follows real media completion. The ordinary timer uses an exact-duration silent WAV at 8 kHz/8-bit (up to 86.4 MB for 180 minutes). Web Audio schedules its cue sounds against audio time, independently of UI timers. New cues cut previous tails; interval and end never coincide. Browsers must allow audio after an explicit Play. Every fetch failure leaves a paused checkpoint with retry at the player.

Browsers can suspend media, kill a tab or restrict background and screen-lock playback. A page cannot provide Android’s foreground-service guarantee. Audio-context interruptions pause for explicit Resume. Reopening restores the last checkpoint paused; no unheard narration is skipped. Headphone-removal handling depends on the browser. Vibration has no guaranteed background timing or Android amplitude control and is unavailable in some browsers. The optional screen wake lock is released on pause/stop/completion. Keep the page open during playback.

## Local state

Working setup, independent timer setup, snapshots, cue positions and ready/paused checkpoint use `one-breath.meditation.v1` in localStorage. Names retain stable preset IDs; ordinary edits never overwrite snapshots. Loading never plays. Editing a paused setup returns it to ready. Daily local seconds/completion aggregates are retained without a raw session timeline or a separate History UI. Export/restore is explicit in Settings; it is a portable browser backup, not phone sync. Clearing site data removes these settings. Fullscreen is one Settings action and tracks browser/Escape exits.

Roboto is bundled locally from the official `google/fonts` `ofl/roboto` distribution under SIL OFL 1.1; see `fonts/OFL.txt`. Font SHA256: `d7598e12c5dbef095ff8272cfc55da0250bd07fbdecbac8a530b9b277872a134`. No external font service is called.

## Asset permissions

Audio is the app owner's approved distributable runtime material, reused under the user's explicit website authorization. This repository does not grant a new standalone voice/model or third-party redistribution licence. Do not reuse the clips outside this app without checking rights. Chimes include the app's original synthesized WAV cues and the sixteen supplied comparison FLACs, unchanged. Screenshot references use synthetic test data; see the durable reference index for provenance and portfolio caveats.

Verification evidence and publication details are recorded in [VERIFICATION.md](VERIFICATION.md).


The separate 4 December matching pass uses the verified native minute/chime editors. Fresh installs now share Android's ten-entry interval queue; existing browser data is preserved. Chime addition uses the native catalogue → new occurrence flow, with Back returning to the queue. Preset information returns to the preset list; naming stays available while running, and loading waits until paused. Fullscreen updates its single Settings action in place so focus and scroll survive browser exits; request failures appear within the open sheet. See VERIFICATION.md and the local reference index for evidence.

## Current meditation controls — 8 December 2026

Every preset has a durable working setup and an explicit saved baseline. The selected name opens the preset list; Reset, Save and + act on that setup, with + creating NEW MEDITATION immediately. Rows switch even during playback, retaining elapsed daily practice without a completion. The pen renames in place and reveals confirmed deletion; Undo restores both versions. Empty libraries stay empty.

The time editor contains the inline name and Chimes / Guided Breath / Guided Body Scan choice, with the chime editor or voice choice beside the actual total. Type/voice replacement fits the nearest whole-minute or whole-second gap. Glen is the fresh-install default; Breath also offers Henry and Henry Mixed, and Body Scan offers Henry. Existing browser presets, voices, resolved sessions and saved baselines stay unchanged on upgrade. The original body-scan recording remains readable; current Henry’s 29-step route uses the browser identity body-scan-current to avoid rewriting legacy checkpoints. No new narration is generated or audio modified.
