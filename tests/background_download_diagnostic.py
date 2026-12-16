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
    sdk=int(adb("shell","getprop","ro.build.version.sdk").stdout.strip())
    check("API matches emulator",sdk==int(os.environ.get("EXPECTED_API",sdk)),str(sdk))
    previous = Path("dist/previous.apk")
    if previous.exists():
        res = adb("install", "-r", str(previous), timeout=150)
        check("Previous release installs", "Success" in res.stdout)
        adb("shell", "am", "start", "-n", PACKAGE+"/.MainActivity")
        time.sleep(3)
        adb("shell", "am", "force-stop", PACKAGE)
    res=adb("install","-r",APK,timeout=150)
    check("Signed APK installed","Success" in res.stdout,res.stdout.strip())
    if previous.exists():
        package = adb("shell", "dumpsys", "package", PACKAGE).stdout
        expected = os.environ.get("EXPECTED_VERSION", "0.7.2")
        check("Upgrade installs " + expected, "versionName=" + expected in package)
    adb("logcat","-c")
    adb("shell","am","start","-n",PACKAGE+"/.MainActivity")
    root=None
    for i in range(10):
        time.sleep(2)
        root=dump("start-"+str(i))
        if elements(root,"精选 Android 开源应用"):
            break
        adb("shell","am","start","-n",PACKAGE+"/.MainActivity",check=False)
    check("Non-debuggable signed app launches",root is not None and
          bool(elements(root,"精选 Android 开源应用")))
    counts = {sum(not app.get("delistedReason") for app in json.loads(Path(p).read_text())) for p in ("catalog/apps.json", "app/src/main/assets/apps.json")}
    deployed = Path("tests/deployed-apps.json")
    if deployed.exists():
        counts.add(sum(not app.get("delistedReason") for app in json.loads(deployed.read_text())))
    check("Catalog count shown", any(elements(root, f"{n} 个项目") for n in counts))
    check("Settings accessible from top right",bool(elements(root,"设置")))
    check("No old bottom navigation",not elements(root,"测速") and
          not elements(root,"关于"))
    screenshot("01_release_home")
    # Software-rendered CI emulators occasionally lose taps to a transient
    # system overlay. Retry only while the catalog is still visible; never
    # report settings as passed without seeing real settings controls.
    for attempt in range(6):
        root=dump("settings-attempt-"+str(attempt))
        if elements(root,"刷新应用目录") and elements(root,"进入下载与测速"):
            break
        setting=elements(root,"设置")
        if not setting:
            time.sleep(2)
            continue
        tap(setting[-1])
        time.sleep(2)
    root=dump("02_release_settings")
    check("Settings shows second-level download controls",bool(elements(root,"进入下载与测速")))
    check("Settings includes online catalog refresh",bool(elements(root,"刷新应用目录")))
    check("GitHub recommendation entry present", bool(elements(root,"提交应用推荐")) or find("提交应用推荐", attempts=4) is not None)
    screenshot("02_release_settings")
    for attempt in range(7):
        root=dump("02_download_submenu_attempt_"+str(attempt))
        if elements(root,"开始测速") and elements(root,"智能优选"):
            break
        menu=elements(root,"进入下载与测速")
        if menu:
            tap(menu[0])
        else:
            time.sleep(1)
    root=dump("02_download_submenu")
    check("Benchmark appears in secondary menu",bool(elements(root,"开始测速")))
    check("Mirrors appear in secondary menu",bool(elements(root,"智能优选")))
    screenshot("02_download_submenu")
    for attempt in range(5):
        root=dump("02_back_to_settings_"+str(attempt))
        if elements(root,"刷新应用目录"): break
        back_menu=elements(root,"返回设置")
        if back_menu: tap(back_menu[0])
        else: adb("shell","input","keyevent","4")

    # Prefer the visible Material 3 back control. Software-rendered Android
    # emulators can lose a single key event during system animations.
    for attempt in range(6):
        root=dump("back-attempt-"+str(attempt))
        if elements(root,"精选 Android 开源应用"):
            break
        back=elements(root,"返回应用列表")
        if back:
            tap(back[-1])
        else:
            adb("shell","input","keyevent","4")
        time.sleep(2)
    root=dump("03_back_home")
    check("Back returns to catalog",bool(elements(root,"精选 Android 开源应用")))
    pid=adb("shell","pidof",PACKAGE,check=False).stdout.strip()
    check("App process remains alive",bool(pid))
    screenshot("03_release_home_back")


    mode = os.environ["BACKGROUND_CASE"]
    tap(find("设置"))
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

    adb("emu", "network", "speed", "2500:2500")
    # Tap without waiting so a fast asset cannot finish before establishing the baseline.
    x1, y1, x2, y2 = bounds(button)
    adb("shell", "input", "tap", str((x1+x2)//2), str((y1+y2)//2))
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
        adb("shell", "run-as", PACKAGE, "kill", "-9", pid)
        check("Original process terminated", wait_until(lambda: pid not in adb(
            "shell", "pidof", PACKAGE, check=False).stdout.split(), 10))
        # A crash or OS reclaim does not persist a resumable transfer in the current version.
        snapshot = filesize(pending)
        adb("emu", "network", "speed", "full")
        adb("shell", "am", "start", "-W", "-n", PACKAGE + "/.MainActivity")
        time.sleep(8)
        check("Interruption reproduced after process loss",
              snapshot > 0 and filesize(pending) == snapshot and not filesize(complete), str(snapshot))
    else:
        progressed = wait_until(lambda: filesize(complete) or
            (filesize(pending) if filesize(pending) > initial else None), 25)
        check("Bytes progressed without bringing ACS to foreground", progressed, str(progressed))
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
