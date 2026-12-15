#!/usr/bin/python3
"""Sends files and folders to the Download folder of the Android phone plugged in over USB.

  send_file.py FILE...        send them
  send_file.py --install      add "Send to Phone" to the Scripts menu in GNOME Files
  send_file.py --uninstall    undo --install

The phone needs USB debugging on, but not the Clip Sync app. A file already on the phone is never
replaced: the new one gets a number, as in "photo (1).jpg".
"""
import os
import re
import shlex
import subprocess
import sys
from pathlib import Path

from clip_sync import find_adb, is_usb

DOWNLOADS = "/storage/emulated/0/Download"
DATA = Path(os.environ.get("XDG_DATA_HOME") or Path.home() / ".local/share")
MENU_SCRIPT = DATA / "nautilus/scripts/Send to Phone"


class SendError(Exception):
    pass


class Phone:
    def __init__(self):
        self.adb = find_adb()
        lines = self.run("devices").stdout.splitlines()[1:]
        states = dict(line.split("\t", 1) for line in lines if "\t" in line)
        states = {serial: state for serial, state in states.items() if is_usb(serial)}
        ready = [serial for serial, state in states.items() if state == "device"]
        if len(ready) > 1:
            raise SendError("More than one phone is plugged in")
        if not ready:
            raise SendError("Unlock the phone and allow USB debugging from this computer"
                            if "unauthorized" in states.values() else "No phone is plugged in")
        self.serial = ready[0]

    def run(self, *args):
        return subprocess.run([self.adb, *args], stdin=subprocess.DEVNULL, capture_output=True,
                              text=True, errors="replace")

    def shell(self, *args):
        return self.run("-s", self.serial, "shell", shlex.join(args))

    def free_path(self, file):
        """A path in Download that nothing has yet, close to the name of [file]."""
        name = re.sub(r'[\x00-\x1f"*:<>?\\|]', "_", file.name)  # Android doesn't allow these
        stem, suffix = (name, "") if file.is_dir() else os.path.splitext(name)
        number = 0
        while True:
            path = f"{DOWNLOADS}/{stem}{f' ({number})' if number else ''}{suffix}"
            # Prints the answer, so that a lost connection isn't taken for "free".
            answer = self.run("-s", self.serial, "shell",
                              f"[ -e {shlex.quote(path)} ] && echo taken || echo free")
            if answer.stdout.strip() == "free":
                return path
            if answer.stdout.strip() != "taken":
                raise SendError(answer.stderr.strip() or "The phone did not answer")
            number += 1

    def send(self, file):
        """Returns the name that [file] got on the phone."""
        if not file.exists():
            raise SendError("No such file")
        path = self.free_path(file)
        push = self.run("-s", self.serial, "push", str(file), path)
        if push.returncode != 0:
            self.shell("rm", "-rf", path)  # the part that arrived; nothing was there before
            lines = (push.stderr.strip() or push.stdout.strip()).splitlines()
            raise SendError(lines[-1] if lines else "adb could not send it")
        # Lets apps that use Android's media index, such as the gallery, find it right away.
        self.shell("content", "call", "--uri", "content://media", "--method", "scan_file",
                   "--arg", path)
        return path.rsplit("/", 1)[1]


def tell(message):
    print(message, flush=True)
    if not sys.stdout.isatty():  # started from the file manager
        try:
            subprocess.run(["notify-send", "--app-name=Clip Sync", "--icon=phone",
                            "Send to Phone", message])
        except FileNotFoundError:
            pass


def send_all(files):
    sent, failed = [], []
    try:
        phone = Phone()
    except SendError as e:
        tell(str(e))
        return 1
    tell(f"Sending {files[0].name if len(files) == 1 else f'{len(files)} items'}…")
    for file in files:
        try:
            sent.append(phone.send(file))
        except SendError as e:
            failed.append(f"Could not send {file.name}: {e}")
    if sent:
        tell(f"In Downloads: {', '.join(sent)}")
    if failed:
        tell("\n".join(failed))
    return 1 if failed else 0


def install():
    MENU_SCRIPT.parent.mkdir(parents=True, exist_ok=True)
    # Files runs it in the open folder, with the names of the selected files.
    MENU_SCRIPT.write_text(
        f'#!/bin/sh\nexec /usr/bin/python3 {shlex.quote(str(Path(__file__).resolve()))} -- "$@"\n')
    MENU_SCRIPT.chmod(0o755)
    print("Added. In Files, right-click a file, then Scripts > Send to Phone")


def main(args):
    if args == ["--install"]:
        install()
    elif args == ["--uninstall"]:
        MENU_SCRIPT.unlink(missing_ok=True)
    elif args[:1] == ["--"] and len(args) == 1:
        tell("Select a file on this computer first")
        return 1
    else:
        files = args[1:] if args[:1] == ["--"] else args
        if not files or (files is args and args[0].startswith("-")):
            print(__doc__.split("\n\nThe phone")[0])
            return 2
        return send_all([Path(os.path.abspath(file)) for file in files])
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
