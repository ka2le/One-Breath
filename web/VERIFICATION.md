# Offline preset verification · 2 January 2027

All 24 Node tests passed. The selection tests cover the upcoming reading across storage round trips, linked mixes, cue files, alternate takes, short endings and legacy checkpoints. Connection checks cover Data Saver, metering, slower links and unknown mobile connection types. The asset checks cover all 512 source files.

Opened `#preset=1.deep-breath.34.9-7-8` in an isolated Chromium profile and chose Use preset. Before Play, the worker held 14 shell entries and exactly 25 recordings totalling 12,445,020 bytes. Closed the browser, stopped the local HTTP server and launched a new offline browser process with the same profile at the base URL. The WAV contained both bells and all 24 original phrases at their expected samples. Playback advanced. A second cold start resumed the same paused plan. Saving an incoming link kept the session intact. Pause edits, History and the shared reading survived offline navigation.

After the priority files, all 510 playable files saved automatically before first Play. With the local server stopped, a cold offline launch switched from Deep Breath to an unplayed Vision practice. Its WAV matched the selected phrases and both bells. Playback advanced on Vision and again after switching to Henry's Breath. Simulated Data Saver kept the download to the 25 selected recordings until Save all. Pausing the larger download survived reload and Resume completed it.

A transient failure during the public download prompted bounded per-file retries. A local server returned HTTP 503 and then invalid bytes for one Body Scan file before serving the correct recording. The worker recovered on the third fetch and the offline Vision and Henry checks passed.

Also checked a corrupted download and Retry, rapid switching, reconnection, offline timer playback and WAV export, two different offline Sound readings and missing shell repair. Reviewed the preset state in English and Swedish on compact portrait, landscape and desktop layouts. Output was muted. Physical-device listening, browser eviction policies and long-running background playback were not tested.

# Deep Breath web verification · 2 January 2027

The revised 28-phrase reading combines seven unchanged Android clips with 21 new web recordings. The opening double inhale starts at 0:18 and runs directly into the exhale at 0:23.433. The first seven seconds of quiet and the midpoint comparison from 5:00 to 5:20 are exact digital silence. The default narration ends on the last sample at 10:00. Double cues fall outside that duration.

All 19 Node checks passed, including 512 asset hashes, all 16 combinations of optional sections at four pause settings, starter migration, restored plans and full and shortened WAV samples. In isolated Chromium with output muted, the downloaded ten-minute practice contained 26,460,000 narration frames. A seven-section practice with a one-second pause contained 8,444,684. Both matched their complete source phrases, silent gaps and boundary cues. Playback advanced, paused, reloaded and resumed the same plan. The clock kept its controls across compact portrait, landscape and desktop layouts. No Android app files were changed.

# Browser verification · 1 January 2027

Compared the browser companion with the Android 0.3.4 source. Matched six practices, optional passages, linked variants, shortened endings, snapshot migration, clock controls, WAV downloads, history corrections and reminder recovery.

The 16 Node tests cover 484 asset hashes, every supported section count, earlier audio plans, cue queues, registration and compatibility. Local Chromium checks covered a shortened One at a Time practice, actual media progress with output muted, paused edits and rollback, reload, named snapshots, timer and guided WAV downloads, cue removal and Undo, History and reminders. Reviewed the clock on phone, compact and landscape layouts and checked the desktop timer. No physical listening or Android service behavior was tested in the browser. App blocking and signed cross-app sharing require Android.

# Browser verification · 12 December 2026

Compared the 8 December public browser baseline with the 12 December Android application, including StudioPractice, StudioCatalog, GuidedPauses, PresetPicker, AppLanguage, HistoryScreen, MeditationHistoryCard and ReminderPicker. Inspected the original Meditate, ordered chime and fullscreen references and the 12 December settings, list and editor comparisons.

- 13 Node checks passed. These cover the 444 audio hashes, PCM lengths, exact authored studio spans and durations, compatible mixed takes, zero and long pauses, migration, legacy checkpoints, timer cues, daily aggregates, streaks and reminder eligibility.
- Isolated Chromium served only the runtime paths allowed by the Pages workflow. The player reached running state for all five guided practices. Sound advanced, paused, reloaded offline and resumed the same route at the saved position. A deliberately uncached Vision load failed offline, remained paused and recovered online. A complete offline download cached 442 playable WAV/FLAC files. Body Scan, Breath, Together and the timer then played offline. A simulated earlier browser state preserved an old Glen checkpoint and resumed its original media.
- Browser checks exercised the preset and narrator menus, inline naming, copying, delete cancellation, deletion and Undo after reload, duplicate chimes, touch and button transfers, removal and preview, fullscreen entry and external exit, backup round-trip, language switch both ways, history registration and Undo, gap changes, period/day selection, reminder wheels, independent rules, help and return using visible controls, Escape and browser Back. A synthetic due rule produced an in-page reminder once across reloads.
- Reviewed 390 × 844 phone views, 320 px at 135% text, landscape and wide desktop reflow. All data was synthetic. No real notification grant or system delivery, physical phone, screen reader, subjective listening or guaranteed background playback was tested. The browser excludes Android app monitoring and blocking.

Earlier records below describe prior versions.

# Meditation website verification · 4 December 2026

## Scope and implementation

Meditation-only static companion in `web/`; no native sections were ported and no Android source was changed by this task. A separate publication worktree based on remote `ada0d7b` preserves the newer Android release commits and the original checkout's native dirty changes. Initial website comparison commit: `21496180abea7a97c1406ca6e8bdbcaf2263d712`.

Implementation was followed sequentially by a new independent host-alignment agent and a different new cleanup agent. They inspected current Android callers and real browser interactions and implemented changes. Final typography uses bundled OFL Roboto. Native and browser originals plus capture provenance are indexed at `E:/Codex/App UI Reference/one-breath/README.md` locally; that reference directory is deliberately outside this repository's public source.

## Focused model and asset checks

`node --test web/tests/contracts.test.js`: **7 tests pass**. Checks cover whole-second plans and measured minimums; complete mixed catalogue/boundary preservation; protected 2/3/6/5-second closing joins and four-second tail; shortcut rounding and interval bounds/resize; duplicate occurrence rotation/transfer; hashes for all **84 unchanged runtime audio assets** and all 58 phrase frame lengths; exact timer WAV media duration; daily aggregate splitting at local midnight without a raw timeline.

Browser decoding of the full zero-gap Body Scan assembly yielded 13,652,460 source frames at 44,100 Hz, matching 309.579592 seconds after browser resampling to 48 kHz. First-phrase RMS was nonzero (0.1284); all generated closing-tail PCM bytes were zero. This verifies signal/timeline output, not perceived voice quality or physical listening.

## Actual browser workflows

Owned isolated Chromium contexts only, no personal browser/profile. Served through the repository subpath `/One-Breath/`, including audio and local font. No page errors in the retained checks.

- Timer ready/start/pause uses actual media position; opening running Settings/Chimes and its picker preserves pre-scheduled future cues. Instrumented real Web Audio nodes showed six future sound occurrences and foreground interval Double vibration was delivered after its boundary.
- Guided Breath starts after its real Double cue, progresses on actual media time, pauses, reloads paused, resumes the same resolved plan and returns to ready on an actual pause-wheel change. Opening and dismissing the wheel retains the checkpoint.
- Full zero-gap Breath played to actual media `ended`, returned directly to ready, and recorded one completion with 178.804 seconds. The acceptance harness accelerated only its test media element to 16× to reach the endpoint; production never changes narration rate. A transient accelerated-decoder wait exposed an over-eager interruption handler; short waits now cancel/rebase future cues, while a two-second stall pauses for explicit Resume. Completion/fullscreen check passed after correction.
- Repeated queue additions preserve duplicates; movement/transfer retains keyboard focus and the source context; removal targets one occurrence. Previews do not advance rotation. Preset create, inline rename, delete, named Undo and row load passed. Loading does not start. Naming drafts survive Back/Escape/dismissal; snapshots require explicit save-back.
- Compact 360×640 touch/keyboard sheet dismissal remains reachable after long-queue scrolling. Mobile 412×850 and desktop 1100×760 reflow preserve settings. Fullscreen entered and exited through the real browser API; the menu tracks `fullscreenchange` and external exit. Denied/unsupported requests report a failure rather than a success.

## Native reference check

Existing `dist/1Breath.apk` (0.3.0/3), SHA256 `b8dbd4ab12b6bf2077d2f8b9c541371c405b1d445a80060cbedb62355c501781`, was installed only on a fresh task-owned API 36 emulator. Retained originals show timer ready, presets, Breath ready, the 53-second guided wheel, Body Scan ready/started/paused. An exclusive cross-process FileShare.None reference lease covered boot through shutdown. Emulator and isolated ADB server were closed. Source hash provenance records the relevant uncommitted current native controls. Late emulator instability prevented accepting additional native minute/chime-editor captures; failed transition frames remain clearly identified in the reference index.

The website's approved asset hashes, actual browser media scheduling and native UI observations do not establish phone playback, subjective audio quality, TalkBack, Safari/iOS, OEM screen-lock or uninterrupted background behavior. No phone was controlled, no APK was rebuilt/refreshed, and Android lint/unit/build checks were not rerun for this separate web-only implementation. The parent-owned later APK stage remains separate.

## Publication

GitHub Pages is configured for Actions in the existing public `ka2le/One-Breath` repository. `.github/workflows/meditation-pages.yml` runs the focused tests and uploads only runtime source, approved audio and licensed font. Static assets use relative paths; no backend, proxy or runtime service is required. Intended canonical URL: `https://ka2le.github.io/One-Breath/`. Final commit/deployment receipt and the verified live check are included in the delivery handoff.

## Platform limits

Keep the browser page open for playback. Browsers can suspend/terminate media and cannot supply Android's foreground-service guarantees. Audio-context interruptions and persistent stalls restore paused state with explicit Resume. Background vibration timing is not guaranteed; unsupported vibration is omitted by the platform and Wave has no Android amplitude envelope. The screen wake lock is optional and is released on pause/stop/completion. Reload recovery uses the last local checkpoint; closing a process can lose uncheckpointed time. Browser storage is independent of the phone; export/restore is explicit and does not imply sync. Very long guided/timer practices require enough browser memory to hold the generated WAV.

## Separate fresh native matching/fullscreen pass · 4 December 2026

A fresh owner compared actual current working Android callers and captured the missing minute wheel and chime editor, plus relevant timer running/paused, paused wheel/presets, and paused-to-Breath-ready states. The APK remains `b8dbd4ab12b6bf2077d2f8b9c541371c405b1d445a80060cbedb62355c501781`; every relevant source hash from the first set still matches. Original 864×1920 PNGs and corresponding accessibility XML are indexed in the local reference library's new `2026-12-04-fresh-b8dbd4ab/README.md`. The capture ran only on a generic owned API 36 AVD under the shared FileShare.None lease. Owned QEMU children and isolated ADB 5044 were verified stopped and the lease released. A startup ANR is labelled diagnostic; late offline prevented another guided wheel, so the valid identical-build first-set guided references are reused. The earlier capture owner's failed QEMU orphan was left untouched and documented for that owner.

Corrections: new browser setups receive Android's actual ten-entry interval queue; existing saved configurations/snapshots remain untouched. Chime rows use native outlines and a vibration icon. Its add catalogue occupies the sheet, has the source sound/vibration controls and separate add/preview actions, and returns to/reveals the new occurrence. Back/Escape returns from the picker to its queue. Preset information stays within the preset context; Back restores the list, scroll and naming draft. Presets remain accessible for naming while a timer runs, with load disabled until paused. Redundant sheet titles were removed and shortcut targets are at least 48px. The minute-wheel highlight ends before the separate interval slider.

Fullscreen remains exactly one Settings action. Updating its icon/label in place fixes lost keyboard focus and avoids replacing the scrolled menu on fullscreenchange. Real entry/action exit and external API exit passed. Denied and unsupported request paths were exercised by replacing the request method in an isolated test page; no security settings were bypassed. Their accurate messages now appear inside the modal top layer, where they are visible. A denied request never marks fullscreen active. Browser-native Escape handling is represented by the same fullscreenchange path; no physical key/browser chrome automation is claimed.

Focused compact 360×640 touch/keyboard and 1100×760 reflow checks pass, including preset-info Back/draft, catalogue continuation/duplicates, movement/transfer with retained focus, reachable dismissal after long-queue scrolling, running preset naming/load guard, and paused timer open/dismiss/change semantics. Actual fullscreen preserves the paused session. The seven existing contracts pass, including all 84 runtime audio hashes. The retained real Web Audio scheduling test was rerun after the changed picker: six scheduled sound occurrences and the foreground interval double vibration survived it without cancellation. Prior guided PCM, true-silence, complete-route media completion and checkpoint evidence remains valid: no audio, planner, playback-engine, identity or schema change was made. Native sources and dist APK were read-only throughout. This pass did not rerun Android build/lint/tests or install on a phone.

## 8 December 2026 feature update

Implemented current Android Meditate type/voice/current-versus-saved preset contracts. Nine Node contracts pass, including all 197 runtime hashes, complete Glen/Henry routes and tails, nearest-duration conversion, same-choice no-op, legacy checkpoint retention and empty libraries. Fresh isolated Chromium verifies inline naming, keyboard wheel, type/voice conversions, current setup on switch-away/return, Reset, copy, confirmed deletion/Keep/Undo, nested chime return, running-session switch without completion, compact 360×520 to wide continuity and reload. Rendered compact and wide captures were reviewed. No real phone or background media guarantee is claimed. Live deployment is verified separately after publication.
