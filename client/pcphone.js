#!/usr/bin/env node
const net = require('net');
const DRAW_VALUE_OPTIONS = ['--target', '--ttl', '--fade', '--color', '--width', '--id', '--shape', '--text'];
const DRAW_FLAGS = ['--hand', '--add'];
const JOB_OPTIONS = ['title', 'session', 'prompt', 'at', 'repeat', 'time', 'days', 'day', 'cron'];
const NOTIFY_OPTIONS = ['session', 'tag', 'clear'];

const PORT = Number(process.env.PCPHONE_PORT) || 47321;
const HOST = '127.0.0.1';
const RECONNECT_DELAY_MS = 2000;
const SAY_LIMIT_MS = 120 * 1000;
const CAMERA_DIR = '/tmp/pcphone-camera';
const VISION_DIR = '/tmp/pcphone-camera/vision';
const VISION_KEEP = 3;
const CAMERA_KEEP_DEFAULT = 30;
const LOG_FOLLOW_EVERY_MS = 1000;
const IMAGE_LIMIT = 4;
const IMAGE_BYTES_LIMIT = 8 * 1024 * 1024;
const IMAGE_CHUNK_BYTES = 48 * 1024;
const VIEWS_IMAGE_LIMIT = 48;
const VIEWS_BYTES_LIMIT = 24 * 1024 * 1024;
const VIEWS_FENCE = /^```\s*views\s*$/i;
const MODEL_LIMIT = 1;
const MODEL_BYTES_LIMIT = 64 * 1024 * 1024;
const MODEL_FILE = /\.(obj|ply|glb)$/i;

const [command, ...rest] = process.argv.slice(2);

const PHOTO_CHOICES = ['more', 'small', 'medium', 'large', 'full', 'discard'];
const SCREEN_COMMANDS = ['tap', 'swipe', 'back', 'home', 'recents', 'notifications', 'click', 'type', 'read', 'shot', 'current', 'apps', 'open'];

const usage = [
  'pcphone listen [--once] [--timeout SECONDS]   print each phrase as a line of text (a turn the user typed or said while this tab had no AI comes when it listens again, oldest first, as [queued at YYYY-MM-DD HH:MM] before the usual line), and [conversation renamed by the user: NAME] when the user renames it; while this is the selected session, also one [vision] {json} line per vision queue item, one at a time (not with --once): {id, kind interval|snapshot|translate, file, width, height, translate, target, waiting, known:[{id,label,kind,text,box}], texts (translate), rules}; answer each with vision-result or vision-skip',
  'pcphone events [--timeout SECONDS]            print every event as JSON',
  'pcphone say TEXT... [--spoken EXPLANATION] [--plain] [--thread ID] [--image PATH]   show TEXT in the chat (markdown: headings, bold, lists, tables, code, links, ```chart blocks, images ![caption](PATH) where PATH is a local PNG, JPEG or WebP file, shown at chat width, tap for full screen; --image PATH adds one image at the end, may repeat; at most ' + IMAGE_LIMIT + ' images and ' + IMAGE_BYTES_LIMIT / (1024 * 1024) + ' MB per message; a ```views block holds a set of views of one figure, one ![label](PATH) per line, optional first line title: TEXT, shown as one picture in one bubble (tap it for full screen: drag sideways to turn around, up or down for the views from above or below), ordered by the angle in the label (90°, 90 deg, 0° from above, 0° from below), else as listed; a message with a set may carry ' + VIEWS_IMAGE_LIMIT + ' images and ' + VIEWS_BYTES_LIMIT / (1024 * 1024) + ' MB; a ```views block may instead hold one 3D file, ![label](PATH.glb) (OBJ, PLY mesh or Gaussian splat, or GLB, at most ' + MODEL_BYTES_LIMIT / (1024 * 1024) + ' MB, ' + MODEL_LIMIT + ' per message), shown as a still front view; tap it for full screen to turn it in every direction; TEXT - reads it from stdin) and speak it while a voice call is on; with --spoken the voice says only EXPLANATION (a short spoken explanation, never markup read out); --plain sends plain text; --thread ID answers in the thread of message ID (a turn typed there arrives as [typed] [thread:ID] text); prints spoke, stopped or why not spoken, then on a second line "id N", the new message\'s id',
  'pcphone edit ID TEXT... [--plain] [--image PATH]   replace the text of message ID (an id that pcphone say printed in this same session; only your own messages) and move it to the bottom of the chat as the newest message, images and 3D files as in say (a new ```views block replaces the set, so a set can grow as more views arrive), without speaking; the chat marks it "edited" and keeps the earlier versions; TEXT - reads it from stdin',
  'pcphone stop-speaking                         stop the spoken answer',
  'pcphone sessions [--full]                    list the Claude sessions (green = connected, * = selected; voice goes only to the selected one); --full shows whole ids; a name the user gave in the app wins over the tab title; only the user can rename or delete a conversation, in the app; N queued = turns waiting for that tab to listen again; detached = a conversation the user started in the app, tied to no tab, whose messages are never sent',
  'pcphone tab-id                               this tab\'s id as the app knows it (a resumed Claude session keeps its earlier tab id while that tab is gone)',
  'pcphone select ID|NAME                        select the session that receives your voice and may speak',
  'pcphone camera lens [wide|ultrawide|tele]     show or switch the back camera lens while the camera is on (only when the user asks)',
  'pcphone config [wait SECONDS | audio auto|phone | barge-in on|off | rich-text on|off | call-guard on|off | echo on|off | model base|tiny (base by default) | languages auto|en,nl,... | camera-interval SECONDS | camera-source preview|photo | ar-anchor on|off | ar-gpu on|off | ar-occlusion on|off | ar-steady on|off | camera-steady on|off | debug-log on|off | npc-shadow off|soft|core | npc-feet-trim on|off | npc-light on|off | npc-ground-debug on|off | npc-mesh-live on|off | npc-mesh-shade on|off | figure-builder views|hull|depth|triposr | hull-grid 64..192 | hull-tolerance 1..4 | depth-model FOLDER | depth-precision int8|fp32 | npc-view-fade 0..1 | figure-file-up y|z | figure-texture 4096|2048 | mesh-grid auto|64..256 | mesh-threads 1..4 | mesh-min-mb MB | mesh-model FOLDER]   show the settings, choose the Whisper model, set how long to wait for you to carry on (0.5 to 15), choose whether the car or headset route is used (auto) or never (phone); camera-interval sets how often the interval pictures come (1 to 60 seconds, 0 off) and camera-source where they come from (preview: a frame of the live picture, quick, about 1280x960, the default; photo: a full still with focus wait, as before); ar-anchor on runs ARCore while Scan frame is on, so the boxes stay on their objects as you move (about 250 MB memory, more battery), off (the default; AR vision is parked) keeps the plain camera for Scan frame; ar-gpu on draws AR (the camera picture and the figures) with the graphics chip, smoother but experimental, off (the default) draws it with the processor, applied at the next AR start (off also at once); ar-occlusion on (the default) hides the parts of a figure behind real things, only while AR is drawn with the graphics chip; ar-steady on (the default) evens out a shaking AR picture (cropped a little at the edges), also only with the graphics chip; camera-steady on (the default) asks Android for its own stabilization of the normal camera (preview stabilization where offered, else video, else optical), applied when the camera opens next; debug-log on (the default for now) keeps the diagnostic D lines in the app log (measurements such as ar perf, ar heap MB, ar steady shake, the camera and geometry lines, the microphone level once a second), off drops them, while errors and state changes are always logged (debug_log in pcphone status); the figure ground effects are always on, and npc-shadow, npc-feet-trim, npc-light and npc-ground-debug are hidden switches for debugging only: npc-shadow soft (the default) draws a soft dark shadow on the floor shaped like the part of each figure that touches the ground (feet, or legs and dress when seated), core adds a darker core, off draws none; npc-feet-trim on (the default) stands each figure on the placing dot by the bottom centre of its cut-out, sunk a touch into the floor; npc-light on (the default) scales the brightness and tint of the figures to the light ARCore estimates in the room, never very dark, and softens them a little with the graphics chip; npc-ground-debug on (a temporary test, off by default and after a restart) draws the shadow fully black and outlines the contact band in each figure; npc-mesh-live and npc-mesh-shade are hidden switches for figures with a mesh (a 3D file, visual hull, depth fusion or TripoSR) while AR is drawn with the graphics chip: npc-mesh-live on (the default) keeps the mesh of each such figure and draws it in 3D every frame, sharp from any side, and draws its pictures around it only when they are needed (the processor drawing, or this switch off), off shows the pictures drawn around it as before (compare the two; a figure built while it was off has no mesh); npc-mesh-shade on (the default) gives a live 3D file or TripoSR mesh the soft light its pictures get, off shows its bare colours; the microphone always listens only while an AI is attached; figure-builder chooses how the 3D+ button makes a 3D figure from its pictures by default; the Build as row of the angle sheet picks one for a single build (views, the default: the pictures themselves, cut out and lined up, cross-faded by the direction of the camera; hull: a visual hull carved from the silhouettes of all pictures and painted from the photos that see each point best, drawn all around like a 3D file; depth: that visual hull refined with the depth Depth Anything V2 Small estimates in every picture, so hollows no outline shows are carved too, painted and drawn as the hull; triposr: a TripoSR mesh from the picture nearest the front, only here); hull-grid sets the cells of the visual hull over the height of the figure (128 by default, more is finer and slower), hull-tolerance in how many pictures a point must fall outside the figure before it is cut away (2 by default, so one stray AI view cannot cut off a part the others show); depth-model sets the folder with model_int8.onnx or model.onnx of Depth Anything V2 Small (default /sdcard/models/depth-anything-v2-small, else the own folder of the app, /sdcard/Android/data/local.pcphone/files/depth-anything-v2-small), depth-precision which file is tried first (int8, the default, or fp32; the other is the fallback); npc-view-fade sets how much of each step between two views of a 3D+ figure is cross-faded (0.25 by default: one view shows sharp and the next fades in only near the midpoint; 0 switches hard, 1 mixes all the way); figure-file-up sets the up axis of a 3D file (OBJ, PLY or GLB) given to the 3D+ button with a long press (y, the default, as most files; z for scanners that write z up); figure-texture sets the longer side of the picture of a textured GLB on the graphics chip (4096, the default, keeps a 4096 atlas whole; 2048 uses a quarter of the memory), for files loaded after the change; mesh-grid sets the grid of the TripoSR build (auto: 128 while AR runs, 192 otherwise), mesh-threads its model threads (2 by default), mesh-min-mb the free memory a build needs to start (2200 by default), mesh-model the folder with triposr_encoder_int8.onnx and triposr_decoder.onnx (default /sdcard/models/triposr/onnx-fernandotonon, else the own folder of the app, /sdcard/Android/data/local.pcphone/files/triposr); echo on is a test: on the phone route the voice plays in call mode, the default echo canceller of Android is switched off and barge-in is decided on sound',
  'pcphone audio                                 show which audio devices are connected and whether the car route is in use',
  'pcphone pause | resume | status | quit       status prints the app state as JSON; queued_messages counts the turns waiting per conversation ("name (id)": N)',
  'pcphone sound on|off       the voice (sound out), apart from the microphone; off at every start',
  'pcphone received                              the AI tells the app it got the request: the green dot pulses for 5 seconds and the chat shows typing dots until the AI replies (at most 5 minutes)',
  'pcphone idle                                  the AI is done without a reply in the chat: the typing dots stop',
  'pcphone tap X Y | swipe X1 Y1 X2 Y2 [MS]     tap or swipe at screen pixels',
  'pcphone back | home | recents | notifications',
  'pcphone click TEXT | type TEXT                click the item named TEXT, type into the focused field',
  'pcphone read                                  list the text items visible on screen as JSON',
  'pcphone shot [FILE]                           save a screenshot as a PNG file',
  'pcphone photo [more|small|medium|large|full|discard] [FILE]   camera mode: take a new full-resolution still photo (focus first, for reading small text) and save it small, or show the same photo heavier (more), or drop it (discard)',
  'pcphone pictures                              list the pictures taken with the camera button; they stay in the app, also when the eye or the app is closed, until the user deletes them in the app settings',
  'pcphone picture ID [small|medium|large|full] [FILE]   save one of those pictures as a file (medium, /tmp/pcphone-camera/frame-ID.jpg)',
  'pcphone camera-watch [--size small|medium|large|full] [--dir DIR] [--keep N] [--timeout SECONDS]   camera mode: print one JSON line per new camera picture (every 1 to 60 seconds while the interval pictures are on, from the live preview by default, "source":"preview"; and when the user taps the snapshot button, a full still, "source":"photo") and save it as a file, keeping the N newest (30); the files stay when the watch ends and are deleted when the PC Phone app shuts down or the user deletes the pictures in the app settings (after a shutdown, camera button pictures can be fetched again with picture ID); start it as a background monitor',
  'pcphone log [LINES] [--follow] [--save FILE]   the app log: states, starts and stops, what is received, sent and handed over, and once a second the microphone level (a diagnostic D line, see config debug-log); the last LINES (100), live with --follow, or everything kept (about 10 MB) with --save; never what the user said or typed',
  'pcphone capture SECONDS [FILE]                 save the exact sound the speech detector gets now (1 to 30 seconds, call mode only) as FILE (/tmp/pcphone-capture.wav), and its score per 32 ms as FILE.json (-1: skipped while the app spoke); it contains what was said: delete it after use',
  'pcphone current | apps | open NAME            front app, launchable apps, open an app by name or package',
  'pcphone whisper-selftest                      transcribe the bundled sample with the built-in Whisper engine and show the speed',
  'pcphone job add --title T --session S --prompt -|TEXT (--at "YYYY-MM-DD HH:MM" | --repeat daily|weekdays|monthly --time HH:MM [--days mon,wed,fri] [--day N] | --cron "30 8 * * 1-5")   save a scheduled job: a prompt for the named session (- reads it from stdin); when due the user gets a notification and only the user\'s Execute sends it, as [typed] [scheduled job] PROMPT',
  'pcphone draw rect|ellipse X Y W H [LABEL] | circle CX CY R [LABEL] | line X1 Y1 X2 Y2 | text X Y TEXT  [--target screen|camera-chat|camera-pane] [--ttl MS] [--fade MS] [--color C] [--width DP] [--id ID] [--hand] [--add]   draw on the screen (default) or on the camera picture; numbers are 0..1 of the target (the visible camera picture, not its bars), a circle\'s R is a share of the shorter side; shapes never take a touch and go after --ttl (10000; 0 = until cleared); --hand draws rect, ellipse and circle as a pen stroke traced on; --add keeps the shapes already there (same --id replaces); prints the app\'s JSON answer',
  'pcphone draw point X Y W H [LABEL] [--shape oval|rect|circle] [--ttl MS] [--target T] | point --text TEXT [LABEL]   point something out: a hand-drawn oval (or rect, circle) traced around the box, fading out after --ttl (4000); --text finds the item by its text as pcphone read sees it (screen only)',
  'pcphone draw json -|JSON                      send a whole scene: {"target":"screen","mode":"replace|add","ttl_ms":10000,"fade_ms":0,"units":"norm|px","shapes":[{"type":"rect","x":..,"y":..,"w":..,"h":..,"label":"..","color":"red","style":"hand","draw_ms":500}]}; - reads it from stdin',
  'pcphone draw clear [--target T]               remove the drawings of one target, or of all',
  'pcphone vision on|off|status|clear              vision transcription (the floating panel\'s scan button): while on, every camera picture (interval pictures = continuous, the camera button = one-shot) joins one first-in-first-out queue for the AI; clear forgets the queue and every object known in this session; prints the vision status',
  'pcphone translation on|off                     with vision on, also translate text objects into English (off by default); turning it on queues the known texts for translation',
  'pcphone vision-result ID -|JSON               the objects found in item ID: {"objects":[{"label":"..","kind":"text|object","text":"original words","translation":"English, only when the item says translate","detail":"..","box":{"x":..,"y":..,"w":..,"h":..},"same_as":KNOWN_ID}]}, box 0..1 of the picture; label people only "person"; - reads stdin',
  'pcphone arprobe start|stop|status             debug only: ARCore tracking test; start refuses while the camera view is on, logs one "arprobe" line per second to the app log (pcphone log), stops by itself after 10 minutes; status prints tracking, pose, fps, first_tracking_ms, depth, native_heap_mb and error as JSON',
  'pcphone npc load FILE.glb [--label TEXT] [--rig DIR] | open [HASH|latest] [LABEL] | close  animate a rigged GLB (skeleton) in the full-screen 3D view: load posts it as a chat 3D message and opens it (the NPC plug-in files in DIR, or in FILE.npc/ next to it, go along for that model: role_map.json, joint_ranges.json, corrective_drivers.json, shape_names.json; without a joint table the generic humanoid profile by role applies); open shows a chat 3D file again; while it is open: state | clips | expressions | joints [TEXT] | play CLIP [loop|once] [speed S] [fade SEC] | stop [fade SEC] | pause | resume | blend CLIP W|off | expression NAME W|off [fade SEC] | look-at camera|X Y Z|off [weight W] [fade SEC] | pose JOINT RX RY RZ|off|clear [fade SEC] (degrees about the parent axes, from the rest pose) | reach left|right X Y Z|off [fade SEC] | blink on|off (automatic blink, on by default) | lock JOINT | unlock JOINT|all | reset | undo | redo (these three act on the targeted NPC, else on the AR figures placement) | save-pose NAME (then play pose:NAME) | rig-data FILE.json [MODEL] | root lower H|shift X Z|tilt FORWARD [SIDE]|turn DEG|off [fade SEC] (the whole body by its hips, on top of the clip; standing feet stay planted) | foot left|right plant|lift [X Y Z] [fade SEC] (foot locking; lift with a point moves the foot there) | contact PART X Y Z|PART off|clear [fade SEC] (full-body IK: left-hand, right-hand, left-foot, right-foot, left-knee, right-knee pinned to points, solved together) | floor on|off (no body part below the floor while posing; on by default) | sequence FILE.json [speed S]|stop (a pose timeline the AI writes: {"loop": false, "keys": [{"t": SEC, "root": {"lower": H, "shift": [X, Z], "tilt": [F, S], "turn": DEG}, "poses": {"JOINT or VRM role": [RX, RY, RZ] or null}, "contacts": {"PART": [X, Y, Z] or "plant" or null}, "hands": {"left": "fist" or ["grip", W] or null}}, ...]}, eased between keys, within the limits, collisions and floor) | hand left|right relaxed|fist|point|grip|open [WEIGHT] [FADE]|off [FADE] (finger poses over the clip, blended, each finger joint within its limits) | target ar|viewer (which NPC these act on: the selected animated figure in the AR camera view, a rigged GLB placed with 3D+ long press, or the full-screen view; the one used last otherwise; look-at camera there means the phone; reset, undo and redo there follow the AR pane mode: the pose in Pose mode, the placement in Camera mode); positions are in the figure frame: origin between the feet, +x her left, +y up, +z her front, 1 = her height; prints the npc_anim answer as JSON (playing, time, expressions, poses, locks, look_at, reach, can_undo, fps...); every change is also broadcast as npc_anim_state',
  'pcphone npc status|clear|height M|hide N|show N|undo|redo|reset  NPC figures in the camera pane (upload a picture with the pane\'s figure button, AR starts by itself, without Scan frame, then tap a spot to place it, drag to move it, pinch to size it, twist to lean it, Fix here to fix it, slide the yellow turn handle beside the placing dot left or right to turn a 3D figure (a 2D figure has a mirror handle there instead: a tap flips it left to right), then twist two fingers on a fixed 3D figure to turn it around its vertical axis (which way it faces), attach more photos to add figures, tap a figure\'s thumbnail in the list on the left to adjust it again, its X removes it, the eye in its bottom left corner hides it (crossed-out eye, thumbnail dimmed) and shows it again where it was; offline, nothing goes to the AI): status prints npc_pending, npc_placed, npc_figures, npc_ids (the placed figures\' ids in attach order), npc_hidden (the hidden ones among them), npc_mirrored (the mirrored 2D ones), npc_cutout_ms, npc_height_m (the current figure\'s), npc_lean_deg (its lean in the picture), npc_default_height_m, npc_state, npc_message, npc_movable, camera_zoom and pane_fullscreen as JSON, plus npc_views (the views of every figure, 1 for a 2D figure), npc_build_pct (progress of the 3D build, -1 when none), npc_3d_source (what the latest 3D build was made from: pictures or file), npc_3d_triangles (the triangles of its 3D file), npc_3d_views (its views), mesh_queue (TripoSR builds waiting) and mesh_building (id/percent); the 3D+ button under the figure button builds one 3D figure from several pictures: pick them, set each one\'s angle around the figure (0 front, 90 its left, 180 back; file names with view-DDD or view-DDD-eEE fill it in) and height (-30 to +60), then Build 3D; a long press on 3D+ takes one 3D file instead: an OBJ or PLY mesh (up to 64 MB and 1.5 million triangles; vertex colours, no textures yet) or a Gaussian splat PLY in Brush\'s layout (x y z, scale_0..2, opacity, rot_0..3, f_dc_0..2; up to 320 MB and 1 million splats; base colour only, higher spherical-harmonic bands f_rest_* are ignored), drawn from every side and from above and below; clear removes the waiting and the placed figures; height sets the height new figures start with, in metres (default 1.7); hide N and show N hide or show the placed figure with id N, as its eye does; undo, redo and reset act on the figure being adjusted (yellow border), as the arrows and the reset button at the pane\'s bottom do: every move, pinch and twist, turn or mirror flip is one step of that figure\'s own history, and reset puts it back as it was first placed (where, height, lean, no turn, not mirrored), itself undoable; status also prints npc_selected (that figure\'s id, 0 when none), npc_can_undo, npc_can_redo and npc_can_reset',
  'pcphone vision-skip ID                        give up on item ID (nothing found or not readable); the next item comes',
  'pcphone notify TITLE TEXT...|- [--tag KEY] [--session NAME]   nudge the user with an urgent phone notification (sound, vibration, banner) when they must do something (log in, approve, decide): TITLE up to 80 characters, TEXT up to 1000 (- reads it from stdin); it also goes into this session\'s chat as an [alert] note and, during a voice call, is spoken as Alert from SESSION: TITLE; a tap only shows this conversation (the voice stays where it is); the same --tag (else the same title) replaces the shown alert in place; at most 5 per session in 10 minutes; prints one JSON line',
  'pcphone notify --clear KEY [--session NAME]   remove your shown alert with that --tag (or that title when it had no tag), for example once the user has done it',
  'pcphone job list | show ID | edit ID [options of add] | remove ID | on ID | off ID   list, show (full prompt and history), change, delete, switch a scheduled job on or off; one JSON line per job'
].join('\n');

function optionValue(name) {
  const index = rest.indexOf(name);
  return index === -1 ? null : rest[index + 1];
}

function readToken() {
  const file = process.env.PCPHONE_TOKEN_FILE || require('path').join(require('os').homedir(), '.pcphone-token');
  try {
    return require('fs').readFileSync(file, 'utf8').trim();
  } catch (error) {
    console.error('cannot read the access token file ' + file + ' (' + error.message + ')');
    process.exit(4);
  }
}

// The Claude Code process this command runs under, found by walking up the process parents: { pid, start } or null.
// Only a command started by a living Claude conversation announces itself as that conversation. A helper started
// from a conversation and then detached (a logger, a nohup script) inherits CLAUDE_CODE_SESSION_ID but has no Claude
// among its parents, so it connects anonymously and never shows up in the app's menu or gets selected by name.
function claudeAncestor() {
  const fs = require('fs');
  try {
    let pid = String(process.ppid);
    for (let depth = 0; depth < 40 && pid && pid !== '0' && pid !== '1'; depth++) {
      const args = fs.readFileSync('/proc/' + pid + '/cmdline', 'utf8').split('\0');
      const isClaude = require('path').basename(args[0]) === 'claude'
        || args.some((arg) => arg.includes('@anthropic-ai/claude-code'));
      if (isClaude) {
        return { pid, start: processStart(pid) };
      }
      const stat = fs.readFileSync('/proc/' + pid + '/stat', 'utf8');
      pid = stat.slice(stat.lastIndexOf(')') + 2).split(' ')[1];
    }
  } catch (unreadable) {
    return null;
  }
  return null;
}

function processStart(pid) {
  try {
    const stat = require('fs').readFileSync('/proc/' + pid + '/stat', 'utf8');
    return stat.slice(stat.lastIndexOf(')') + 2).split(' ')[19];
  } catch (gone) {
    return null;
  }
}

// A waiting command (say, listen, events, camera-watch, log --follow) ends by itself when the Claude that started it
// is gone, instead of lingering as an orphan that keeps a connection to the app open. The start time guards against
// a reused pid. Detached helpers have no Claude parent and are not affected.
const CLAUDE_PARENT = claudeAncestor();
const ORPHAN_CHECK_MS = 5000;
if (CLAUDE_PARENT) {
  setInterval(() => {
    if (processStart(CLAUDE_PARENT.pid) !== CLAUDE_PARENT.start) {
      process.exit(0);
    }
  }, ORPHAN_CHECK_MS).unref();
}

// The conversation's entry is the Termux tab it runs in: the "bash -l" whose parent is the Termux app, found by
// walking up the process parents. Its pid plus start time stay the same while the tab is open, so a Claude started
// again in the same tab keeps the entry. Outside a Termux tab (for example a detached tmux) the session id is used.
// A Claude session keeps its conversation in the app when it comes back in a new Termux tab (resumed or
// reinstated after the tab was killed): the first tab id a Claude session used is remembered in
// ~/.pcphone-tabs/<session id>, and reused while that tab's process is gone. A live old tab is never taken over.
function termuxTab(sessionId) {
  const live = liveTermuxTab(sessionId);
  return rememberedTab(sessionId, live, tabAlive);
}

function tabAlive(id) {
  const match = /^tab-(\d+)-(\d+)$/.exec(id || '');
  if (!match) {
    return false;
  }
  try {
    const text = require('fs').readFileSync('/proc/' + match[1] + '/stat', 'utf8');
    return text.slice(text.lastIndexOf(')') + 2).split(' ')[19] === match[2];
  } catch (gone) {
    return false;
  }
}

function rememberedTab(sessionId, live, alive, dir) {
  const fs = require('fs');
  const path = require('path');
  if (!sessionId || !/^[A-Za-z0-9-]+$/.test(sessionId) || !/^tab-/.test(live || '')) {
    return live;
  }
  const folder = dir || process.env.PCPHONE_TABS_DIR || path.join(require('os').homedir(), '.pcphone-tabs');
  const file = path.join(folder, sessionId);
  let old = '';
  try {
    old = fs.readFileSync(file, 'utf8').trim();
  } catch (none) {
    old = '';
  }
  if (old && old !== live && /^tab-\d+-\d+$/.test(old) && !alive(old)) {
    return old;
  }
  if (old !== live) {
    try {
      fs.mkdirSync(folder, { recursive: true });
      fs.writeFileSync(file, live + '\n');
    } catch (unwritable) {
      // without the file the session simply keeps today's behaviour
    }
  }
  return live;
}

function liveTermuxTab(sessionId) {
  const fs = require('fs');
  const statOf = (pid) => {
    const text = fs.readFileSync('/proc/' + pid + '/stat', 'utf8');
    return text.slice(text.lastIndexOf(')') + 2).split(' ');
  };
  try {
    let pid = process.pid;
    for (let depth = 0; depth < 40; depth++) {
      const parent = statOf(pid)[1];
      let parentCommand = '';
      try {
        parentCommand = fs.readFileSync('/proc/' + parent + '/cmdline', 'utf8').split('\0')[0];
      } catch (unreadable) {
        parentCommand = '';
      }
      if (parentCommand === 'com.termux') {
        return 'tab-' + pid + '-' + statOf(pid)[19];
      }
      if (!parent || parent === '0' || parent === '1') {
        break;
      }
      pid = parent;
    }
  } catch (gone) {
    return sessionId;
  }
  return sessionId;
}

// The name shown in the app is the one Termux shows on the tab: the session's title from its Claude Code transcript
// (customTitle, set with /rename; else the automatic aiTitle), the newest one, read backwards from the end of the
// file; else the folder name.
function sessionTitle(sessionId) {
  const fs = require('fs');
  const path = require('path');
  const projects = path.join(require('os').homedir(), '.claude', 'projects');
  const folder = path.basename(process.cwd());
  let file = null;
  try {
    for (const project of fs.readdirSync(projects)) {
      const candidate = path.join(projects, project, sessionId + '.jsonl');
      if (fs.existsSync(candidate)) {
        file = candidate;
        break;
      }
    }
  } catch (noProjects) {
    return folder;
  }
  if (!file) {
    return folder;
  }
  const CHUNK = 4 * 1024 * 1024;
  const OVERLAP = 64 * 1024;
  const custom = /"customTitle":"((?:[^"\\]|\\.)*)"/g;
  const automatic = /"aiTitle":"((?:[^"\\]|\\.)*)"/g;
  const lastMatch = (pattern, text) => {
    let match;
    let found = null;
    pattern.lastIndex = 0;
    while ((match = pattern.exec(text))) {
      found = match[1];
    }
    return found === null ? null : JSON.parse('"' + found + '"');
  };
  let descriptor;
  try {
    descriptor = fs.openSync(file, 'r');
    const size = fs.fstatSync(descriptor).size;
    let newestAutomatic = null;
    for (let end = size; end > 0; end -= CHUNK) {
      const start = Math.max(0, end - CHUNK - OVERLAP);
      const buffer = Buffer.alloc(end - start);
      fs.readSync(descriptor, buffer, 0, buffer.length, start);
      const text = buffer.toString('utf8');
      const title = lastMatch(custom, text);
      if (title) {
        return title;
      }
      if (newestAutomatic === null) {
        newestAutomatic = lastMatch(automatic, text);
      }
    }
    return newestAutomatic || folder;
  } catch (unreadable) {
    return folder;
  } finally {
    if (descriptor !== undefined) {
      fs.closeSync(descriptor);
    }
  }
}

function connect(onEvent, onClose, onError) {
  const socket = net.createConnection({ host: HOST, port: PORT });
  let buffer = '';
  socket.setEncoding('utf8');
  socket.write('auth ' + readToken() + '\n');
  const sessionId = process.env.CLAUDE_CODE_SESSION_ID;
  if (sessionId && CLAUDE_PARENT) {
    const name = sessionTitle(sessionId).replace(/[\r\n]/g, ' ');
    socket.write('hello ' + termuxTab(sessionId) + ' 1 ' + name + '\n');
  }
  socket.on('data', (chunk) => {
    buffer += chunk;
    let newline = buffer.indexOf('\n');
    while (newline !== -1) {
      const line = buffer.slice(0, newline);
      buffer = buffer.slice(newline + 1);
      const event = JSON.parse(line);
      if (event.event === 'auth') {
        if (!event.ok) {
          console.error('the PC Phone app rejected the access token');
          process.exit(4);
        }
      } else {
        onEvent(event);
      }
      newline = buffer.indexOf('\n');
    }
  });
  socket.on('error', onError || ((error) => {
    console.error('cannot reach the PC Phone app on ' + HOST + ':' + PORT + ' (' + error.message + '). Open the app PC Phone first.');
    process.exit(2);
  }));
  socket.on('close', onClose);
  return socket;
}

function exitAfter(seconds) {
  if (seconds) {
    setTimeout(() => process.exit(0), Number(seconds) * 1000);
  }
}

if (command === 'listen' || command === 'events') {
  const once = rest.includes('--once');
  let phraseTaken = false;
  const attach = () => {
    const socket = connect((event) => {
      if (once && phraseTaken) {
        return;
      }
      if (command === 'events') {
        console.log(JSON.stringify(event));
        return;
      }
      const line = listenLine(event);
      if (line === null) {
        return;
      }
      console.log(line);
      if (event.event === 'phrase') {
        phraseTaken = true;
        socket.write('ack ' + event.id + '\n', () => {
          if (once) {
            process.exit(0);
          }
        });
      }
    }, () => setTimeout(attach, RECONNECT_DELAY_MS), (error) => {
      if (command === 'listen' && error && error.code === 'ECONNREFUSED') {
        clearVisionFiles();
      }
    });
    socket.write('subscribe\n');
    if (command === 'listen') {
      socket.write(once ? 'take\n' : 'take\nvision-listen\n');
    }
  };
  attach();
  exitAfter(optionValue('--timeout'));
} else if (command === 'say') {
  const thread = optionValue('--thread');
  if (thread !== null && !/^\d+$/.test(thread)) {
    console.error('--thread needs the id of the thread\'s first message');
    process.exit(1);
  }
  const plain = rest.includes('--plain') && thread === null;
  const spoken = optionValue('--spoken') || '';
  const message = withImages(messageText(rest, ['--spoken', '--thread', '--image'], ['--plain']), optionValues(rest, '--image'));
  const text = message.text;
  refusePlainImages(message);
  let sayId = null;
  const finishSay = (line) => {
    console.log(line);
    if (sayId !== null) {
      console.log('id ' + sayId);
    }
    process.exit(0);
  };
  const socket = connect((event) => {
    if (event.event === 'said') {
      sayId = event.id;
      return;
    }
    if (event.event === 'error' && event.where === 'say') {
      console.error(event.message);
      process.exit(1);
    }
    if (event.event === 'spoke' || event.event === 'stopped' || event.event === 'spoke_failed') {
      finishSay(event.event);
    }
    if (event.event === 'not_spoken') {
      finishSay(event.reason === 'sound_off' ? 'shown in the chat only (sound off)' : 'not spoken (not the selected session)');
    }
  }, () => process.exit(0));
  // The app answers spoke or stopped when the voice ends (at most 20 s held while the user talks, then the speech
  // itself). Never wait longer than SAY_LIMIT_MS: the message is in the chat by then, and the voice goes on anyway.
  setTimeout(() => {
    finishSay('no answer from the app within ' + (SAY_LIMIT_MS / 1000) + ' s; the message is in the chat');
  }, SAY_LIMIT_MS).unref();
  if (plain) {
    socket.write('say ' + text.replace(/[\r\n]+/g, ' ') + '\n');
  } else {
    sendImages(socket, message.images);
    sendModels(socket, message.models);
    socket.write('say-rich ' + Buffer.from(JSON.stringify({ text, spoken, thread: Number(thread || 0), plain: rest.includes('--plain') }), 'utf8').toString('base64') + '\n');
  }
} else if (command === 'edit') {
  editCommand();
} else if (command === 'tab-id') {
  console.log(termuxTab(process.env.CLAUDE_CODE_SESSION_ID));
  process.exit(0);
} else if (command === 'sessions') {
  const socket = connect((event) => {
    if (event.event === 'sessions') {
      for (const session of event.sessions) {
        console.log((session.green ? 'green' : 'grey ') + (session.selected ? ' *' : '  ') + ' ' + (rest[0] === '--full' ? session.id : session.id.slice(0, 8)) + '  ' + session.name + '  (' + session.messages + ' messages' + (session.queued ? ', ' + session.queued + ' queued' : '') + ')' + (session.detached ? '  detached' : ''));
      }
      process.exit(0);
    }
  }, () => process.exit(0));
  socket.write('sessions\n');
} else if (command === 'camera' && rest[0] === 'lens') {
  const socket = connect((event) => {
    if (event.event === 'camera_lens') {
      console.log(event.lens || 'camera off');
      process.exit(0);
    }
    if (event.event === 'error' && event.where === 'camera lens') {
      console.log(event.message);
      process.exit(1);
    }
  }, () => process.exit(0));
  socket.write(('camera lens ' + rest.slice(1).join(' ')).trim() + '\n');
} else if (command === 'select') {
  oneShot('select ' + rest.join(' '));
} else if (command === 'clear-chats') {
  console.error('refused: only the user can delete chat messages or clear the chat history, in the app');
  process.exit(1);
} else if (command === 'stop-speaking') {
  oneShot('stop');
} else if (command === 'quit') {
  clearCameraFrames(CAMERA_DIR);
  clearVisionFiles();
  oneShot(command);
} else if (command === 'pause' || command === 'resume' || command === 'received' || command === 'idle') {
  oneShot(command);
} else if (command === 'sound' && (rest[0] === 'on' || rest[0] === 'off')) {
  oneShot('sound ' + rest[0]);
} else if (command === 'audio') {
  const socket = connect((event) => {
    if (event.event === 'audio') {
      console.log(JSON.stringify(event));
      process.exit(0);
    }
  }, () => process.exit(0));
  socket.write('audio\n');
} else if (command === 'config') {
  let states = 0;
  const socket = connect((event) => {
    if (event.event === 'error') {
      console.error(event.message);
      process.exit(1);
    } else if (event.event === 'state') {
      states += 1;
      if (states === 2) {
        console.log(JSON.stringify(event));
        process.exit(0);
      }
    }
  }, () => process.exit(0));
  socket.write(['config', ...rest].join(' ') + '\n');
  setTimeout(() => process.exit(0), 2000);
} else if (command === 'whisper-selftest') {
  whisperSelftestCommand();
} else if (command === 'camera-watch') {
  cameraWatchCommand();
} else if (command === 'capture') {
  captureCommand();
} else if (command === 'log') {
  logCommand();
} else if (command === 'pictures') {
  picturesCommand();
} else if (command === 'picture') {
  savedPictureCommand();
} else if (command === 'photo') {
  photoCommand();
} else if (command === 'job') {
  jobCommand();
} else if (command === 'notify') {
  notifyCommand();
} else if (command === 'draw') {
  drawCommand();
} else if (command === 'vision' || command === 'translation') {
  visionStatusCommand();
} else if (command === 'arprobe') {
  arprobeCommand();
} else if (command === 'npc') {
  npcCommand();
} else if (command === 'vision-result') {
  visionAnswerCommand('vision_result');
} else if (command === 'vision-skip') {
  visionAnswerCommand('vision_skip');
} else if (SCREEN_COMMANDS.includes(command)) {
  screenCommand();
} else if (command === 'status') {
  connect((event) => {
    console.log(JSON.stringify(event));
    process.exit(0);
  }, () => process.exit(0));
} else {
  console.error(usage);
  process.exit(1);
}

function screenCommand() {
  const shotFile = command === 'shot' ? (rest[0] || '/tmp/pcphone-shot.png') : null;
  const line = command === 'shot' ? 'shot' : [command, ...rest].join(' ');
  const socket = connect((event) => {
    if (event.event !== 'screen') {
      return;
    }
    if (shotFile && event.ok) {
      require('fs').writeFileSync(shotFile, Buffer.from(event.png, 'base64'));
      console.log(JSON.stringify({ ok: true, file: shotFile }));
    } else {
      console.log(JSON.stringify(event));
    }
    process.exit(event.ok ? 0 : 1);
  }, () => process.exit(0));
  socket.write(line + '\n');
  setTimeout(() => {
    console.error('no answer from the app');
    process.exit(3);
  }, 15000);
}

function whisperSelftestCommand() {
  const socket = connect((event) => {
    const failed = event.event === 'error' && String(event.where).startsWith('whisper-selftest');
    if (event.event !== 'whisper_selftest' && !failed) {
      return;
    }
    console.log(JSON.stringify(event));
    process.exit(failed ? 1 : 0);
  }, () => process.exit(0));
  socket.write('whisper-selftest\n');
  setTimeout(() => {
    console.error('no answer from the app');
    process.exit(3);
  }, 180000);
}

function cameraFrameFiles(dir) {
  const fs = require('fs');
  const path = require('path');
  try {
    return fs.readdirSync(dir)
      .filter((name) => name.startsWith('frame-'))
      .map((name) => path.join(dir, name))
      .sort((a, b) => fs.statSync(a).mtimeMs - fs.statSync(b).mtimeMs);
  } catch (error) {
    return [];
  }
}

function clearCameraFramesUpTo(dir, clearedAtMs) {
  const fs = require('fs');
  return cameraFrameFiles(dir).filter((file) => {
    try {
      if (fs.statSync(file).mtimeMs <= clearedAtMs) {
        fs.unlinkSync(file);
        return false;
      }
    } catch (error) {
      return false;
    }
    return true;
  });
}

function clearCameraFrames(dir) {
  for (const file of cameraFrameFiles(dir)) {
    try {
      require('fs').unlinkSync(file);
    } catch (error) {
    }
  }
}

function cameraWatchCommand() {
  const fs = require('fs');
  const path = require('path');
  const level = optionValue('--size') || 'medium';
  const dir = optionValue('--dir') || CAMERA_DIR;
  const keepNewest = Math.max(1, Number(optionValue('--keep')) || CAMERA_KEEP_DEFAULT);
  fs.mkdirSync(dir, { recursive: true });
  let saved = cameraFrameFiles(dir);
  const prune = () => {
    while (saved.length > keepNewest) {
      fs.unlink(saved.shift(), () => {});
    }
  };
  prune();
  const appGone = (error) => {
    if (error && error.code === 'ECONNREFUSED') {
      clearCameraFrames(dir);
      saved.length = 0;
    }
  };
  const fetchPicture = (frame) => {
    const request = connect((event) => {
      if (event.event !== 'photo' && event.event !== 'error') {
        return;
      }
      request.destroy();
      if (event.event === 'error' || !event.ok || !event.jpeg) {
        console.log(JSON.stringify({ frame: frame.id, kind: frame.kind, error: event.message || event.error || 'no picture' }));
        return;
      }
      const file = path.join(dir, 'frame-' + frame.id + '.jpg');
      fs.writeFileSync(file, Buffer.from(event.jpeg, 'base64'));
      if (!saved.includes(file)) {
        saved.push(file);
      }
      prune();
      console.log(JSON.stringify({ frame: frame.id, kind: frame.kind, file, width: event.width, height: event.height, source: frame.source || event.source }));
    }, () => {}, () => {});
    request.write((frame.saved ? 'picture ' + frame.id + ' ' : 'photo newest ') + level + '\n');
  };
  const attach = () => {
    const socket = connect((event) => {
      if (event.event === 'camera_frame') {
        fetchPicture(event);
      } else if (event.event === 'pictures' || event.event === 'pictures_cleared') {
        saved = clearCameraFramesUpTo(dir, event.cleared_at);
      }
    }, () => setTimeout(attach, RECONNECT_DELAY_MS), appGone);
    socket.write('subscribe\npictures\n');
  };
  attach();
  exitAfter(optionValue('--timeout'));
}

function captureCommand() {
  const fs = require('fs');
  const seconds = Number(rest[0]);
  const file = rest[1] || '/tmp/pcphone-capture.wav';
  const socket = connect((event) => {
    if (event.event !== 'sound_sample') {
      return;
    }
    if (!event.ok) {
      console.error(event.error);
      process.exit(1);
    }
    fs.writeFileSync(file, Buffer.from(event.wav, 'base64'), { mode: 0o600 });
    const details = { first_frame: event.first_frame, frames: event.frames, complete: event.complete, scores: event.scores };
    fs.writeFileSync(file + '.json', JSON.stringify(details), { mode: 0o600 });
    console.log(JSON.stringify({ ok: true, file, scores_file: file + '.json', frames: event.frames, complete: event.complete }));
    process.exit(0);
  }, () => process.exit(1));
  socket.write('capture ' + rest[0] + '\n');
  exitWithoutAnswerAfter(((seconds || 0) + 15) * 1000);
}

function logCommand() {
  if (rest.includes('--follow')) {
    followLog();
    return;
  }
  const file = optionValue('--save');
  const count = /^\d+$/.test(rest[0] || '') ? Number(rest[0]) : 100;
  const socket = connect((event) => {
    if (event.event !== 'app_log') {
      return;
    }
    if (event.error) {
      console.error(event.error);
      process.exitCode = 1;
    } else if (file) {
      require('fs').writeFileSync(file, event.text);
      console.log(JSON.stringify({ ok: true, file, bytes: Buffer.byteLength(event.text) }));
    } else {
      console.log(event.text.trimEnd().split('\n').slice(-Math.max(1, count)).join('\n'));
    }
    socket.destroy();
  }, () => process.exit());
  socket.write('log\n');
  exitWithoutAnswerAfter(30000);
}

function followLog() {
  let newest = null;
  const attach = () => {
    let nextRequest;
    const socket = connect((event) => {
      if (event.event !== 'app_log') {
        return;
      }
      const lines = newest === null ? event.lines.slice(-20) : event.lines;
      newest = event.newest;
      for (const line of lines) {
        console.log(line);
      }
      nextRequest = setTimeout(() => socket.write('log after ' + newest + '\n'), LOG_FOLLOW_EVERY_MS);
    }, () => {
      clearTimeout(nextRequest);
      setTimeout(attach, RECONNECT_DELAY_MS);
    }, () => {});
    socket.write('log after ' + (newest || 0) + '\n');
  };
  attach();
  exitAfter(optionValue('--timeout'));
}

function picturesCommand() {
  const socket = connect((event) => {
    if (event.event === 'pictures' || event.event === 'photo') {
      console.log(JSON.stringify(event));
      process.exit(event.event === 'pictures' ? 0 : 1);
    }
  }, () => process.exit(0));
  socket.write('pictures\n');
  exitWithoutAnswerAfter(15000);
}

function savedPictureCommand() {
  const id = rest[0];
  const level = PHOTO_CHOICES.includes(rest[1]) ? rest[1] : 'medium';
  const file = (PHOTO_CHOICES.includes(rest[1]) ? rest[2] : rest[1]) || require('path').join(CAMERA_DIR, 'frame-' + id + '.jpg');
  if (!/^\d+$/.test(id || '')) {
    console.error('give the number of the picture, see pcphone pictures');
    process.exit(1);
  }
  const socket = connect((event) => {
    if (event.event !== 'photo') {
      return;
    }
    if (event.ok) {
      require('fs').mkdirSync(require('path').dirname(file), { recursive: true });
      require('fs').writeFileSync(file, Buffer.from(event.jpeg, 'base64'));
      console.log(JSON.stringify({ ok: true, file, level: event.level, width: event.width, height: event.height, bytes: event.bytes, source: event.source }));
    } else {
      console.log(JSON.stringify(event));
    }
    process.exit(event.ok ? 0 : 1);
  }, () => process.exit(0));
  socket.write('picture ' + id + ' ' + level + '\n');
  exitWithoutAnswerAfter(30000);
}

function exitWithoutAnswerAfter(milliseconds) {
  setTimeout(() => {
    console.error('no answer from the app');
    process.exit(3);
  }, milliseconds);
}

function photoCommand() {
  const choice = PHOTO_CHOICES.includes(rest[0]) ? rest[0] : '';
  const fileArgument = choice === '' ? rest[0] : rest[1];
  const file = fileArgument || '/tmp/pcphone-photo.jpg';
  const socket = connect((event) => {
    if (event.event !== 'photo') {
      return;
    }
    if (event.ok && event.jpeg) {
      require('fs').writeFileSync(file, Buffer.from(event.jpeg, 'base64'));
      console.log(JSON.stringify({ ok: true, file, level: event.level, width: event.width, height: event.height, bytes: event.bytes, age_ms: event.age_ms, source: event.source }));
    } else {
      console.log(JSON.stringify(event));
    }
    process.exit(event.ok ? 0 : 1);
  }, () => process.exit(0));
  socket.write(('photo ' + choice).trim() + '\n');
  setTimeout(() => {
    console.error('no answer from the app');
    process.exit(3);
  }, 30000);
}

// The words of a message without the options; a single - reads the message from stdin.
function messageText(args, valueOptions, flags) {
  const words = args.filter((word, index) => !flags.includes(word) && !valueOptions.includes(word) && !valueOptions.includes(args[index - 1]));
  const text = words.join(' ');
  return text === '-' ? require('fs').readFileSync(0, 'utf8').replace(/\n+$/, '') : text;
}

function optionValues(args, name) {
  return args.filter((word, index) => index > 0 && args[index - 1] === name);
}

// The app cannot read Termux files: each local image ![alt](PATH) outside fenced code or inside a ```views block, and
// each --image PATH added at the end, becomes ![alt](attachment:N) and its bytes go to the app ahead of the message
// (sendImages). The same file twice is sent once. A 3D file (OBJ, PLY, GLB) inside a ```views block becomes
// ![alt](model:N) and goes ahead the same way (sendModels); the block then holds only that file. Exits with the reason
// when a file is missing, not an image or 3D file, or over the limits.
function withImages(text, extraPaths) {
  const fs = require('fs');
  const path = require('path');
  const files = [];
  const models = [];
  const attachModel = (source) => {
    if (/^(chat-model|model):/.test(source)) {
      return source;
    }
    const file = path.resolve(source.replace(/^~(?=\/|$)/, require('os').homedir()));
    let index = models.findIndex((known) => known.file === file);
    if (index === -1) {
      models.push({ file, bytes: readModel(fs, source, file) });
      index = models.length - 1;
    }
    return 'model:' + index;
  };
  const attach = (source) => {
    if (MODEL_FILE.test(source)) {
      refuseImage('a 3D file is shown only inside a ```views block: ' + source);
    }
    if (/^(chat-image|attachment):/.test(source)) {
      return source;
    }
    if (/^[a-z][a-z0-9+.-]*:\/\//i.test(source)) {
      refuseImage('only local image files can be shown, not ' + source);
    }
    const file = path.resolve(source.replace(/^~(?=\/|$)/, require('os').homedir()));
    let index = files.findIndex((known) => known.file === file);
    if (index === -1) {
      files.push({ file, bytes: readImage(fs, source, file, fileLimit) });
      index = files.length - 1;
    }
    return 'attachment:' + index;
  };
  const fileLimit = text.split('\n').some((line) => VIEWS_FENCE.test(line.trim())) ? VIEWS_BYTES_LIMIT : IMAGE_BYTES_LIMIT;
  let fenced = false;
  let inViews = false;
  let viewsAttached = false;
  let block = null;
  const checkBlock = () => {
    if (block && block.models > 0 && block.entries > 1) {
      refuseImage('a ```views block holds either pictures or one 3D file, not both or more');
    }
  };
  const lines = text.split('\n').map((line) => {
    if (line.trim().startsWith('```')) {
      fenced = !fenced;
      inViews = fenced && VIEWS_FENCE.test(line.trim());
      checkBlock();
      block = inViews ? { entries: 0, models: 0 } : null;
      return line;
    }
    if (fenced && !inViews) {
      return line;
    }
    if (inViews) {
      return line.replace(/!\[([^\]]*)\]\(\s*([^)\s]+)\s*\)/g, (all, alt, source) => {
        viewsAttached = true;
        block.entries++;
        if (MODEL_FILE.test(source) || /^(chat-model|model):/.test(source)) {
          block.models++;
          return '![' + alt + '](' + attachModel(source) + ')';
        }
        return '![' + alt + '](' + attach(source) + ')';
      });
    }
    // Inline code (`...`) is left as text: an image written there is an example, not a picture to send.
    return line.split(/(`[^`]*`)/).map((part, i) => i % 2 === 1 ? part
      : part.replace(/!\[([^\]]*)\]\(\s*([^)\s]+)\s*\)/g, (all, alt, source) => '![' + alt + '](' + attach(source) + ')')).join('');
  });
  checkBlock();
  if (models.length > MODEL_LIMIT) {
    refuseImage('at most ' + MODEL_LIMIT + ' 3D file per message, this one has ' + models.length);
  }
  const added = extraPaths.map((source) => '![](' + attach(source) + ')');
  const joined = [lines.join('\n')].concat(added.length ? [added.join('\n')] : []).filter((part) => part !== '').join('\n\n');
  // A message with a set of views (a ```views block) may carry more images than any other.
  const imageLimit = viewsAttached ? VIEWS_IMAGE_LIMIT : IMAGE_LIMIT;
  const bytesLimit = viewsAttached ? VIEWS_BYTES_LIMIT : IMAGE_BYTES_LIMIT;
  const kind = viewsAttached ? 'message with a set of views' : 'message';
  if (files.length > imageLimit) {
    refuseImage('at most ' + imageLimit + ' images per ' + kind + ', this one has ' + files.length);
  }
  const total = files.reduce((sum, known) => sum + known.bytes.length, 0);
  if (total > bytesLimit) {
    refuseImage('the images are ' + (total / (1024 * 1024)).toFixed(1) + ' MB together, at most ' + bytesLimit / (1024 * 1024) + ' MB per ' + kind + '; make them smaller first');
  }
  return { text: joined, images: files.map((known) => known.bytes), models: models.map((known) => known.bytes) };
}

function readModel(fs, source, file) {
  let bytes;
  try {
    if (!fs.statSync(file).isFile()) {
      refuseImage('not a file: ' + source);
    }
    const size = fs.statSync(file).size;
    if (size > MODEL_BYTES_LIMIT) {
      refuseImage(source + ' is ' + (size / (1024 * 1024)).toFixed(1) + ' MB; a 3D file in the chat may be at most ' + MODEL_BYTES_LIMIT / (1024 * 1024) + ' MB');
    }
    bytes = fs.readFileSync(file);
  } catch (error) {
    refuseImage('cannot read the 3D file ' + source + ' (' + error.code + ')');
  }
  const lower = source.toLowerCase();
  const head = bytes.toString('latin1', 0, Math.min(bytes.length, 4096));
  const fits = lower.endsWith('.ply') ? head.startsWith('ply')
    : lower.endsWith('.glb') ? head.startsWith('glTF')
      : !head.includes('\u0000') && /^\s*v\s/m.test(head);
  if (!fits) {
    refuseImage(source + ' is not a valid ' + lower.slice(lower.lastIndexOf('.') + 1).toUpperCase() + ' file');
  }
  return bytes;
}

function readImage(fs, source, file, limit) {
  let bytes;
  try {
    if (!fs.statSync(file).isFile()) {
      refuseImage('not a file: ' + source);
    }
    if (fs.statSync(file).size > limit) {
      refuseImage(source + ' is larger than ' + limit / (1024 * 1024) + ' MB; make it smaller first');
    }
    bytes = fs.readFileSync(file);
  } catch (error) {
    refuseImage('cannot read the image ' + source + ' (' + error.code + ')');
  }
  const png = bytes.length >= 8 && bytes.subarray(0, 4).equals(Buffer.from([0x89, 0x50, 0x4e, 0x47]));
  const jpeg = bytes.length >= 3 && bytes[0] === 0xff && bytes[1] === 0xd8 && bytes[2] === 0xff;
  const webp = bytes.length >= 12 && bytes.toString('latin1', 0, 4) === 'RIFF' && bytes.toString('latin1', 8, 12) === 'WEBP';
  if (!png && !jpeg && !webp) {
    refuseImage(source + ' is not a PNG, JPEG or WebP image');
  }
  return bytes;
}

function refuseImage(reason) {
  console.error(reason);
  process.exit(1);
}

function refusePlainImages(message) {
  if ((message.images.length || message.models.length) && rest.includes('--plain')) {
    refuseImage('images need rich text; leave out --plain');
  }
}

// Each line decodes on its own (whole 3-byte groups) and stays within the app's ImageUpload.MAX_LINE.
function sendImages(socket, images) {
  for (const image of images) {
    for (let offset = 0; offset < image.length; offset += IMAGE_CHUNK_BYTES) {
      socket.write('image-chunk ' + image.subarray(offset, offset + IMAGE_CHUNK_BYTES).toString('base64') + '\n');
    }
    socket.write('image-end\n');
  }
}

function sendModels(socket, models) {
  for (const model of models) {
    for (let offset = 0; offset < model.length; offset += IMAGE_CHUNK_BYTES) {
      socket.write('model-chunk ' + model.subarray(offset, offset + IMAGE_CHUNK_BYTES).toString('base64') + '\n');
    }
    socket.write('model-end\n');
  }
}

function editCommand() {
  const id = rest[0];
  if (!/^\d+$/.test(id || '')) {
    console.error('give the id that pcphone say printed: pcphone edit ID TEXT... [--plain]');
    process.exit(1);
  }
  const message = withImages(messageText(rest.slice(1), ['--image'], ['--plain']), optionValues(rest, '--image'));
  const text = message.text;
  if (!text.trim()) {
    console.error('give the new text, or - to read it from stdin');
    process.exit(1);
  }
  refusePlainImages(message);
  const socket = connect((event) => {
    if (event.event === 'edited') {
      console.log(event.changed ? 'edited' : 'unchanged');
      process.exit(0);
    }
    if (event.event === 'error' && event.where === 'edit') {
      console.error(event.message);
      process.exit(1);
    }
  }, () => process.exit(0));
  const payload = { text, plain: rest.includes('--plain') };
  sendImages(socket, message.images);
  sendModels(socket, message.models);
  socket.write('edit ' + id + ' ' + Buffer.from(JSON.stringify(payload), 'utf8').toString('base64') + '\n');
  exitWithoutAnswerAfter(15000);
}

function jobCommand() {
  const op = rest[0];
  const request = { op };
  let index = 1;
  if (['show', 'edit', 'remove', 'on', 'off'].includes(op)) {
    if (!/^\d+$/.test(rest[1] || '')) {
      console.error('give the number of the job, see pcphone job list');
      process.exit(1);
    }
    request.id = Number(rest[1]);
    index = 2;
  } else if (op !== 'add' && op !== 'list') {
    console.error(usage.split('\n').filter((line) => line.startsWith('pcphone job')).join('\n'));
    process.exit(1);
  }
  for (; index < rest.length; index += 2) {
    const name = rest[index].replace(/^--/, '');
    if (!rest[index].startsWith('--') || !JOB_OPTIONS.includes(name) || rest[index + 1] === undefined) {
      console.error('unknown or empty option ' + rest[index] + '; options: --' + JOB_OPTIONS.join(' --'));
      process.exit(1);
    }
    request[name] = rest[index + 1];
  }
  if (request.prompt === '-') {
    request.prompt = require('fs').readFileSync(0, 'utf8').replace(/\n+$/, '');
  }
  const socket = connect((event) => {
    if (event.event !== 'job' && event.event !== 'jobs') {
      return;
    }
    if (event.event === 'jobs') {
      for (const job of event.jobs) {
        console.log(JSON.stringify(job));
      }
    } else {
      console.log(JSON.stringify(event.ok ? (event.job || { ok: true, op: event.op, id: event.id }) : event));
    }
    process.exit(event.ok ? 0 : 1);
  }, () => process.exit(0));
  socket.write('job ' + Buffer.from(JSON.stringify(request), 'utf8').toString('base64') + '\n');
  exitWithoutAnswerAfter(15000);
}

function notifyCommand() {
  const request = {};
  const words = [];
  for (let index = 0; index < rest.length; index++) {
    if (!rest[index].startsWith('--')) {
      words.push(rest[index]);
      continue;
    }
    const name = rest[index].slice(2);
    if (name === 'priority') {
      console.error('--priority was removed; all alerts are urgent');
      process.exit(1);
    }
    if (!NOTIFY_OPTIONS.includes(name) || rest[index + 1] === undefined) {
      console.error('unknown or empty option ' + rest[index] + '; options: --' + NOTIFY_OPTIONS.join(' --'));
      process.exit(1);
    }
    request[name] = rest[index + 1];
    index++;
  }
  if (request.clear === undefined) {
    if (words.length < 2) {
      console.error(usage.split('\n').filter((line) => line.startsWith('pcphone notify')).join('\n'));
      process.exit(1);
    }
    request.title = words[0];
    const text = words.slice(1).join(' ');
    request.text = text === '-' ? require('fs').readFileSync(0, 'utf8').replace(/\n+$/, '') : text;
  } else if (words.length > 0) {
    console.error('--clear takes no title or text');
    process.exit(1);
  }
  const socket = connect((event) => {
    if (event.event !== 'notify') {
      return;
    }
    console.log(JSON.stringify(event));
    process.exit(event.ok ? 0 : 1);
  }, () => process.exit(0), (error) => {
    console.error('cannot reach the PC Phone app on ' + HOST + ':' + PORT + ' (' + error.message + '): the alert was not shown.'
      + ' Start the app, or for now use: termux-notification --title TITLE --content TEXT');
    process.exit(2);
  });
  socket.write('notify ' + Buffer.from(JSON.stringify(request), 'utf8').toString('base64') + '\n');
  exitWithoutAnswerAfter(15000);
}

function oneShot(line) {
  const socket = connect(() => {}, () => process.exit(0));
  socket.write(line + '\n');
  setTimeout(() => process.exit(0), 500);
}


function drawFail(message) {
  console.error(message);
  process.exit(1);
}

function drawNumbers(words, count, form) {
  const numbers = words.slice(0, count).map(Number);
  if (numbers.length < count || numbers.some((number) => !Number.isFinite(number))) {
    drawFail('give the numbers: pcphone draw ' + form);
  }
  return numbers;
}

function drawCommand() {
  const kind = rest[0];
  const args = rest.slice(1);
  const words = args.filter((word, index) => !DRAW_FLAGS.includes(word) && !DRAW_VALUE_OPTIONS.includes(word) && !DRAW_VALUE_OPTIONS.includes(args[index - 1]));
  const option = (name) => {
    const index = args.indexOf(name);
    return index === -1 ? null : args[index + 1];
  };
  if (kind === 'clear') {
    sendDraw(('draw clear ' + (option('--target') || words[0] || '')).trim());
    return;
  }
  if (kind === 'json') {
    const text = words.join(' ') === '-' ? require('fs').readFileSync(0, 'utf8') : words.join(' ');
    let scene;
    try {
      scene = JSON.parse(text);
    } catch (error) {
      drawFail('the scene is not valid JSON: ' + error.message);
    }
    sendDraw('draw ' + JSON.stringify(scene));
    return;
  }
  const scene = { target: option('--target') || 'screen' };
  if (option('--ttl') !== null) {
    scene.ttl_ms = Number(option('--ttl'));
  }
  if (option('--fade') !== null) {
    scene.fade_ms = Number(option('--fade'));
  }
  if (args.includes('--add')) {
    scene.mode = 'add';
  }
  const style = {};
  if (option('--color') !== null) {
    style.color = option('--color');
  }
  if (option('--width') !== null) {
    style.width_dp = Number(option('--width'));
  }
  if (option('--id') !== null) {
    style.id = option('--id');
  }
  if (args.includes('--hand')) {
    style.style = 'hand';
  }
  const labelFrom = (count) => (words.length > count ? { label: words.slice(count).join(' ') } : {});
  let shape;
  if (kind === 'rect' || kind === 'ellipse' || kind === 'oval') {
    const [x, y, w, h] = drawNumbers(words, 4, kind + ' X Y W H [LABEL]');
    shape = { type: kind === 'rect' ? 'rect' : 'ellipse', x, y, w, h, ...labelFrom(4) };
  } else if (kind === 'circle') {
    const [cx, cy, r] = drawNumbers(words, 3, 'circle CX CY R [LABEL]');
    shape = { type: 'circle', cx, cy, r, ...labelFrom(3) };
  } else if (kind === 'line') {
    const [x1, y1, x2, y2] = drawNumbers(words, 4, 'line X1 Y1 X2 Y2');
    shape = { type: 'line', x1, y1, x2, y2 };
  } else if (kind === 'text') {
    const [x, y] = drawNumbers(words, 2, 'text X Y TEXT');
    if (words.length < 3) {
      drawFail('give the text: pcphone draw text X Y TEXT');
    }
    shape = { type: 'text', x, y, text: words.slice(2).join(' ') };
  } else if (kind === 'point') {
    pointCommand(scene, style, option('--shape') || 'oval', option('--text'), words);
    return;
  } else {
    drawFail(usage.split('\n').filter((line) => line.startsWith('pcphone draw')).join('\n'));
  }
  scene.shapes = [{ ...shape, ...style }];
  sendDraw('draw ' + JSON.stringify(scene));
}

// A box widened so a pen stroke goes around it rather than through it: an oval needs about 1.4 times the box to
// clear its corners.
function pointShape(form, left, top, width, height, limit) {
  const grow = form === 'rect' ? 0.1 : form === 'circle' ? 0 : 0.2;
  const x = Math.max(0, left - width * grow);
  const y = Math.max(0, top - height * grow);
  const w = Math.min(limit - x, width * (1 + 2 * grow));
  const h = Math.min(limit - y, height * (1 + 2 * grow));
  if (form === 'circle') {
    return { type: 'circle', cx: left + width / 2, cy: top + height / 2, r: Math.max(width, height) * 0.75 };
  }
  return { type: form === 'rect' ? 'rect' : 'ellipse', x, y, w, h };
}

function pointCommand(scene, style, form, text, words) {
  if (!['oval', 'rect', 'circle'].includes(form)) {
    drawFail('--shape is oval, rect or circle');
  }
  const hand = { style: 'hand', ...style };
  if (text === null) {
    const [x, y, w, h] = drawNumbers(words, 4, 'point X Y W H [LABEL] or point --text TEXT');
    const label = words.length > 4 ? { label: words.slice(4).join(' ') } : {};
    scene.shapes = [{ ...pointShape(form, x, y, w, h, 1), ...label, ...hand }];
    sendDraw('draw ' + JSON.stringify(scene));
    return;
  }
  if (scene.target !== 'screen') {
    drawFail('--text points on the screen only');
  }
  const wanted = text.toLowerCase();
  const socket = connect((event) => {
    if (event.event === 'draw') {
      console.log(JSON.stringify(event));
      process.exit(event.ok ? 0 : 1);
    }
    if (event.event !== 'screen') {
      return;
    }
    if (!event.ok || !Array.isArray(event.nodes)) {
      drawFail('cannot read the screen: ' + (event.error || JSON.stringify(event)));
    }
    const named = (node) => [node.text, node.description].filter(Boolean).map((value) => value.toLowerCase());
    const found = event.nodes.find((node) => named(node).includes(wanted)) || event.nodes.find((node) => named(node).some((value) => value.includes(wanted)));
    if (!found) {
      drawFail('nothing on the screen reads "' + text + '" (see pcphone read)');
    }
    const [left, top, right, bottom] = String(found.bounds).split(',').map(Number);
    const label = words.length > 0 ? { label: words.join(' ') } : {};
    scene.units = 'px';
    scene.shapes = [{ ...pointShape(form, left, top, right - left, bottom - top, 100000), ...label, ...hand }];
    socket.write('draw ' + JSON.stringify(scene) + '\n');
  }, () => process.exit(0));
  socket.write('read\n');
  exitWithoutAnswerAfter(15000);
}

function sendDraw(line) {
  const socket = connect((event) => {
    if (event.event === 'draw') {
      console.log(JSON.stringify(event));
      process.exit(event.ok ? 0 : 1);
    }
  }, () => process.exit(0));
  socket.write(line + '\n');
  exitWithoutAnswerAfter(15000);
}

function visionStatusCommand() {
  const choices = command === 'vision' ? ['on', 'off', 'status', 'clear'] : ['on', 'off'];
  const choice = rest[0] || (command === 'vision' ? 'status' : '');
  if (!choices.includes(choice)) {
    console.error('pcphone ' + command + ' ' + choices.join('|'));
    process.exit(1);
  }
  const socket = connect((event) => {
    if (event.event === 'vision') {
      console.log(JSON.stringify(event));
      process.exit(event.ok ? 0 : 1);
    }
  }, () => process.exit(0));
  socket.write(command + ' ' + choice + '\n');
  exitWithoutAnswerAfter(15000);
}

function arprobeCommand() {
  const choice = rest[0] || 'status';
  if (!['start', 'stop', 'status'].includes(choice)) {
    console.error('pcphone arprobe start|stop|status');
    process.exit(1);
  }
  const socket = connect((event) => {
    if (event.event === 'arprobe') {
      console.log(JSON.stringify(event));
      process.exit(event.ok ? 0 : 1);
    }
  }, () => process.exit(0));
  socket.write('arprobe ' + choice + '\n');
  exitWithoutAnswerAfter(15000);
}

// A function, not a const: the command dispatch near the top runs before a const further down is set.
function npcAnimVerbs() {
  return ['open', 'close', 'state', 'clips', 'expressions', 'joints', 'play', 'stop', 'pause', 'resume', 'blend',
  'expression', 'look-at', 'pose', 'reach', 'blink', 'lock', 'unlock', 'save-pose', 'target', 'root', 'foot', 'contact', 'floor', 'hand'];
}

// pcphone npc: the AR figures' commands (status, clear, height, hide, show; undo, redo and reset while no NPC view is
// open) answer with the npc event; the animation commands of the NPC in the full-screen 3D view answer with npc_anim.
// npc load FILE.glb posts the file as a chat 3D message (as say does) and opens it animated; npc rig-data FILE.json
// sends a joint range or corrective driver table. Prints the answer as JSON; exit 1 when it is not ok.
function npcCommand() {
  const choice = rest[0] || 'status';
  if (choice === 'load') {
    npcLoad();
    return;
  }
  if (choice === 'rig-data') {
    if (rest.length !== 2 && rest.length !== 3) {
      console.error('pcphone npc rig-data FILE.json [MODEL]   (joint_ranges.json, corrective_drivers.json, role_map.json or shape_names.json; MODEL: the GLB\'s SHA-256, else the open NPC)');
      process.exit(1);
    }
    npcSend([npcRigLine(rest[1], rest[2])], 15000);
    return;
  }
  if (choice === 'sequence') {
    if (rest[1] === 'stop' && rest.length === 2) {
      npcSend(['npc sequence stop'], 15000);
      return;
    }
    if (rest.length !== 2 && !(rest.length === 4 && rest[2] === 'speed')) {
      console.error('pcphone npc sequence FILE.json [speed S] | stop   (a pose timeline: {"keys": [{"t": 0, "root": {...}, "poses": {...}, "contacts": {...}, "hands": {...}}, ...]})');
      process.exit(1);
    }
    const text = require('fs').readFileSync(rest[1]);
    npcSend(['npc sequence ' + text.toString('base64') + (rest.length === 4 ? ' speed ' + rest[3] : '')], 15000);
    return;
  }
  if (npcAnimVerbs().includes(choice)) {
    npcSend(['npc ' + rest.join(' ')], choice === 'open' ? 40000 : 15000);
    return;
  }
  const figure = (choice === 'hide' || choice === 'show') && rest.length === 2 && /^[0-9]+$/.test(rest[1]);
  const edit = (choice === 'undo' || choice === 'redo' || choice === 'reset') && rest.length === 1;
  const fadedReset = choice === 'reset' && rest.length === 3 && rest[1] === 'fade';
  const valid = choice === 'status' || choice === 'clear' || figure || edit || fadedReset || (choice === 'height' && rest.length === 2 && Number.isFinite(Number(rest[1])));
  if (!valid) {
    console.error('pcphone npc status|clear|height M|hide N|show N|undo|redo|reset   (AR figures)\n'
      + 'pcphone npc load FILE.glb [--label TEXT] [--rig DIR] | open [HASH|latest] | close | state | clips | expressions | joints [TEXT]\n'
      + '  | play CLIP [loop|once] [speed S] [fade SEC] | stop [fade SEC] | pause | resume | blend CLIP W|off\n'
      + '  | expression NAME W|off [fade SEC] | look-at camera|X Y Z|off [weight W] [fade SEC] | pose JOINT RX RY RZ|off|clear [fade SEC]\n'
      + '  | reach left|right X Y Z|off [fade SEC] | blink on|off | lock JOINT | unlock JOINT|all | reset | undo | redo | save-pose NAME | rig-data FILE.json\n'
      + '  | root lower H|shift X Z|tilt F [S]|turn DEG|off [fade SEC] | foot left|right plant|lift [X Y Z] [fade SEC]\n'
      + '  | contact PART X Y Z|PART off|clear [fade SEC] | floor on|off | sequence FILE.json [speed S]|stop\n'
      + '  | hand left|right relaxed|fist|point|grip|open [WEIGHT] [FADE]|off [FADE]\n'
      + '  | target ar|viewer   (the animated figure in the AR camera view, or the full-screen view)');
    process.exit(1);
  }
  npcSend([rest.join(' ') === '' ? 'npc status' : 'npc ' + rest.join(' ')], 15000);
}

// Sends the lines and prints the answer to the last one (npc or npc_anim); earlier failures go to stderr.
function npcSend(lines, waitMs) {
  let left = lines.length;
  let failed = false;
  const socket = connect((event) => {
    if (event.event !== 'npc' && event.event !== 'npc_anim') {
      return;
    }
    left--;
    if (left > 0) {
      if (!event.ok) {
        failed = true;
        console.error(event.error);
      }
      return;
    }
    console.log(JSON.stringify(event));
    process.exit(event.ok && !failed ? 0 : 1);
  }, () => process.exit(0));
  for (const line of lines) {
    socket.write(line + '\n');
  }
  exitWithoutAnswerAfter(waitMs);
}

// The plug-in files an NPC's rig folder may hold (joint table, corrective drivers, role map, shape names).
function npcRigFiles() {
  return ['role_map.json', 'joint_ranges.json', 'corrective_drivers.json', 'shape_names.json'];
}

function npcRigLine(file, model) {
  const fs = require('fs');
  let text;
  try {
    text = fs.readFileSync(file, 'utf8');
    JSON.parse(text);
  } catch (error) {
    console.error('cannot read the JSON file ' + file + ' (' + (error.code || error.message) + ')');
    process.exit(1);
  }
  return 'npc rig-data ' + Buffer.from(text, 'utf8').toString('base64') + (model ? ' ' + model : '');
}

// npc load FILE.glb [--label TEXT] [--rig DIR]: the file goes into the chat as a 3D message (the app keeps it under
// its SHA-256), the NPC plug-in files in DIR (else in FILE.npc/ next to the GLB, when there is one: role_map.json,
// joint_ranges.json, corrective_drivers.json, shape_names.json) go along for that model, then the app opens it animated
// in the full-screen view (npc open HASH). Without a joint table the app uses the generic humanoid profile by role.
function npcLoad() {
  const file = rest[1];
  if (!file || !/\.glb$/i.test(file)) {
    console.error('pcphone npc load FILE.glb [--label TEXT] [--rig DIR]');
    process.exit(1);
  }
  const label = optionValue('--label') || require('path').basename(file, '.glb');
  const fs = require('fs');
  const besideGlb = file.replace(/\.glb$/i, '.npc');
  const rigDir = optionValue('--rig') || (fs.existsSync(besideGlb) && fs.statSync(besideGlb).isDirectory() ? besideGlb : null);
  const bytes = readModel(fs, file, file);
  const hash = require('crypto').createHash('sha256').update(bytes).digest('hex');
  const rigLines = [];
  if (rigDir) {
    for (const name of npcRigFiles()) {
      const path = require('path').join(rigDir, name);
      if (fs.existsSync(path)) {
        rigLines.push(npcRigLine(path, hash));
      }
    }
  }
  const message = withImages('```views\n![' + label.replace(/[\[\]]/g, '') + '](' + file + ')\n```', []);
  let sent = false;
  const socket = connect((event) => {
    if (event.event === 'error' && event.where === 'say') {
      console.error(event.message);
      process.exit(1);
    }
    if (event.event === 'said' && !sent) {
      sent = true;
      socket.end();
      npcSend(rigLines.concat(['npc open ' + hash + ' ' + label]), 40000);
    }
  }, () => {});
  sendModels(socket, message.models);
  socket.write('say-rich ' + Buffer.from(JSON.stringify({ text: message.text, spoken: '', thread: 0, plain: false }), 'utf8').toString('base64') + '\n');
  setTimeout(() => {
    if (!sent) {
      console.error('the app did not take the 3D message within 60 s');
      process.exit(1);
    }
  }, 60000).unref();
}

// The line pcphone listen prints for one event, or null. A vision item comes only to the selected session's listen
// connection, while vision has pictures queued; its picture goes to a file.
function listenLine(event) {
  if (event.event === 'phrase') {
    const typed = (event.typed ? '[typed] ' : '') + (event.thread ? '[thread:' + event.thread + '] ' : '');
    const offline = event.queued_at ? '[queued at ' + event.queued_at + '] ' : '';
    return event.queued ? `[queued, ${event.parts} phrase(s), oldest ${event.age_s}s ago] ${event.text}` : offline + typed + event.text;
  }
  if (event.event === 'session_renamed') {
    return '[conversation renamed by the user: ' + event.name + ']';
  }
  if (event.event === 'vision_item') {
    return '[vision] ' + visionItemLine(event);
  }
  return null;
}

function clearVisionFiles() {
  const fs = require('fs');
  try {
    for (const name of fs.readdirSync(VISION_DIR)) {
      fs.unlinkSync(require('path').join(VISION_DIR, name));
    }
  } catch (none) {
  }
}

function pruneVisionFiles(keep) {
  const fs = require('fs');
  let names = [];
  try {
    names = fs.readdirSync(VISION_DIR).filter((name) => /^item-\d+\.jpg$/.test(name));
  } catch (none) {
    return;
  }
  const path = require('path');
  const age = (name) => {
    try {
      return fs.statSync(path.join(VISION_DIR, name)).mtimeMs;
    } catch (gone) {
      return 0;
    }
  };
  // Oldest file first; the app restarts its numbering, so the number only breaks ties within one run.
  names.sort((a, b) => (age(a) - age(b)) || (Number(a.slice(5, -4)) - Number(b.slice(5, -4))));
  for (const name of names.slice(0, Math.max(0, names.length - keep))) {
    try {
      fs.unlinkSync(require('path').join(VISION_DIR, name));
    } catch (gone) {
    }
  }
}

// One queue item as the AI host sees it, compact JSON: the picture goes to a file (the newest VISION_KEEP are kept).
function visionItemLine(event) {
  const fs = require('fs');
  const line = { id: event.id, kind: event.kind };
  if (event.jpeg) {
    fs.mkdirSync(VISION_DIR, { recursive: true });
    line.file = require('path').join(VISION_DIR, 'item-' + event.id + '.jpg');
    fs.writeFileSync(line.file, Buffer.from(event.jpeg, 'base64'));
    pruneVisionFiles(VISION_KEEP);
    line.width = event.width;
    line.height = event.height;
  }
  for (const key of ['translate', 'target', 'waiting', 'known', 'texts', 'rules', 'error']) {
    if (event[key] !== undefined) {
      line[key] = event[key];
    }
  }
  return JSON.stringify(line);
}

function visionAnswerCommand(eventName) {
  const id = rest[0];
  if (!/^\d+$/.test(id || '')) {
    console.error(eventName === 'vision_result' ? 'pcphone vision-result ID -|JSON' : 'pcphone vision-skip ID');
    process.exit(1);
  }
  let line = (eventName === 'vision_result' ? 'vision-result ' : 'vision-skip ') + id;
  if (eventName === 'vision_result') {
    const words = rest.slice(1).join(' ');
    const text = words === '-' ? require('fs').readFileSync(0, 'utf8') : words;
    try {
      line += ' ' + JSON.stringify(JSON.parse(text));
    } catch (error) {
      console.error('the result is not valid JSON: ' + error.message);
      process.exit(1);
    }
  }
  const socket = connect((event) => {
    if (event.event === eventName) {
      console.log(JSON.stringify(event));
      process.exit(event.ok ? 0 : 1);
    }
  }, () => process.exit(0));
  socket.write(line + '\n');
  exitWithoutAnswerAfter(15000);
}
