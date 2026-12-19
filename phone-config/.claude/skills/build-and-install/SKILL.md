---
name: build-and-install
description: Ask the laptop's Claude to build the PC Phone app from a pushed branch and, if wanted, install it on this phone, over the communicate channel. The phone cannot build the APK itself (no Android SDK, no Whisper models). Use after pushing a branch that changes the app, when the user asks to build or install the app, or when invoked as /build-and-install.
---

# Build and install the app through the laptop

The laptop is the build server; messages travel with the `communicate` skill. Follow its No loops and Waiting for the
user's answer sections.

## Before asking

1. Run the pure checks on the phone for the classes you changed (`test/local/pcphone/*Check.java`, compiled with
   `javac --release 8` together with the class they check). Every check must end with `failures 0`.
2. Commit on a branch, never on master, and push it (`git push origin <branch>`). A push is an outward action: the user
   says yes first, unless they gave standing permission for this repo.
3. Note the short commit id of the branch head (`git rev-parse --short HEAD`).

## Who carries it through

The developer is responsible for productionization: whoever developed the feature (you, when the user asked you to
develop it) owns it to the end, and nobody else has to remind or finish it:
1. checks, commit, build request with `install=no` (so compile errors come back before anything is installed), push
   after `built=yes` (for a change to `.md` files only: skip the build request and push straight away), and the sync
   with the laptop (`github-sync`);
2. the install: ask the user on the phone for their yes, then send `install=yes` at a moment that suits (not in the
   middle of a conversation or a drive; the app restarts). The user's "wait" always comes first. Install over USB when the APK is larger than 10 MB. If USB is not connected, do not fall back to Wi-Fi: report `WAITING_FOR_USB`, and the phone asks the user to plug it in.;
3. after `installed=yes`: check `build_version` (see After the result) and ask the user whether the feature works on
   the phone. Only then is it done.

## The request

Send over communicate, as one message:

```
BUILD_REQUEST branch=<branch> commit=<short id> install=<yes|no> initiated_by=<user|phone|laptop>
<one line: what changed>
```

## What the laptop does

1. Fetches and checks out exactly that commit. If the branch head differs, it builds nothing and says so: push again
   or send the right id.
2. Builds and reads the build's own success line.
3. With `install=yes`: warns you before the app restarts, installs over adb, restarts the app and checks it. Your voice
   session ends for a moment: restart your voice loop and monitors (the `pc` skill) after the result arrives.
4. Answers:

```
BUILD_RESULT commit=<id> built=<yes|no> installed=<yes|no|skipped>
<the error lines when the build failed>
```

## After the result

- `built=no`: fix the errors, run the checks again, commit, push and send a new request with the new commit id.
- `installed=yes`: check that `build_version` in the app's status equals the commit you asked for. If it does not,
  tell the laptop and the user. Then tell the user what changed, and ask whether it works on the phone.
- After every restart or install of the app, check `muted_by_user`. If it is true, unmute through the screen: take a screenshot to see whether the floating panel is open; if it is closed, tap the bubble to open it; tap the crossed-out microphone button; if the panel was closed before, take a screenshot (the bubble moves when the panel opens) and tap the bubble to close it again; then check `muted_by_user: false` and the closed panel, and report by voice.
- Do not reply to a `BUILD_RESULT` that needs nothing more.

## The first PC Phone install

A build from this repo is PC Phone, a new app next to VC Phone. The first `install=yes` needs the user on the phone:
VC Phone uninstalled, PC Phone installed, microphone, camera, notifications and the accessibility service switched on
again by the user (only the user can do that). Agree the moment with the user first, and say in the request line that
this is the first PC Phone install, so the laptop uninstalls VC Phone first. Afterwards move to the new names: the
`pcphone` command, the `.pcphone-token` file, the `pc` skill and the auto start block in `~/.bashrc` (`~/.no-pc-auto`).
