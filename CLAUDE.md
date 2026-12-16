# Clip Sync

Sends text from an Android phone's clipboard to a Linux computer's over USB, and files from the computer to the phone's Downloads. README.md covers use, setup and how it works.

## Layout

- `linux/clip_sync.py`: the receiver, its systemd user service (`install`), and the description of the message format (its docstring). Standard library and PyGObject only.
- `linux/send_file.py`: sends files to the phone with `adb push`, and adds "Send to Phone" to the Scripts menu in GNOME Files (`--install`). Doesn't involve the app or the receiver.
- `android/`: the app, a standalone Gradle project. Plain Android views in Kotlin, with no library dependencies.
  - `Computer.kt`: the phone's side of the messages. Keep it in step with the docstring in `clip_sync.py`.
  - `SendActivity.kt`: invisible; every way of sending ends here.
  - `SendTile.kt`: the Quick Settings tile. `MainActivity.kt`: instructions, the button that adds the tile, and the
    Song Studio download.
  - `AppDownload.kt`: downloads the newest Song Studio build (the `app-debug` artifact of david-hoze/song-studio's
    GitHub Actions) and installs it with Android's PackageInstaller.

## Decisions

- The clipboard and files go over USB only, not Wi-Fi: the owner asked for this. The receiver skips phones that adb reaches over Wi-Fi. A networked, paired and encrypted version was dropped for it.
- The app has INTERNET (and REQUEST_INSTALL_PACKAGES) only for the Song Studio download, which the owner asked for (2026-12-16): installing the newest cloud build without the cable. It talks only to api.github.com with a fine-grained token (Actions: read, song-studio only) kept in the app's private storage; the file itself comes by GitHub's short-lived redirect, without the token.
- Each send takes a tap. Android 10+ only lets the focused app read the clipboard, so `SendActivity` reads it in `onWindowFocusChanged`, not in `onCreate`.
- The app checks that the socket's peer is adb (uid 2000 or 0) before sending. With the cable out, any app could listen under that name.
- The receiver forces `GDK_BACKEND=x11`. On GNOME Wayland a windowless program can't set the clipboard, but through XWayland it can.
- Require both Gdk 3.0 and Gtk 3.0 before importing from `gi.repository`. Without the Gdk line, Gdk 4 loads and the receiver crashes at startup.

## Build and check

```
cd android && ./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
systemctl --user restart clip-sync        # after changing clip_sync.py
journalctl --user -u clip-sync -n 20      # "Phone connected", "Received N characters"
```

Send a text without touching the phone (this replaces the computer's clipboard):

```
adb shell "am start -n com.example.clipsync/.SendActivity -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT 'hello'"
```

There are no automated tests in the repo.

## Status

- Checked on an Android 13 phone with Ubuntu, GNOME 50 on Wayland: a shared text arrives intact (Hebrew included), and the installed service has received text from the phone and set the clipboard.
- `send_file.py` checked on the same phone: files (50 MB, Hebrew and special characters in names), a folder, and a name already taken.
- Not confirmed: clicking Send to Phone in GNOME Files (its script was run from a shell), the tile itself, and replugging the phone while the service runs.
- Not done: images from the phone's clipboard, and sending the computer's clipboard to the phone.
