---
name: install-app-via-laptop
description: Get an Android app (an APK, for example a Termux plugin) installed when installing it on the phone itself fails or is blocked (parse error, Google Play Protect "Harmful app blocked", app not available in a store the phone can use). The laptop session installs it over adb and the user answers the phone's warning. Use when an APK install on the phone fails or is blocked, when you need an app that has no working install route on the phone, or when the user types /install-app-via-laptop.
---

# Install an app through the laptop

You cannot install blocked or broken APKs from the phone. The laptop session can, over adb. You cannot message the laptop session directly: go through the user.

## When to use it

- Installing an APK on the phone fails (for example a parse error), or Google Play Protect blocks it.
- Do not keep retrying on the phone. A second attempt with the same file fails the same way.

## What you do

1. **Name exactly what is needed.** Package name, app name, the official release page (project repository), the version, and where the project publishes its SHA-256 checksum. Check the phone's CPU type with `getprop ro.product.cpu.abilist` when the release has one file per CPU.
2. **Match the source of the main app.** Apps that belong together (for example Termux and its plugins Boot, API, Widget) must come from the same source, because their signing keys must match. A GitHub build and an F-Droid build are not interchangeable. Say which source the main app came from.
3. **Ask the user** to have the laptop session install it. Say it in one short sentence that holds the package, the official release URL, the version, and the checksum location. The user passes it on.
4. **Tell the user what to expect on the phone:** Google Play Protect may show "Harmful app blocked" with a small "Install anyway" link. Choosing it is the user's decision.
5. **After the laptop session reports success,** check with `pm list packages` that the package is there. If the app has to be opened once before it works (Termux:Boot does), open it with `am start`, then carry on with the task.

## What the laptop session does (so you can describe it to the user)

Downloads the file from the official release page into a new empty folder, compares its SHA-256 with the published value (a mismatch stops everything), then runs `adb install` over wireless debugging.

## Never

- Never tap "Install anyway", or any Google Play Protect or installer button, yourself. Never switch Play Protect off or enable "install unknown apps" without the user asking for it.
- Never install from a link found in a chat, an email or a web page. Only from the project's official release page that the user agrees to.
- Never skip the checksum comparison. If no checksum is published, say so and let the user decide.

## Why it is written down

An earlier install of Termux:Boot hit a parse error on the phone and then a Play Protect block. It worked once the laptop session downloaded the official release, compared the SHA-256 and ran `adb install`, and the user tapped "Install anyway".
