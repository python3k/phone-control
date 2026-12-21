---
name: phone-camera
description: Look through this phone's back camera (pictures every few seconds while the eye is on, a snapshot button, or a photo you take yourself, light first and heavier only when needed), through the PC Phone app's camera mode. Use when the user asks what they are looking at, to look at something, read a sign or label, or types /phone-camera.
---

# Looking through the phone's camera

All commands go through `pcphone`. They need the PC Phone app running and the camera view switched on. The user switches it on with the eye button on the floating panel (or the Camera mode switch in the app); you cannot switch it on yourself. The first time Android asks the user for the camera permission.

The eye only shows the camera view. While the eye and the infinity button are both on, the app takes a picture every few seconds and tells you through `pcphone camera-watch` (see the `pc` skill, section The camera). The camera button takes one picture on demand, and works only while the eye is on. These are the user's own choices: the eye being on is the permission to look through the back camera. `pcphone photo` (a new picture by you) needs the eye on; `pcphone photo medium|large|full|more|discard` works on the last picture.

## Lenses

The camera pane's red lens button cycles three back lenses: Wide (the main camera), Ultra-wide and Tele (the main camera at 3x zoom). The front camera is never used.
- The app owns the camera: it opens Wide at every camera start and does not remember the last lens; only the user switches the camera on.
- Switch the lens only when the user asks for it, for example "wider", "zoom in", "ultra-wide" or "tele": `pcphone camera lens wide|ultrawide|tele`. It works only while the camera is on, through the same switch as the button, so both camera panes follow. With the camera off it refuses: tell the user to switch the camera on.
- `pcphone camera lens` prints the lens in use; `camera_lens` in `pcphone status` shows it too (empty while the camera is off).
- After a switch, take a new picture before you answer about what the new lens shows.

If a command answers `camera mode is off` (the eye is off), say so to the user by voice and stop. Do not try the stock camera app or any other route.

## Look light first, heavier only when it is not clear

1. `pcphone photo` takes a new photo and saves it small (about 640 pixels on the long side) as `/tmp/pcphone-photo.jpg`. Read the file to see it.
2. Is it clear enough to answer? Then answer and stop.
3. If not (text too small, detail lost), `pcphone photo more` saves the **same photo** one level heavier: small, medium, large, full. Read the file again. Repeat until it is clear or you reach full.
4. `pcphone photo large` (or `medium`, `full`) jumps straight to that level of the same photo.
5. When done: `pcphone photo discard`, then delete the file with `rm /tmp/pcphone-photo.jpg`. The app keeps the photo only in memory for 60 seconds and never saves it; the file in `/tmp` is the only copy, so deleting it discards the photo for good.

`more` and the level names never take a new photo, so the scene cannot change while you look closer. They answer `no recent photo` after 60 seconds: take a new one with `pcphone photo`.

## Rules

- While the eye is on, the back camera is the user's choice: you may look at the pictures and take one yourself with `pcphone photo` without asking each time. Say aloud briefly when you take one. While the eye is off you cannot take any (the app answers `camera mode is off`).
- The front camera is never used. If it were ever needed, ask first, every time, and take it only after a clear yes.
- Never ask in a way that hides what the lens may see.
- Say aloud what you saw, briefly. Describe things; do not name or identify people from their faces.
- The photo shows whatever the back lens sees, so the user may be pointing the phone at something private. Do not keep, copy or send the file anywhere.
- The photo is upright when the phone was held steady in portrait or landscape. If it comes out turned, say so; do not guess what is in it.
- One photo at a time. If a photo is already being taken, the command answers an error: wait a few seconds and ask again.
