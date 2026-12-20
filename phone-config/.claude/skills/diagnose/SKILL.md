---
name: diagnose
description: Find out why voice is not working on this phone: the user's speech does not reach Claude, or Claude's voice is not heard. Runs fixed checks with pcphone, reports where it breaks and suggests the fix. Use when the user types just "0" (shorthand for this skill), says voice, speech, sound, the mic or the speaker is not working, turns the car log on or off or asks about it ("car log on", "car log off"), or types /diagnose.
---

# Diagnose voice and sound

Shorthand: a message that is only `0` means "run this skill now".

Read-only first: look, do not change settings, until a step says a fix may be tried. Fixes that restart or switch something need the user's yes (CLAUDE.md). Report findings in the terminal, verdict first; say one short line by voice only if the voice works.

## 0. Code first

The app's code is in the clone of phone-control (`/sdcard/git/phone-control`). Base every causal claim on it, citing `file:line` (`src/local/pcphone/...`), not on guesses from the outside.
- **Match the build first:** compare `build_version` from the app's status with `git -C <clone> rev-parse --short HEAD`. Equal: reason from that code. Different: read that commit (`git -C <clone> show <build_version>:<file>`) or say the conclusions are provisional. `-modified` or `unknown`: provisional.

## 0a. App log first

Builds from `6066edb` on keep a log of the whole app: states entered and left, what is received and sent, what is handed over and comes back, starts and stops, and once a second the microphone level. An older build answers nothing to `pcphone log`: skip this step.
- **Whenever anything goes wrong,** with voice or any other part of the app, save the log first: `pcphone log --save FILE` (in the scratchpad). Read the lines around the time of the problem before testing, restarting or changing anything.
- **App cannot be reached:** start it, then read `last process ended` and any `crash` line. With USB, the laptop can run `adb logcat -s PcPhone`.
- **Speech lost, find the step where it stopped:**
  - `zeros=100%` or `silenced_by_android=true`: no sound reaches the app (Android or Bluetooth)
  - normal `level`, low `speech_max`: the speech detector misses the voice
  - `speech started` without `sentence cut`, or `sentence dropped`: the cutting
  - `delegate to whisper` without `back from whisper`: Whisper is stuck
  - `back from whisper` with a `rejected=` reason: Whisper found no usable words
- **Anything else:** a `delegate to` without its `back from`, or a start without its stop, shows where it stopped. Then read that place in the code (section 0).
- **Live test:** `pcphone log --follow`.
- The log holds no sound and no words, only lengths and outcomes. The per-second sound lines exist only with the Whisper engine.

## 1. App and connection
- `pcphone status`. Cannot reach the app: it is not running (offer to start it, pc skill Step 0).
- Note `muted_by_user` (only the user can unmute: tell them, change nothing), `paused`, `claude_connected`, `call_active`, `audio_route`, `car_route`.
- Check that one `pcphone listen` Monitor runs (and `camera-watch` in a voice session). None: start it.
- Check whether the car log runs (`ps -ef | grep car-log.py`). On the car route without it: start it (section 7).

## 2. Speech in (user → Claude)
- Sample `pcphone status` twice, 3 s apart: `capture_frames` must rise (mic recording). Not rising: capture stopped.
- Ask the user (by voice if it works, else in the terminal) to say one sentence, while `pcphone events --timeout 30` records.
  - `whisper_phrase` accepted + `phrase`: input works; if the Monitor did not deliver it, restart the Monitor.
  - `whisper_phrase` rejected (`empty`, `[BLANK_AUDIO]`, `non_speech_marker`): sound reached Whisper but no speech was found: background noise, distance, or a long 30 s segment (`audio_s` ≈ 30: Frequently encountered issues, background sound).
  - No `whisper_phrase` at all while `listening` is true: Frequently encountered issues, Whisper stall.
    - Then run `pcphone whisper-selftest` (no speech needed: it feeds Whisper a fixed 11 s clip, bypassing the microphone and speech detector; normally the JFK sentence in about 5 s). **Passes** during the stall: the model is fine, the fault is in the path before it (speech detector or phrase cutting). **Fails or hangs:** Whisper itself is stuck. Note the result in the report and for the laptop.
- Garbled or other-language phrases: background speech, not a fault.

## 3. Sound out (Claude → user)
- `pcphone say "Test. Do you hear me?"`: `spoke` means the app played it; ask the user whether they heard it and from where.
- `pcphone audio`: `audio_mode`, `communication_device`, `car_route`, outputs. `termux-volume`: music volume.
- Not heard after a Bluetooth or car change, or on the phone route while the car is connected: Frequently encountered issues. Not heard on the phone alone: raise the music volume.

## 3b. Trace what happened (reason before testing)
Before testing or fixing, rebuild the timeline from what is already known, and judge the cause from it:
- **Car log first:** if a car log exists for today (`/mnt/sdcard/Android/data/com.termux/files/workspace/vc-logs/YYYY-MM-DD-car.jsonl`), read it first: it shows what switched when. Without it, say that the trace rests on the status alone.
- **Timeline:** list in order the user's phrases that arrived, the ones they say were lost, your own `say`/`received` and any settings commands, with their effect (worked, cut off, lost).
- **Clues in the first status, before you change anything:** note `capture_frames`, `stalls`, `capture_route_retries`, `car_route`, `capture_input`, `captions_on`, `translation_on`. A low `capture_frames` *may* mean the microphone reopened recently, but the counter may also reset at other moments (possibly after each spoken answer); never treat it as proof of a route switch without an event log. An unchanged `car_route` and `capture_input` before and after the problem speaks against a route switch.
- **Rule out your own actions:** `pause`/`resume`, `config` and app restarts reopen the microphone too; events after them are not evidence of the cause.
- **Judge the hypothesis:** say what is supported (by which clue), what is not proven, and what is ruled out. Name a cause only with evidence; otherwise say what logging would settle it.
- Do not run extra tests when the user asks only for the reasoning.

## 4. Report
Verdict: works / speech in fails / sound out fails, and where (app, mic capture, speech detection, Whisper, listener, audio route, volume). Then what was tried and what fixed it. If it is an app bug, say so and offer to write it up for the laptop session.

## Frequently encountered issues (app bugs and their fixes until the laptop fixes them; see TODO-phone.md)

| Sign | Diagnosis (how to tell) | Fix, lightest first |
|---|---|---|
| Whisper hears nothing, on any microphone: `speech_max` in `pcphone log` stays at exactly 0.349 every second (`capture_vad_max` 0.3487365), whatever the `level`; no `speech started`, nothing reaches Whisper | **The speech detector starts with leftover data** (found 20 Dec): whisper.cpp does not clear the detector's memory when it loads it, and the app did not clear it. With NaN there, it scores 0.3487365 for every frame. Reproduced with the app's own library (`test/native/vad-check.cpp`). Not the microphone, the car or the threshold. Ruled out: silence before speech, long running without a reset, a loud burst, a threshold that is too strict (speech 40 dB quieter is still found) | Fixed in `1668715` (memory cleared right after loading, `WhisperVad.load`). On an older build, any recorder restart may cure it, e.g. captions off and on again |
| Whisper on the car route (the car hands-free): no phrases right after Claude's speech, `digital_silence`, car display shows a disconnect | **Our echo canceller on top of the car's** (18 and 19 Dec): it made the car input digital silence after playback; the app then hung up and called again. Fixed in `3c3f86a`, master `4bf474c`: no echo canceller on the car route (`echo_canceller` `off_car_cancels_echo`), no hang-up on silence with Whisper | Check `build_version` is `4bf474c` or later. On an older build: `pcphone config engine system` (Samsung recognition works on the car) |
| Car display shows the call drop and return every 6 s while the user is muted; `route taken` with `retake_reason` `mode_lost` | **Android resets the call mode** when the app plays and records nothing (19 Dec). Fixed in `de9f0de`/`3c3f86a`: a silent call stream (`silent_call_stream` on) while the car route is held | Check the build; on an older one, accept it or unmute |
| Sentences arrive many seconds late although the user paused; `whisper_phrase` events every few seconds with `empty`/`[BLANK_AUDIO]` and `speech_ms` under 400 | **Noise fragments queue at Whisper** (about 4.5 s each), and the app sends only when nothing is in flight (19 Dec). Fixed in `4bf474c`: fragments under 400 ms of speech skip Whisper | If short words like "yes" go missing, lower `MIN_SPEECH_MS` in `TranscriptGuard.java` (an app change) |
| No phrases, `captions_on` or `translation_on` true | Not a fault: phrases go to the pane (16 Dec) | Ask the user to switch captions or translation off |
| The phone's own playback (a podcast) is not captioned | Echo canceller removes the phone's own sound (16 Dec) | None yet; app feature in TODO-phone.md |
| `spoke` but nothing heard after Bluetooth or a car change; `pcphone audio` still lists the old device | App keeps the old audio device (16 Dec) | 1. `config audio phone`/`auto` matching the situation; 2. restart the app last |
| Phone route while the car is connected: nothing heard | Same routing bug | `pcphone config audio auto` |
| Phrases about 30 s late, or empty, with music or TV nearby | No pause found in background sound | Lower the background sound |

Remove a row once the laptop confirms the fix.

## 5. Repeated 0 = fix

The first `0` diagnoses and reports. A second `0` within 10 minutes is the user's yes to fix, without asking again. Fix from the findings, not by habit: match the signs to the table above and try its fixes in order, lightest first, testing after each with one spoken test phrase and saying each step by voice. Restart the PC Phone app only as the last resort, when no targeted fix works (and never when the user says not to). If nothing works, say so and offer to write it up for the laptop.

## 6. Keep it steady after a fix

Run `pcphone events` as a background monitor filtered to `whisper_phrase` and errors. If the user's typed message or a `0` says voice is not working again, or no `whisper_phrase` arrives within 2 minutes after you ask for a test phrase, apply the targeted fix again without asking, restarting the app only as the last resort (the user's earlier `0` covers it for the rest of the session). Count the restarts and report them; after 3 restarts in 30 minutes, stop restarting and say the app needs the laptop's fix.

## 7. Car log (until the root cause of the stall is found)

Whenever a voice session runs on the car route (`car_route` true), run a background logger (Bash in the background, not a Monitor, so it sends no notifications): `python3 /root/.claude/skills/diagnose/car-log.py`. It writes to `/mnt/sdcard/Android/data/com.termux/files/workspace/vc-logs/YYYY-MM-DD-car.jsonl`, with the time on each line:
- every `pcphone events` line except plain `state`;
- every 2 seconds, the fields `car_route`, `capture_input`, `capture_frames`, `speaking`, `listening`, `stalls`, `capture_route_retries` (plus `muted_by_user`, `engine`) from `pcphone status`, written only when one of them changes or `capture_frames` goes down (`frames_reset`).

When a stall happens, use this log for step 3b (what switched when, compared with your own `say` and commands). Stop the logger when the voice session ends. The log contains the user's phrases: keep it local, never send it anywhere. Remove this section once the root cause is found.

The user can ask to switch it on or off at any time, also outside the car ("car log on/off"). On: start the script in the background. Off: stop that background task (`pkill -f car-log.py`). Status: whether the process runs, and the size and last line of today's file.
