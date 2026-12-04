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
