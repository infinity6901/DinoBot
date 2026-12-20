# Dino Bot (Android)

Plays Chrome's real dino game on your phone. It watches the screen (MediaProjection) and taps (Accessibility gesture).
Needs Android 11 or newer.

## Get the APK

No Android SDK was available where this was written, so the APK is built by GitHub Actions:

1. Create a GitHub repo and push this folder to it.
2. Open the Actions tab, open the "Build APK" run, and download the `dino-bot-apk` artifact (zip containing `app-debug.apk`).
3. Install it on the phone (allow "install unknown apps" for your browser or file manager).

The workflow also runs `tools/SimTest.java` first, a closed-loop simulation of the game.

## Use it

1. Open Dino Bot, press **1. Enable tap service**, find "Dino Bot tap service" and turn it on.
   If Android says "restricted setting": phone Settings > Apps > Dino Bot > menu (three dots) > Allow restricted settings, then try again.
2. Press **2. Start bot** and allow screen capture.
3. Open Chrome's dino game (turn on airplane mode and open any page, or go to `chrome://dino`) and tap once to start. The bot takes over and restarts after each crash.
   Landscape works best (the game is bigger).
4. Tune **Jump lead** if needed. Too late (hits cacti) -> raise it. Too early (lands on them) -> lower it.

## Limits

- Taps can only jump (touch has no duck), so mid-height birds are jumped over.
- During the game's night-mode colour fade the dino can briefly lose contrast, so a crash is possible there.
- The detection logic was tested only in simulation. The Android glue has not been run on a device.
