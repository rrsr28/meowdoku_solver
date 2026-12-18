# Meowdoku Overlay (Android)

A floating cat button that sits over the game. Tap it and the app reads the board from the screen, solves it, and draws a cat on every square where one belongs. Tap again to clear.

Everything runs on the phone. The app has no internet permission, and captured frames are processed in memory and never saved.

See the [main README](../README.md) for the algorithm and the Streamlit app.

## Get the APK

The APK is built by GitHub, so Android Studio is not needed.

1. Open the repository's **Actions** tab and select **Build Android APK**. It runs automatically when anything under `android/` changes, or start it with **Run workflow**.
2. When the run finishes, download the **meowdoku-overlay-apk** artifact and unzip it to get `app-debug.apk`.
3. Copy it to your phone and open it. Android shows a warning for apps installed outside the Play Store. Allow the install.

## Use it

1. Open **Meowdoku Overlay** and tap **Start**.
2. Allow **Display over other apps**, notifications, and screen capture. On the capture prompt choose the entire screen, or the Meowdoku app if offered.
3. Open Meowdoku. A purple cat button appears. Tap it on a level and markers show where the cats go. Cats already on the board are left alone.
4. Tap the button again to clear the markers. Drag it to move it. Stop the overlay with **Stop** in the notification or in the app.

Android asks for screen-capture permission again each time the overlay is restarted. That is an Android rule.

## Files

| Path | What it does |
|---|---|
| `app/src/main/java/dev/meowdoku/overlay/Core.kt` | Board reader and solver (plain Kotlin, no Android classes) |
| `app/src/main/java/dev/meowdoku/overlay/OverlayService.kt` | Screen capture, floating button, drawing the markers |
| `app/src/main/java/dev/meowdoku/overlay/Views.kt` | The button and the marker layer |
| `app/src/main/java/dev/meowdoku/overlay/MainActivity.kt` | Permission screen |
| `tools/CoreTest.kt` | Laptop test for `Core.kt` (compile it together with `Core.kt`) |

The workflow lives at `.github/workflows/build-apk.yml` in the repository root, because GitHub only reads workflows from there.

## Limits

- Portrait only. Rotating the phone while the overlay runs is not handled.
- If the game or Android blocks screen capture, the frame comes back black and the app says no board was found.
- Detection of cats already placed has only been tried on drawn stand-ins. If it misreads one, the app retries without placed cats, so a marker may appear on a square that already has a cat.
- The markers are drawn for you to follow. The app does not tap squares for you.
