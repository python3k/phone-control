# PC Phone: how to start it again after a restart

Everything runs on the phone: the app **PC Phone** (listens, speaks, controls the screen) and **Claude Code inside Debian in Termux**.

## 1. Start the app

1. Open the app **PC Phone** from the app drawer. It starts, shows its settings, and a notification appears ("PC Phone ... on 127.0.0.1:47321"). Its notification buttons are Mic off / Mic on (Mic off also gives the car speakers back; Mic on, like the microphone button on the panel, opens the microphone again and takes them back) and Exit, which closes the app.
2. If the screen control or the floating panel does not work: Settings, Accessibility, Installed apps, PC Phone, make sure it is On.

## 2. Start Claude Code

1. Open **Termux**.
2. Type: `proot-distro login debian`
3. Type: `claude`
4. If it asks to trust the folder `/root`, choose Yes. If it asks you to log in, open the link (long-press, Select URL), allow, copy the code and paste it back.

## 3. Use it

- Type `/pc` to talk by voice. Say "stop" to end it.
- Type `/phone-control` to have it operate the phone.
- It listens all the time, with the green dot on the bubble showing that Claude is connected. There is no push to talk: the top button on the floating panel mutes and unmutes the microphone (only you can unmute it).
- The floating bubble (white sound waves on red, drag it to move it): tap it to open its buttons, tap it again to close them (they never fold by themselves). Up: mute or unmute the microphone (a microphone, crossed out while muted). Left: the shield, listen only while Claude is connected. Right: pause the voice, then stop the voice (stop the narration and go to your next message; it does not abort Claude). The waves move while Claude speaks, and the green dot pulses for 5 seconds when Claude tells the app it got your request.
- It waits 2 seconds of quiet before it takes your phrase as finished (`pcphone config wait SECONDS`). Talking over Claude to stop it is off by default (`pcphone config barge-in on` turns it on); use the stop button on the panel instead.
- In the car: when the phone is connected by Bluetooth hands-free, the app uses the car microphone and speakers while it is active (`pcphone audio` shows what it sees; `pcphone config audio phone` turns this off).

## If something fails

- "cannot reach the PC Phone app": open PC Phone (step 1).
- "rejected the access token": the token file `/root/.pcphone-token` must match the one in the app. Ask the laptop session to provision it again.
- The phone says nothing: raise the media volume.
- Stop everything: the Exit button in the notification, or `pcphone quit`.

## Auto start

Termux starts Claude by itself when a session opens (a block in Termux's `~/.bashrc`). Type `exit` to get a normal Termux shell. To turn auto start off: `touch ~/.no-pc-auto` in Termux; to turn it on again: `rm ~/.no-pc-auto`.

The app PC Phone is not started by auto start. `/pc` and `/phone-control` start it when it is not running (Step 0 in the skill), so its microphone stays closed until you use them.
