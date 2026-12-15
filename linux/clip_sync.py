#!/usr/bin/python3
"""Receives text from the Clip Sync phone app over USB and puts it on this computer's clipboard.

  clip_sync.py run        receive in the foreground
  clip_sync.py install    receive in the background, now and at every login
  clip_sync.py uninstall  undo install

The phone needs USB debugging on. Whenever one is plugged in, adb is told to carry connections
to the socket named "clip-sync" on the phone over the cable to a socket here. No network is used.

A message is its length (4 bytes, big endian) and UTF-8 text. The answer is "ok", or what went
wrong, and then the connection closes.
"""
import os
import shutil
import socketserver
import struct
import subprocess
import sys
import threading
import time
from pathlib import Path

PHONE_SOCKET = "localabstract:clip-sync"
MAX_BYTES = 4 * 1024 * 1024
CONFIG = Path(os.environ.get("XDG_CONFIG_HOME") or Path.home() / ".config")
UNIT = CONFIG / "systemd/user/clip-sync.service"


def log(message):
    print(message, flush=True)


def find_adb():
    sdks = [os.environ.get("ANDROID_HOME"), Path.home() / "Android/Sdk"]
    for path in [shutil.which("adb")] + [Path(sdk) / "platform-tools/adb" for sdk in sdks if sdk]:
        if path and os.access(path, os.X_OK):
            return str(path)
    sys.exit("adb was not found. Install it with: sudo apt install adb")


def read_exactly(sock, n):
    data = bytearray()
    while len(data) < n:
        part = sock.recv(min(65536, n - len(data)))
        if not part:
            raise ConnectionError("closed early")
        data += part
    return bytes(data)


class Receiver(socketserver.ThreadingUnixStreamServer):
    """Listens on the socket at [path] and hands each text to [set_clipboard]."""
    daemon_threads = True

    def __init__(self, path, set_clipboard):
        Path(path).unlink(missing_ok=True)  # left behind if we were killed
        super().__init__(str(path), Handler)
        self.set_clipboard = set_clipboard


class Handler(socketserver.BaseRequestHandler):
    def handle(self):
        self.request.settimeout(10)
        try:
            size, = struct.unpack(">I", read_exactly(self.request, 4))
            answer = "That text is too long" if size > MAX_BYTES else self.accept(size)
            self.request.sendall(answer.encode())
        except OSError as e:
            log(f"A message did not arrive whole: {e}")

    def accept(self, size):
        data = read_exactly(self.request, size)
        try:
            self.server.set_clipboard(data.decode("utf-8"))
            return "ok"
        except Exception as e:
            log(f"Could not set the clipboard: {e!r}")
            return "The computer could not set its clipboard"


def is_usb(serial):
    return ":" not in serial and "._tcp" not in serial  # the others are debugging over Wi-Fi


def connect_phones(adb, path):
    """Links every phone that is plugged in, for as long as the program runs."""
    while True:
        linked = {}
        # Sends the whole list again whenever it changes: its length in hex, then the lines.
        tracker = subprocess.Popen([adb, "track-devices"], stdout=subprocess.PIPE)
        while len(header := tracker.stdout.read(4)) == 4:
            lines = tracker.stdout.read(int(header, 16)).decode().splitlines()
            states = dict(line.split("\t", 1) for line in lines if "\t" in line)
            for serial, state in states.items():
                if state == linked.get(serial) or not is_usb(serial):
                    continue
                if state == "device":
                    link = subprocess.run(
                        [adb, "-s", serial, "reverse", PHONE_SOCKET, f"localfilesystem:{path}"],
                        capture_output=True, text=True)
                    log("Phone connected" if link.returncode == 0
                        else f"Could not link the phone: {link.stderr.strip()}")
                elif state == "unauthorized":
                    log("Unlock the phone and allow USB debugging from this computer")
            linked = states
        tracker.wait()
        time.sleep(2)  # adb's server was restarted


def run():
    # Wayland only lets the focused window set the clipboard. Through X11 a windowless
    # program can, and the desktop passes it on to Wayland apps.
    os.environ["GDK_BACKEND"] = "x11"
    import gi
    gi.require_version("Gdk", "3.0")
    gi.require_version("Gtk", "3.0")
    from gi.repository import Gdk, GLib, Gtk
    if Gdk.Display.get_default() is None:
        sys.exit("No X11 display: run this inside your desktop session (XWayland is needed)")
    clipboard = Gtk.Clipboard.get(Gdk.SELECTION_CLIPBOARD)

    def set_clipboard(text):
        done = threading.Event()

        def on_main_thread():
            clipboard.set_text(text, -1)
            clipboard.store()
            done.set()
            return False

        GLib.idle_add(on_main_thread)
        if not done.wait(5):
            raise TimeoutError("the desktop did not respond")
        log(f"Received {len(text)} characters")

    adb = find_adb()
    path = Path(os.environ["XDG_RUNTIME_DIR"]) / "clip-sync.sock"  # a folder only this user can open
    receiver = Receiver(path, set_clipboard)
    threading.Thread(target=receiver.serve_forever, daemon=True).start()
    threading.Thread(target=connect_phones, args=(adb, path), daemon=True).start()
    log("Waiting for the phone")
    try:
        GLib.MainLoop().run()
    except KeyboardInterrupt:
        pass


def install():
    find_adb()
    UNIT.parent.mkdir(parents=True, exist_ok=True)
    UNIT.write_text(f"""[Unit]
Description=Clip Sync: receive the phone's clipboard over USB
PartOf=graphical-session.target
After=graphical-session.target

[Service]
ExecStart=/usr/bin/python3 "{Path(__file__).resolve()}" run
Restart=on-failure
RestartSec=3
# adb's server may have been started from here; other programs use it too.
KillMode=process

[Install]
WantedBy=graphical-session.target
""")
    subprocess.run(["systemctl", "--user", "daemon-reload"], check=True)
    subprocess.run(["systemctl", "--user", "enable", "clip-sync"], check=True)
    subprocess.run(["systemctl", "--user", "restart", "clip-sync"], check=True)
    print("Running. Its log: journalctl --user -u clip-sync")


def uninstall():
    subprocess.run(["systemctl", "--user", "disable", "--now", "clip-sync"])
    UNIT.unlink(missing_ok=True)
    subprocess.run(["systemctl", "--user", "daemon-reload"], check=True)


if __name__ == "__main__":
    commands = {"run": run, "install": install, "uninstall": uninstall}
    if len(sys.argv) != 2 or sys.argv[1] not in commands:
        sys.exit(__doc__.split("\n\nThe phone")[0])
    commands[sys.argv[1]]()
