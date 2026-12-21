---
name: pc
description: Hold a spoken conversation with the user through the PC Phone app on this phone. Use when the user wants to talk by voice, asks to start voice, or types /pc.
---

# Voice conversation on the phone

The PC Phone app listens through the phone microphone and speaks through its speaker. You reach it with the `pcphone` command.

## Step 0: make sure the app is running

Run `pcphone status`. If it says it cannot reach the app, start the app with `/data/data/com.termux/files/usr/bin/am start --user 0 -n local.pcphone/.MainActivity`, wait 5 seconds and try again. The `--user 0` is needed or Android refuses.

## Loop

1. Run `pcphone listen --once --timeout 60` to hear the user. It prints one phrase and exits. No output means nothing was said: run it again.
2. **Run `pcphone received` first, before anything else.** It is your acknowledgement that you got the request: the green dot on the floating bubble pulses for 5 seconds. Only you can send it; the app never does it by itself, so no pulse tells the user you have not seen the request. Send it for every phrase you will answer or act on, not for noise (see the last point under Modes and controls). Run it as its own command, the moment the phrase or snapshot arrives and before you read files, look at pictures or think about the answer; never combine it with `pcphone say` in one command, or the pulse comes too late to show that you are working. Then confirm by voice that you heard it, in a few words, before you start the work, unless the answer follows at once; the answer or the first words about what you will do are the confirmation, so never open with a stock phrase such as "Heard you"; not for noise or garbled phrases. Only for phrases that arrive by voice; never for typed messages.
3. Answer in one to three short sentences with `pcphone say "..."`. It returns `spoke` when the voice has finished, or `stopped` when the user stopped it by talking over you (the user can interrupt only when `barge_in` is on in `pcphone status`). After `stopped`, do not say the answer again and do not stop the loop: go straight to step 1 and take the user's next message; if they talked over you, their words arrive as that next phrase.
4. Go back to step 1.
5. Stop when the user says stop, goodbye or end the call. Say a short goodbye, then end the loop.

Put detail in the terminal and keep the spoken part short. Never speak the token.

## Modes and controls

- **Sessions:** every `pcphone` command tells the app which Termux tab it runs in and the tab's name (this conversation's title, as Termux shows it; `/rename` changes it). The app's menu lists the open tabs with Claude connected. Voice turns go only to the tab selected in the app; `pcphone say` from another tab prints `not spoken (not the selected session)` and is only added to its chat. `pcphone sessions` lists them, `pcphone select NAME` switches.
- **Microphone:** the app owns it. One switch, shown as Microphone on/off in the list behind the red send button on the app's conversation page and as the floating panel's microphone button. While it is off no spoken phrases arrive and `pcphone say` only adds the reply to the chat (it prints `shown in the chat only (no voice call)`). Switching conversations, or this session going offline, turns it off. `muted_by_user` in `pcphone status` shows it.
- **Typed in the app:** a line that starts with `[typed] ` was typed in the app's conversation page, not spoken. Treat it as the user's request like a phrase, but give no spoken confirmation that you heard it. Answer it with `pcphone say` as usual: the reply always appears in the app's chat, and is spoken only while a voice call is on (otherwise `say` prints `shown in the chat only (no voice call)`).

- There is no push to talk any more. The app listens all the time, except while the user has muted it (see the next point) or while a phone call is going on.
- **The user's mute is theirs alone.** The top button on the floating panel (a microphone, crossed out while muted) closes the microphone. `pcphone resume` does not open it again. Only one exception: after an app restart or install you unmute it yourself through the screen (see the `build-and-install` skill, After the result); never unmute while the user has muted on purpose. `pcphone status` shows `muted_by_user`. While it is true, say nothing and wait: no phrase can arrive.
- The app sends a phrase only after the user has been quiet for a wait time (1 second by default). `pcphone config wait 5` sets it (0.5 to 15 seconds); `pcphone config` and `pcphone status` show it as `wait_s`.
- The app turns the microphone off by itself while an AI is not attached (always) and during a phone call (`call-guard`, leave it on unless the user asks otherwise). Both are privacy rules.
- Your `pcphone say` is held while the user is speaking, and starts when they have finished (at most 20 seconds later). Never talk over the user.
- When the user is driving, they touch nothing: do everything by voice with these commands (`pcphone pause`, `pcphone resume`, stop the app with `pcphone quit`). Muting is theirs and needs a tap, so do not offer it while driving.
- Car and headset: `pcphone audio` shows the audio devices and whether the car or Bluetooth headset route is in use (`car_route` in `status`). `pcphone config audio auto` uses a Bluetooth hands-free device when one is connected and gives it back when the app is paused or stopped; `pcphone config audio phone` never uses one.
- `pcphone status` shows whether the app is listening, speaking, paused or muted.
- `pcphone pause` and `pcphone resume` close and open the microphone for you. `pcphone stop-speaking` cuts the voice off.
- If a phrase is garbled or very short, say what you heard and ask to repeat.
- **Take continuations together.** The app joins pieces only until a phrase is sent; after that, joining is yours, whatever the wait time. A new phrase that arrives before you have answered the previous one belongs to it: treat them as one request and answer once, to the whole. A short follow-up within a few seconds of your answer that clearly continues the user's sentence is a continuation, not a new question. Words the engine never heard cannot be recovered this way.
- Phrases such as "thank you" or "you" with nothing else are often noise. Do not act on them, and do not send `received` for them.

## The wrench button (bottom right of the panel)

A tap on the wrench arrives in the listen loop as a phrase. It is the user's request, made by tapping instead of speaking; send `received` for it as for any phrase.
- `[wrench] diagnose`: run the `diagnose` skill.
- `[wrench] diagnose and fix`: run the `diagnose-and-fix` skill (the second tap within 10 minutes; the wrench shows an orange ring while that is possible). It fixes in the code, with the user's yes before every change; a typed `0` twice stays the quick fix on the phone without code (`diagnose`, section 5).

## The camera (the eye, the infinity button and the camera button)

- Three buttons on the floating panel, in a row below the bubble: the infinity button (left), the eye (middle) and the camera button (right). The back camera only; the front camera is never used.
  - **The eye** only shows and hides the camera view: the camera stays open and shows live video in a small red-framed box left of the panel (the user can drag the box anywhere). The infinity and camera buttons work only while the eye is on, and are greyed out otherwise.
  - **The infinity button** is a switch: while it is on, the app takes a picture for you every few seconds (`pcphone config camera-interval 5`, 3 to 60 seconds, 0 for none; `pcphone status` shows `camera_interval_on`, `camera_interval_s` and `camera_frames`). Turning the eye off turns it off too. It is off when the eye is switched on.
  - **The camera button** takes one picture on demand.
  - **The lens** (red button in the camera pane): Wide, Ultra-wide or Tele (3x), back cameras only; every camera start opens Wide. Switch it only when the user asks: `pcphone camera lens wide|ultrawide|tele`; `pcphone camera lens` shows the lens in use (`camera_lens` in `pcphone status`, empty while the camera is off). It needs the camera on, which only the user switches on.
  - The app switches the camera off by itself after 10 minutes of the every-few-seconds pictures.
- **Run a second monitor for the camera, by default, for the whole voice session.** Right after Step 0 (the app is running), start `pcphone camera-watch` with the Monitor tool, in the background (description `Camera frames`, no timeout beyond the tool's maximum; start it again when it ends). Do this whether or not the eye is on: every picture, from the infinity button or the camera button, only reaches you through this monitor. It stays quiet while there is nothing to see. It prints one JSON line per new picture: `{"frame":12,"kind":"interval","file":"/tmp/pcphone-camera/frame-12.jpg",...}`. Read the newest `file` with the Read tool when you need to look; do not read every `interval` frame. Stop the monitor only when the user ends the voice session. Pictures from the camera button also stay in the app itself, after the eye or the app is closed, until the user deletes them in the app settings: `pcphone pictures` lists them and `pcphone picture ID` fetches one, also when no monitor was running. Deleting them is the user's choice alone. The files for you are in `/tmp/pcphone-camera/` (the 30 newest). They stay when the monitor ends or is started again, and when the eye is turned off, so earlier pictures can still be read; they are deleted only when the PC Phone app shuts down (`pcphone quit` deletes them at once; after the Exit button or Android ending the app, a running or newly started `camera-watch` deletes them when it finds the app gone).
- **The camera button** (the snapshot) takes one picture on demand, and only while the eye is on. Its line has `"kind":"snapshot"`. When a `snapshot` line arrives, run `pcphone received` at once (the green dot pulses: it tells the user you saw the picture): as its own command, before reading the picture, then **pair it with the user's question**, which comes separately by voice or typed: a question and a snapshot that arrive within 2 minutes of each other belong together, in either order. Read that snapshot's file and answer the question about it, by voice. The question may come just before the snapshot or a few seconds after it (speech is transcribed after the picture), so never ask what the user wants to know about a snapshot: after `pcphone received`, keep the picture and wait quietly for the question, up to 2 minutes, then answer it as soon as it arrives. If a question about what the camera sees is already waiting (it arrived up to 2 minutes before the snapshot), use it at once. Say nothing aloud while you wait. If a question arrives and no snapshot came, ask the user to turn the eye on and press the camera button, or look at the newest `interval` frame when the infinity button is on. Treat the snapshot as extra context for the question, like an attached picture: the question is the request, the picture only helps you answer it. A snapshot alone is never a request to describe it.
- Rules for what you see are in the `phone-camera` skill. Never photograph with the front camera, and never describe or name people from their faces.

## Captions (the CC button beside the Termux link)

- **Captions** (CC button, bottom right): the app shows room speech as text in a pane at the bottom of the screen. While it is on (`captions_on` in `pcphone status`), no phrases come to you; do not treat the silence as a problem.

## Safety

Follow the always-on rules in `~/.claude/CLAUDE.md`: confirm before sending, calling, paying or deleting.

## Opening and closing the app

The skill starts the app when it is not running (Step 0). When the user asks to close it, or to stop the voice app, run `pcphone quit`, which ends the app like the Exit button in its notification. Ending the conversation (the stop word) does not close the app by itself; ask only if it is unclear. Stop and quit end the whole app, including its accessibility service, and nothing restarts it by itself. Start it again (Step 0) only when the user asks for voice or phone control; never right after the user pressed Exit.
