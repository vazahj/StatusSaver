"""Tiny UI driver for the screenshot emulator ONLY (serial emulator-5580). Usage: python emu.py <cmd> [args]

  ui                      list visible nodes (id / text / desc / bounds)
  tap-id <id>             tap view with resource-id ending in :id/<id>
  tap-text <text>         tap first node whose text or content-desc equals <text> (case-insensitive)
  wait-text <text> [sec]  wait until text appears
  shot <file.png>         save a screenshot
  sh <shell command...>   run adb shell
"""
import os
import re
import subprocess
import sys
import time

ADB = r"C:\Users\LENOVO\AppData\Local\Android\Sdk\platform-tools\adb.exe"
SERIAL = "emulator-5580"


def adb(*args, binary=False):
    out = subprocess.run([ADB, "-s", SERIAL, *args], capture_output=True)
    return out.stdout if binary else out.stdout.decode("utf-8", "replace")


def nodes():
    for _ in range(5):
        adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
        xml = adb("shell", "cat", "/sdcard/ui.xml")
        if "<hierarchy" in xml:
            break
        time.sleep(1)
    result = []
    for n in re.findall(r"<node [^>]*?>", xml):
        get = lambda a: (re.search(a + r'="([^"]*)"', n) or [None, ""])[1]
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
        if not b:
            continue
        x1, y1, x2, y2 = map(int, b.groups())
        result.append(dict(id=get("resource-id").split(":id/")[-1], text=get("text"), desc=get("content-desc"),
                           pkg=get("package"), cx=(x1 + x2) // 2, cy=(y1 + y2) // 2, bounds=(x1, y1, x2, y2)))
    return result


def find(pred):
    return next((n for n in nodes() if pred(n)), None)


def tap(n):
    adb("shell", "input", "tap", str(n["cx"]), str(n["cy"]))


def main():
    cmd, args = sys.argv[1], sys.argv[2:]
    if cmd == "ui":
        for n in nodes():
            if n["id"] or n["text"] or n["desc"]:
                print(f'{n["id"][:22]:22} | {n["text"][:40]:40} | {n["desc"][:30]:30} | {n["bounds"]}')
    elif cmd in ("tap-id", "long-id"):
        # optional 2nd arg: 1-based index among nodes with that id
        matches = [n for n in nodes() if n["id"] == args[0]]
        idx = int(args[1]) - 1 if len(args) > 1 else 0
        if len(matches) <= idx:
            sys.exit(f"id not found: {args[0]} #{idx + 1}")
        n = matches[idx]
        if cmd == "tap-id":
            tap(n)
        else:
            adb("shell", "input", "swipe", str(n["cx"]), str(n["cy"]), str(n["cx"]), str(n["cy"]), "900")
        print(cmd, args[0], idx + 1, (n["cx"], n["cy"]))
    elif cmd == "tap-text":
        t = args[0].lower()
        n = find(lambda n: n["text"].lower() == t or n["desc"].lower() == t)
        if not n:
            sys.exit(f"text not found: {args[0]}")
        tap(n); print("tapped", repr(args[0]), (n["cx"], n["cy"]))
    elif cmd == "wait-text":
        t, end = args[0].lower(), time.time() + float(args[1] if len(args) > 1 else 20)
        while time.time() < end:
            if find(lambda n: t in n["text"].lower() or t in n["desc"].lower()):
                print("found", repr(args[0])); return
            time.sleep(1)
        sys.exit(f"timeout waiting for {args[0]}")
    elif cmd == "shot":
        png = adb("exec-out", "screencap", "-p", binary=True)
        os.makedirs(os.path.dirname(os.path.abspath(args[0])), exist_ok=True)
        open(args[0], "wb").write(png); print("saved", args[0], len(png), "bytes")
    elif cmd == "sh":
        print(adb("shell", *args), end="")
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main()
