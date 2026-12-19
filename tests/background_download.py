"""Exercise uninterrupted and killed-process download scenarios on an Android emulator."""
import json
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

PACKAGE = "io.github.u0axuan.androidchinasetup"
APK = "dist/Android-China-Setup.apk"
RESULTS = Path("test-results/background-download")
RESULTS.mkdir(parents=True, exist_ok=True)
checks = []

def adb(*args, check=True, timeout=50):
    return subprocess.run(["adb", *args], check=check, timeout=timeout,
                          capture_output=True, text=True)

def check(name, result, detail=""):
    checks.append({"name":name, "passed":bool(result), "detail":detail})
    print(("PASS: " if result else "FAIL: ") + name + " " + detail, flush=True)
    if not result:
        raise AssertionError(name + ": " + detail)

def elements(root, label):
    return [n for n in root.iter("node") if
            label in n.attrib.get("text", "") or
            label in n.attrib.get("content-desc", "")]

def bounds(n):
    return list(map(int, re.findall(r"\d+", n.attrib.get("bounds", ""))))

def tap(n):
    b = bounds(n)
    if len(b) == 4:
        adb("shell", "input", "tap", str((b[0]+b[2])//2), str((b[1]+b[3])//2))
        time.sleep(1)

def screenshot(name):
    try:
        data = subprocess.run(["adb","exec-out","screencap","-p"],
                              check=True, capture_output=True, timeout=40).stdout
        (RESULTS/(name+".png")).write_bytes(data)
    except Exception as e:
        print("Screenshot failed: "+str(e), flush=True)

def dump(name):
    for i in range(8):
        adb("shell","uiautomator","dump","/sdcard/ui.xml",check=False)
        xml=adb("shell","cat","/sdcard/ui.xml",check=False).stdout
        try:
            root=ET.fromstring(xml)
        except Exception:
            time.sleep(1)
            continue
        if elements(root, "Pixel Launcher isn't responding"):
            wait=elements(root,"Wait")
            if wait:
                tap(wait[0])
                continue
        (RESULTS/(name+".xml")).write_text(xml,encoding="utf-8")
        return root
    raise RuntimeError("Unable to dump release UI")

def find(label, attempts=16, exact=False):
    for i in range(attempts):
        root = dump("find_" + label + "_" + str(i))
        found = ([n for n in root.iter("node") if label in (n.get("text"), n.get("content-desc"))]
                 if exact else elements(root, label))
        visible = [node for node in found if bounds(node)[3] - bounds(node)[1] >= 30]
        if visible:
            return visible[0]
        # Slow, overlapping swipes keep every row on screen for at least one dump.
        adb("shell", "input", "swipe", "520", "1450", "520", "850", "600")
    raise AssertionError("Cannot find " + label)

try:
    sdk = int(adb("shell", "getprop", "ro.build.version.sdk").stdout.strip())
    check("Expected Android API", sdk == int(os.environ["EXPECTED_API"]), str(sdk))
    mode = os.environ["BACKGROUND_CASE"]
    check("Debug APK installed", "Success" in adb("install", "-r", APK, timeout=150).stdout)
    if sdk >= 33:
        adb("shell", "pm", "grant", PACKAGE, "android.permission.POST_NOTIFICATIONS")
    adb("logcat", "-c")
    adb("shell", "am", "start", "-W", "-n", PACKAGE + "/.MainActivity")
    tap(find("设置", exact=True))
    tap(find("进入下载与测速"))
    tap(find("GitHub 官方直连"))
    tap(find("返回设置"))
    tap(find("返回应用列表"))
    tap(find("Material Files"))
    button = find("下载官方 APK", exact=True)
    pending = "cache/apk_downloads/pending.apk"
    complete = "cache/apk_downloads/zhanghai@MaterialFiles.apk"

    def filesize(path):
        r = adb("shell", "run-as", PACKAGE, "stat", "-c", "%s", path, check=False)
        return int(r.stdout.strip()) if r.returncode == 0 else 0

    def wait_until(predicate, seconds):
        end = time.monotonic() + seconds
        while time.monotonic() < end:
            value = predicate()
            if value:
                return value
            time.sleep(0.15)
        return None

    adb("emu", "network", "speed", "2200:2200")
    # Tap without waiting so a fast asset cannot finish before establishing the baseline.
    for attempt in range(3):
        x1, y1, x2, y2 = bounds(button)
        adb("shell", "input", "tap", str((x1+x2)//2), str((y1+y2)//2))
        started = wait_until(lambda: filesize(pending) or filesize(complete) or
            ".DownloadService" in adb("shell", "dumpsys", "activity", "services", PACKAGE).stdout, 5)
        if started:
            break
        visible = [node for node in dump(f"download-tap-{attempt}").iter("node")
                   if node.get("text") == "下载官方 APK" and node.get("enabled") == "true"]
        if not visible:
            break
        button = visible[0]
    initial = wait_until(lambda: filesize(pending), 60)
    check("Transfer started before leaving the foreground", initial and not filesize(complete), str(initial))
    pid = adb("shell", "pidof", PACKAGE).stdout.strip().split()[0]
    adb("shell", "input", "keyevent", "KEYCODE_HOME")
    if mode == "screen-off":
        adb("shell", "input", "keyevent", "KEYCODE_SLEEP")
        def screen_off():
            power = adb("shell", "dumpsys", "power").stdout
            return any(pattern in power for pattern in ("Display Power: state=OFF", "mWakefulness=Asleep", "mWakefulness=Dozing"))
        check("Screen actually switched off", wait_until(screen_off, 8))
    else:
        current = adb("shell", "dumpsys", "activity", "activities").stdout
        resumed = [line for line in current.splitlines() if "ResumedActivity" in line]
        check("ACS is in the background", bool(resumed) and not any(PACKAGE in l for l in resumed), str(resumed)[:600])

    if mode == "process-kill":
        # The API 30 production image denies run-as SELinux process signals.
        # Use Activity Manager's debug crash command on that emulator.
        command = ("am", "crash", "--user", "0", pid) if sdk == 30 else ("run-as", PACKAGE, "kill", "-9", pid)
        stopped = adb("shell", *command, check=False)
        check("Request abrupt app process termination", stopped.returncode == 0, stopped.stderr.strip())
        check("Original process terminated", wait_until(lambda: pid not in adb(
            "shell", "pidof", PACKAGE, check=False).stdout.split(), 10))
        snapshot = filesize(pending)
        check("Partial APK survives process loss", snapshot and not filesize(complete), str(snapshot))
        adb("emu", "network", "speed", "full")
        def resumed_from_offset():
            logs = adb("logcat", "-d", "-s", "AcsDownload:I").stdout
            return re.search(r"Resuming from byte ([1-9][0-9]*)", logs)
        resumed = wait_until(resumed_from_offset, 55)
        check("Sticky service resumes using HTTP Range without reopening ACS", resumed,
              resumed.group(1) if resumed else "")
        size = wait_until(lambda: filesize(complete), 60)
        check("Resumed APK fully verified and committed in the background", size, str(size))
        adb("shell", "am", "start", "-W", "-n", PACKAGE + "/.MainActivity",
            "--es", "download-project", "zhanghai/MaterialFiles")
        check("Returning to ACS shows Install", find("安装", exact=True) is not None)
    else:
        progressed = wait_until(lambda: filesize(complete) or
            (filesize(pending) if filesize(pending) > initial else None), 25)
        check("Bytes progressed without bringing ACS to foreground", progressed, str(progressed))
        def download_notification():
            notifications = adb("shell", "dumpsys", "notification", "--noredact").stdout
            (RESULTS / "notifications.txt").write_text(notifications)
            for record in notifications.split("NotificationRecord(")[1:]:
                header = record.splitlines()[0]
                if f"pkg={PACKAGE} " in header and " id=41 " in header:
                    if "android.progressIndeterminate=Boolean (false)" in record:
                        return record
            return None

        record = wait_until(download_notification, 5)
        check("Download notification exposes determinate Android progress", record)
        check("Download progress is measured out of 100",
              "android.progressMax=Integer (100)" in record)
        check("Download progress is within the transfer range",
              re.search(r"android\.progress=Integer \(\d{1,2}\)", record))
        check("Download notification offers pause and cancel", '"暂停"' in record and '"取消"' in record)
        check("Download notification has no vendor-specific extras", "miui.focus." not in record)
        adb("emu", "network", "speed", "full")
        size = wait_until(lambda: filesize(complete), 60)
        check("Verified APK committed while ACS stayed in the background", size, str(size))
        if mode == "screen-off":
            adb("shell", "input", "keyevent", "KEYCODE_WAKEUP")
            adb("shell", "wm", "dismiss-keyguard", check=False)
        adb("shell", "am", "start", "-W", "-n", PACKAGE + "/.MainActivity")
        check("Returning to ACS shows Install", find("安装", exact=True) is not None)
        screenshot("completed")
except Exception as error:
    checks.append({"name": "blocking_error", "passed": False, "detail": repr(error)})
    print("FAIL: " + repr(error), flush=True)
finally:
    adb("emu", "network", "speed", "full", check=False)
    adb("shell", "input", "keyevent", "KEYCODE_WAKEUP", check=False)
    (RESULTS/"results.json").write_text(json.dumps(checks, ensure_ascii=False, indent=2))
    (RESULTS/"logcat.txt").write_text(adb("logcat", "-d", "-v", "time", check=False).stdout[-400000:])
if not all(x["passed"] for x in checks):
    sys.exit(1)
