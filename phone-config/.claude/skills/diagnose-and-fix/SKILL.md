---
name: diagnose-and-fix
description: Find the cause of an app problem in the phone-control code and fix it, with the user's yes at every decision. Joins the diagnose skill (finds the cause) and the build-and-install skill (builds, installs, pushes) and adds the fix in between. Use when the user asks to diagnose and fix, to fix a problem in the app, or invokes /diagnose-and-fix.
---

# Diagnose and fix

This skill only joins two others and adds the fix. Finding the cause is the `diagnose` skill; building, installing and
pushing is the `build-and-install` skill. Follow them; do not repeat their steps here.

## Steps

1. **Cause:** run the `diagnose` skill. Go on only when it ends with a cause shown in the code (file and line) that
   matches the running `build_version`. Otherwise stop and report what is known: no fix on a guess.
2. **Proposal:** tell the user in a few lines: the cause, the change, the files, and the check that will prove it. Ask
   for their yes on the phone (and send `WAITING_FOR_USER` as the `communicate` skill says), then wait.
3. **Design choices:** when the fix needs one (behaviour, a new field or command, routing, anything with more than one
   reasonable answer), put the options to the user and wait. Never pick one to finish the fix.
4. **Fix:** on the yes, branch from master with a name after the fix. Make the smallest change that removes the cause.
   Add a check in `test/local/pcphone` that fails without the fix and passes with it, when the cause sits in code that
   can be checked without the phone; otherwise say so.
5. **Carry it through:** run all checks, commit as python3k (public repo: no personal information), then follow the
   `build-and-install` skill to the end: you developed the fix, so the build, push, install (with the user's yes) and
   the `build_version` check are yours. The first install was the VC Phone to PC Phone switch.
6. **Confirm:** after the install, ask the user whether the symptom is gone. The fix is done only then. If not, go back
   to step 1 with what was learned.
