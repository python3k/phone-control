# Architecture

PC Phone is one Android app (`local.pcphone`, one APK). It holds several components, declared in
`AndroidManifest.xml`. The assistant reaches the app through the `pcphone` command, a separate Node script that
runs in Termux.

```
assistant (Claude Code in Termux)
   |  runs
   v
pcphone (client/pcphone.js) ---- TCP 127.0.0.1:47321, token ----> VoiceService
                                                                   |
                         PC Phone app, one process                 |
   +---------------------------------------------------------------+
   | VoiceService   microphone, Whisper, speaking, car route
   | KeyService     accessibility service: the floating panel, reading and operating the screen
   | CameraService  camera view and pictures
   | MainActivity, CameraModeActivity   screens
   +-----------------------------------------------------------------
```

## Components

| Component | Android type | What it does |
|---|---|---|
| `VoiceService` | foreground service (`microphone`) | Listens (built-in Whisper), speaks through a `SpeechSynthesizer` (today `AndroidSpeechSynthesizer`, Android text to speech), picks the audio route (phone or a Bluetooth hands-free device such as a car), and serves the `pcphone` commands on a local socket |
| `KeyService` | accessibility service | Draws the floating panel (bubble and buttons) and reads and operates the screen (`read`, `tap`, `swipe`, `type`, ...) |
| `CameraService` | foreground service (`camera`) | The camera view and the pictures for the assistant. A tap in the view focuses on that spot, also for pictures; automatic focus returns after 20 s. Interval pictures are frames of the live preview by default (`camera-source preview|photo`); the camera button and `pcphone photo` take full stills. Pictures taken with the camera button are kept as files in the app's private storage (`SavedPictures`) until the user deletes them in the settings |
| `MainActivity` | activity (launcher) | Opened by the app icon: starts the app and shows the conversation page (`ConversationActivity`) |
| `ConversationActivity` | activity | The conversation page: the selected Claude session's chat, and a menu sliding in from the left edge with the open Termux tabs with Claude connected (one entry per tab, named after the conversation title the tab shows), Settings and Exit. Sessions are kept by `SessionDirectory`; voice turns go only to the selected session. A list behind the send button switches the microphone (the same app-owned switch as the floating panel's microphone button) and the camera on or off; the camera pane (half the screen high, the whole picture fitted inside with thin dark bars) shares the camera with the floating pane (`CameraService.previewSinks`), with tap to focus and a lens switch (`CameraLens`: wide, ultra-wide, tele; every start on wide). A tap on a message shows Copy (whole message) and Reply under it (`BubbleActions`); a long press selects text with Android's handles, and the text toolbar gets a Reply for the selected part (`SelectableText`). A reply goes out as `[reply to Claude's message of HH:MM: "quote"] text` (`ReplyQuote`) and the sent bubble shows the quote on top. A message in the main chat also gets a Thread button: its thread opens in place under it, indented, with its own small input, and the message shows "💬 N replies" to open or close it (one level, no thread in a thread). A turn typed there reaches Claude as `[typed] [thread:ID] text`. A message Claude edited shows "edited HH:MM" under it; a tap lists its earlier versions. Delete in the same row (main chat and thread replies) soft-deletes the message at once: it stays in place as an italic "message deleted by user", its text and versions wiped; the page sends it as an intent (`ACTION_DELETE_MESSAGE`), never as a protocol command, so only the user can delete. The select-all button at the top right of the header enters selection mode (`ChatSelection`, rows drawn by `SelectionRow`): every live message selected, taps deselect, a trash button appears while any is selected and, after a confirmation with the exact count, sends all of them in one intent (`ACTION_DELETE_MESSAGES`); back or the X leaves without deleting. A round down-arrow button at the bottom right of the chat appears whenever the list is scrolled more than 48 dp up from the newest message (`ScrollToBottomRule`); a tap scrolls smoothly to the bottom. While the user reads history, a redraw keeps the place and a red dot on the button marks new messages; sending a message jumps back to the bottom. A red "+ New conversation" button at the top of the menu starts a detached conversation (`NewConversationSheet`, `SessionDirectory.startDetached`), tied to no tab and never sent; its long press menu links it to a connected tab (`SessionDirectory.linkByUser`), after which only new turns reach that tab |
| `CameraModeActivity` | activity | The camera switch, opened from the camera notification and when the camera permission is needed |
| `ScheduledJobsActivity` | activity | Scheduled jobs, opened from the conversation page's menu or a job's notification: the list, a job's detail (full prompt, Execute / Snooze / Dismiss, history) and the add and edit form |
| `JobAlarmReceiver` | broadcast receiver (not exported) | Woken by the alarm clock of the next scheduled or snoozed occurrence, and by a notification's Snooze |
| `JobSystemEventReceiver` | broadcast receiver | Boot, app update, clock and time zone changes: sets the alarm again; firings that passed while the phone was off turn missed |

The floating panel is not a separate app: it is the accessibility service drawing over other apps.

## Scheduled jobs

A scheduled job is a prompt saved for a named Claude session. It lives in its own SQLite database in the app's private
storage (`JobDatabase`, `JobStore`), with three tables: `job` (title, target session, prompt, on or off), `schedule`
(one per job: once, daily, chosen weekdays, monthly or a cron expression, with its time zone) and `occurrence` (one row
per firing, with its status: scheduled, due, snoozed, executed, dismissed, missed). The rules are pure classes with
checks: `JobRule` and `CronExpression` work out the next time (DST included), `OccurrencePlan` decides arrivals, missed
firings and what to plan next.

`JobAgenda` runs every change on one worker thread: it keeps one scheduled occurrence ahead for each job that is on,
turns occurrences whose time came into due (or missed when noticed more than 10 minutes late) and posts their
notification (`JobNotifier`, channel "Scheduled jobs"), and sets one `AlarmManager.setAlarmClock` for the earliest
wake (`JobAlarm`). Editing a job drops only its planned occurrence; past ones stay as history.

Nothing is sent on its own. Execute sends `job-deliver ID` to `VoiceService`, which hands the prompt to the connected
session with the job's name (selected or not) as a typed turn, `[typed] [scheduled job] PROMPT` in its `pcphone
listen`, and adds it to that session's chat. If the session is offline the occurrence stays due. `pcphone job ...`
reaches the same store through `JobCommand`.

## Alerts

`pcphone notify` sends `notify` and a base64 JSON object. `NotifyCommand` decodes it and `NotifyRequest` (pure, with
checks) validates it. `VoiceService.notifyFrom` then resolves the session: the caller's own tab from `hello`, or
`--session NAME` through `SessionDirectory.idNamed`. `AlertLimiter` (pure, with checks) applies the per-session limits
and leaves an alert alone when it is still shown with the same content. `AlertNotifier` posts it on the "Claude urgent alerts"
channel (high importance), in a group of its own per session so Android's automatic bundling of ungrouped
notifications leaves it alone, with the tag `claude-alert`, session id and key, so the same key replaces it in
place. The alert is also kept in the chat (`SessionDirectory.addAlert`, which leaves the typing dots alone), and it is
spoken during a voice call. A tap opens `ConversationActivity` with `EXTRA_VIEW_SESSION`. The page shows that
conversation the way it shows an offline one picked from the menu: it does not select it, so the voice stays put.
`AlertDismissReceiver` handles Dismiss.

## 3D files in the chat

A `views` block may hold one 3D file instead of pictures (README, "A set of views"). The client sends it as
`model-chunk` lines; `ModelUpload` writes it to a temporary file in the cache while it arrives and checks it
(`ChatModels`: limits, format, the `model:N` to `chat-model:HASH` names, all pure with checks); `VoiceService` moves it
into the chat image folder on the store thread (`ChatModelFiles`) before the message that names it exists, so the
image sweep keeps it while a message names it. `RichMessage` shows such a block as a `ModelView`: a still front view
(`ChatModelStills`, drawn once on a worker thread and kept as a PNG in the cache) with the `ExpandMark`. A tap opens
`ModelViewer`, which reads the file once (`ChatModel`: `MeshFiles`, `MeshFit` or `SplatMath.fit`, then `MeshRaster` or
`SplatRaster`, the same processor path as the 3D+ button's figures) and draws a frame per direction on a worker
thread, small while the finger moves (`ModelTurn`). A set of pictures keeps `ViewSetView` in the chat (no turning
there) and `ImageViewer` full screen.

## One process

No component sets `android:process`, so all of them run in one process. Consequences:

- Stopping the app (the Exit button in its notification, or `pcphone quit`) ends the voice, the panel and screen
  control together.
- Installing a new version restarts everything at once, including an open car or headset route.

## The `pcphone` client

`client/pcphone.js` is the only part outside the app. Each command opens a TCP connection to `VoiceService` on
`127.0.0.1:47321` (loopback only) and authenticates with a token from `~/.pcphone-token`.

- One-shot commands (`say`, `status`, `config`, `tap`, ...) send one line and wait for the answer.
- Every chat message has an id in `SessionDirectory`. `pcphone say` prints the new message's id on a second line
  (`id N`); with it the same session can replace the text in place (`pcphone edit ID TEXT`, nothing spoken, earlier
  versions kept, only Claude's own messages, refused once the user deleted it) or answer in its thread (`pcphone say
  --thread ID TEXT`). Deleting a message, and clearing the chat history, is not in the protocol: only the app's own
  screens can do it, and the assistant is not told. A conversation
  keeps 200 messages; over that the oldest message without thread replies goes first, so a reply never loses its parent.
- Renaming and deleting a whole conversation are not in the protocol either: the menu's long-press sends a
  non-exported intent to `VoiceService`. A user name is stored (`R` line) and wins over later `hello` names, which are
  kept as the automatic name (jobs still match it); the live session is told `session_renamed name=...`. Delete is a
  hard delete of an offline entry only (a connected tab is refused, it would come straight back).
- `draw {json}` and `draw clear [target]` (`DrawCommand`) put shapes on a target: `screen` (a touch-through
  accessibility overlay, `ScreenDrawing`), `camera-chat` or `camera-pane` (a `DrawingLayer` over the camera picture).
  `DrawingBoard` keeps one scene per target and removes shapes when their time is up; the rules (`DrawRequest`,
  `DrawScene`, `PictureFit`, `HandStroke`) are pure classes with checks.
- Vision transcription (`VisionMode`, `VisionCommand`): `vision on|off|status|clear`, `translation on|off`,
  `vision-result ID {json}`, `vision-skip ID`. Pictures taken while vision is on join one FIFO queue (`VisionQueue`),
  handed out one at a time as `vision_item` events over the listen connection: `pcphone listen` sends `vision-listen`,
  and the newest such connection of the selected session receives the items (`VisionListeners`); when it closes or is
  replaced, the item in flight goes back to the queue (a selection change clears the queue anyway). Results become world directions (`ObjectPlacement`, today
  `StationaryPlacement`, 3DoF from the rotation-vector sensor and the lens's `CameraFov`) in an in-memory store
  (`VisionStore`), redrawn over the camera targets as a separate overlay layer (`VisionOverlay`, `VisionMark`). Nothing
  is written to disk; it is cleared when the selected conversation changes and when the app quits.
- `pcphone listen` and `pcphone events` keep the connection open. The app pushes each recognised phrase or event at
  once; there is no polling. After a dropped connection the client reconnects after 2 seconds.

## From speech to the assistant (Whisper engine)

1. The microphone (or the hands-free device's microphone) is read in frames. If the car microphone gives only zeros,
   `CarInputRule` (pure, with checks) decides: one recorder restart, then release and retake the car link (at most once
   a minute, three times in ten minutes), then the phone's microphone and loudspeaker until the car is gone.
2. A speech detector cuts the sound into fragments at pauses of about 0.8 s, 30 s at most.
3. Fragments with too little speech are dropped; the rest go to Whisper on a worker thread.
4. Accepted text is collected; it is sent as one phrase after the wait time (`wait_s`, 1 s by default) once the
   speaker has stopped. New speech before then postpones the send.
5. `pcphone listen` prints the phrase; the assistant reads it between its own steps.
