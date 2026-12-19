"""Install two inert fixtures to exercise Android package visibility and update labels offline."""
import json
import os
import re
from pathlib import Path
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET

def run(*args):
    return subprocess.check_output(list(map(str, args)), text=True)

app = "io.github.u0axuan.androidchinasetup"
pkg = "com.kingzcheung.xime"
sdk = Path(os.environ["ANDROID_HOME"])
build = sdk / "build-tools/35.0.0"
version = next(x["releaseVersion"].lstrip("v") for x in json.loads(Path("app/src/main/assets/apps.json").read_text()) if x.get("packageName") == pkg)

def inspect(expected, project=None):
    run("adb", "shell", "am", "start", "-W", "-n", app + "/.MainActivity")
    for _ in range(12):
        run("adb", "shell", "uiautomator", "dump", "/sdcard/version-test.xml")
        tree = ET.fromstring(run("adb", "shell", "cat", "/sdcard/version-test.xml"))
        labels = [n.get("text", "") for n in tree.iter("node")]
        if project:
            rows = []
            for node in tree.iter("node"):
                bounds = [int(n) for n in re.findall(r"\d+", node.get("bounds", ""))]
                texts = [child.get("text", "") for child in node.iter("node")]
                if len(bounds) == 4 and bounds[3] - bounds[1] < 500 and project in texts:
                    rows.append(texts)
            eligible = any(expected in texts and any("本机 " in text for text in texts) for texts in rows)
            if not eligible:
                run("adb", "shell", "input", "swipe", "520", "1450", "520", "1130", "500")
        else:
            eligible = expected in labels and any("本机 " in label for label in labels)
        if eligible and (expected != "更新" or "可更新应用" in labels):
            print("PASS: installed version action", expected)
            return
        time.sleep(0.5)
    raise AssertionError((expected, labels))

def install_fixture(tmp, test_key, pkg, code, name):
    manifest = tmp / "AndroidManifest.xml"
    manifest.write_text(f'<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{pkg}" android:versionCode="{code}" android:versionName="{name}"><uses-sdk android:minSdkVersion="30" android:targetSdkVersion="35"/><application android:hasCode="false"/></manifest>')
    unsigned = tmp / f"unsigned{code}.apk"
    signed = tmp / f"signed{code}.apk"
    run(build/"aapt", "package", "-M", manifest, "-I", sdk/"platforms/android-35/android.jar", "-F", unsigned)
    run(build/"apksigner", "sign", "--ks", test_key, "--ks-pass", "pass:android", "--out", signed, unsigned)
    run("adb", "install", "-r", signed)

with tempfile.TemporaryDirectory() as tmp:
    tmp = Path(tmp)
    test_key = tmp / "fixture.p12"
    run("keytool", "-genkeypair", "-keystore", test_key, "-storepass", "android",
        "-keypass", "android", "-alias", "fixture", "-keyalg", "RSA", "-validity", "1",
        "-dname", "CN=Catalog Test Fixture")
    if sys.argv[1:] == ["--seed-update"]:
        install_fixture(tmp, test_key, "me.zhanghai.android.files", 1, "0.1")
        print("Seeded an old Material Files package to exercise the update button")
        sys.exit(0)
    run("adb", "shell", "pm", "clear", app)
    run("adb", "shell", "svc", "wifi", "disable")
    run("adb", "shell", "svc", "data", "disable")
    goofish = "io.github.u0axuan.goofishlite"
    olib = "com.open_library.app"
    lite = "com.github.zly2006.zhplus.lite"
    try:
        for code, name, label in [(1, "0.0.1", "更新"), (2, version, "已是最新版")]:
            run("adb", "shell", "input", "keyevent", "KEYCODE_HOME")
            install_fixture(tmp, test_key, pkg, code, name)
            inspect(label)
        run("adb", "uninstall", pkg)
        run("adb", "shell", "input", "keyevent", "KEYCODE_HOME")
        install_fixture(tmp, test_key, lite, 3, "0.32.1")
        inspect("已是最新版", "知乎++ Lite")
        run("adb", "shell", "pm", "clear", app)
        install_fixture(tmp, test_key, olib, 4, "0.0.1")
        inspect("更新", "Olib")
        run("adb", "shell", "pm", "clear", app)
        install_fixture(tmp, test_key, goofish, 5, "0.0.1")
        inspect("更新", "Goofish Lite")
    finally:
        subprocess.run(["adb", "uninstall", goofish], check=False)
        subprocess.run(["adb", "uninstall", olib], check=False)
        subprocess.run(["adb", "uninstall", lite], check=False)
        subprocess.run(["adb", "uninstall", pkg], check=False)
        run("adb", "shell", "svc", "wifi", "enable")
        run("adb", "shell", "svc", "data", "enable")
