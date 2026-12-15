# Clip Sync

Sends text from an Android phone's clipboard to a Linux computer's, over the USB cable, and files from the computer to the phone's Downloads. No network is used, and the app has no network permission.

## Use

With the phone plugged in, do any of these, then paste on the computer:

- Copy something and tap the **Send to Linux** tile in Quick Settings.
- Select text and pick **Send to Linux** from its menu.
- Share text to **Send to Linux**.

It takes a tap each time because Android 10 and later don't let background apps read the clipboard. Only text is sent this way, up to 4 MB, and only from the phone to the computer.

### Send files to the phone

In GNOME Files, right-click a file or folder and pick **Scripts > Send to Phone**. A notification says when it is in the phone's Downloads. Or in a terminal:

```
linux/send_file.py photo.jpg notes.pdf
```

A file already on the phone is never replaced: the new one is named like `photo (1).jpg`. This only needs `adb` and USB debugging, not the app or the receiver. Add the menu entry with `linux/send_file.py --install`, and again if you move the folder; `--uninstall` removes it.

## Set up

You need Android 10 or later with [USB debugging](https://developer.android.com/studio/debug/dev-options) on. On the computer you need `adb`, Python 3 with GTK 3 (`python3-gi` and `gir1.2-gtk-3.0` on Debian and Ubuntu), and a desktop with X11 or XWayland. It was developed on Ubuntu with GNOME on Wayland.

Build the app and install it on the phone. This needs a JDK and the Android SDK, with `ANDROID_HOME` pointing to the SDK:

```
cd android
./gradlew assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
```

Open Clip Sync on the phone and tap **Add the Quick Settings tile** (on Android 12 and older, add it by editing Quick Settings).

Then start the receiver on the computer, now and at every login:

```
linux/clip_sync.py install
```

`linux/clip_sync.py uninstall` undoes that, and `linux/clip_sync.py run` receives in the foreground. If you move the folder, run `install` again. The log is in `journalctl --user -u clip-sync`.

## If it doesn't work

- **"Can't reach the computer"**: check that the cable is in, that `adb devices` lists the phone as `device`, and that `systemctl --user status clip-sync` says it is running.
- **`adb devices` says `unauthorized`**: unlock the phone and allow USB debugging from this computer.
- **`INSTALL_FAILED_USER_RESTRICTED` when installing**: some phones ask for confirmation on their screen, and cancel if you don't tap Install in time.

## How it works

When a phone is plugged in, the receiver uses `adb reverse` to link a socket name on the phone to a Unix socket on the computer that only your user can reach. The app checks that adb is what it is connected to before it sends anything. Other apps on the phone could also connect to that name while the phone is plugged in, and so set the computer's clipboard, but they can't read it.

## License

[MIT](LICENSE)
