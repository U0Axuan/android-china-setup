#!/usr/bin/env python3
"""Android China Setup V0.7 emulator UI smoke checks (API 30 and 35).

Offline catalog & settings are exercised end-to-end; external APK download
is optional since public GitHub network can be throttled on cloud runners.
"""
import json
import os
import re
import subprocess
import time
import xml.etree.ElementTree as ET
from pathlib import Path

OUT = Path("test-results/emulator")
OUT.mkdir(parents=True, exist_ok=True)
PACKAGE = "io.github.u0axuan.androidchinasetup"
APK = "app/build/outputs/apk/debug/app-debug.apk"
checks = []
# A fresh install can display the bundled catalog before the online refresh.
# Both counts come from reviewed files, not a hardcoded historical app total.
CATALOG_COUNTS = {
    sum(not app.get("delistedReason") for app in json.loads(Path(path).read_text(encoding="utf-8")))
    for path in ("app/src/main/assets/apps.json", "catalog/apps.json")
}
deployed = Path("tests/deployed-apps.json")
if deployed.exists():
    CATALOG_COUNTS.add(sum(not app.get("delistedReason") for app in json.loads(deployed.read_text())))

def catalog_count_visible(root, template):
    return any(matches(root, template.format(count=count)) for count in CATALOG_COUNTS)


def adb(*args, timeout=50, check=True):
    return subprocess.run(["adb", *args], text=True, capture_output=True,
                          timeout=timeout, check=check)

def assert_check(name, condition, info=""):
    checks.append({"name": name, "passed": bool(condition), "note": str(info)[:400]})
    print(("PASS" if condition else "FAIL") + ": " + name + " " + str(info)[:140], flush=True)
    if not condition:
        raise AssertionError(name + " " + str(info))

def shot(name):
    try:
        data = subprocess.run(["adb","exec-out","screencap","-p"],
                              capture_output=True, timeout=35, check=True).stdout
        (OUT / (name+".png")).write_bytes(data)
    except Exception as e:
        print("No screenshot:", e, flush=True)

def dump(label="window"):
    for i in range(7):
        try:
            adb("shell","uiautomator","dump","/sdcard/window.xml",timeout=50)
            xml = adb("shell","cat","/sdcard/window.xml").stdout
            root = ET.fromstring(xml)
            texts = [n.attrib.get("text","") for n in root.iter("node")]
            if any("Pixel Launcher isn't responding" in t for t in texts):
                button = next((n for n in root.iter("node")
                    if n.attrib.get("text") == "Wait"), None)
                if button is not None:
                    tap(button)
                    print("RECOVER: Pixel Launcher CI ANR dialog",flush=True)
                    continue
            (OUT/(label+".xml")).write_text(xml,encoding="utf-8")
            return root
        except Exception:
            time.sleep(1)
    raise RuntimeError("Cannot read UI hierarchy")

def matches(root, text, exact=False):
    return [n for n in root.iter("node")
            if any((v == text if exact else text in v) for v in
            (n.attrib.get("text",""),n.attrib.get("content-desc","")))]

def bounds(node):
    return [int(x) for x in re.findall(r"\d+", node.attrib.get("bounds",""))]

def tap(node):
    b=bounds(node)
    if len(b) == 4:
        adb("shell","input","tap",str((b[0]+b[2])//2),str((b[1]+b[3])//2))
        time.sleep(1.0)

def swipe(down=True):
    w, h = map(int, re.findall(r"\d+", adb("shell", "wm", "size").stdout)[-2:])
    adb("shell", "input", "swipe", str(w//2), str(int(h*(0.70 if down else 0.28))),
        str(w//2), str(int(h*(0.28 if down else 0.70))), "230")
    time.sleep(0.4)

def find(label, exact=False, attempts=10):
    for direction in (True,False):
        for i in range(attempts):
            root=dump("find_"+str(i))
            found=matches(root,label,exact)
            if found:
                return found[0]
            swipe(direction)
    raise AssertionError("Unable to find UI element: "+label)

def click(label,exact=False):
    tap(find(label,exact))

def hide_keyboard():
    state = adb("shell", "dumpsys", "input_method").stdout
    if re.search(r"(?:mInputShown|isInputViewShown)=true", state):
        adb("shell", "input", "keyevent", "4")
        time.sleep(1)

def fill_field(label, value):
    # A label can be visible underneath the IME. Find the actual EditText,
    # then verify focus before sending text; never type into a stale target.
    hide_keyboard()
    find(label)
    for attempt in range(8):
        root = dump("field_" + label + "_" + str(attempt))
        fields = [n for n in root.iter("node")
                  if n.attrib.get("class") == "android.widget.EditText"
                  and matches(n, label, True)]
        if fields:
            tap(fields[0])
            focused = dump("focus_" + label)
            candidates = [n for n in focused.iter("node")
                          if n.attrib.get("class") == "android.widget.EditText"
                          and n.attrib.get("focused") == "true"
                          and matches(n, label, True)]
            if candidates:
                adb("shell", "input", "keyevent", "KEYCODE_MOVE_END")
                adb("shell", "input", "keyevent", "--longpress", "KEYCODE_DEL")
                # Tests fill fresh/cleared fields, except invalid-address retry.
                for _ in range(len(candidates[0].attrib.get("text", ""))):
                    adb("shell", "input", "keyevent", "KEYCODE_DEL")
                adb("shell", "input", "text", value)
                root = dump("typed_" + label)
                assert_check("Input reaches " + label,
                    any(n.attrib.get("text") == value for n in root.iter("node")
                        if n.attrib.get("class") == "android.widget.EditText"))
                hide_keyboard()
                return
        hide_keyboard()
        swipe(True)
    raise AssertionError("Unable to focus input: " + label)

def pref():
    return adb("shell","run-as",PACKAGE,"cat",
               "shared_prefs/preferences.xml",check=False).stdout

def custom_prefixes():
    root = ET.fromstring(pref())
    value = next((n.text for n in root if n.attrib.get("name") == "customSources"), "[]")
    return [item["prefix"] for item in json.loads(value)]

try:
    api=int(adb("shell","getprop","ro.build.version.sdk").stdout.strip())
    assert_check("Expected emulator SDK",api==int(os.environ.get("EXPECTED_API",api)),api)
    assert_check("Android 11 minimum",api>=30)
    installed=adb("install","-r",APK,timeout=110)
    assert_check("APK installed","Success" in installed.stdout,installed.stdout)
    adb("logcat","-c")
    adb("shell","am","start","-n",PACKAGE+"/.MainActivity")
    root=None
    for i in range(7):
        time.sleep(2)
        root=dump("start_"+str(i))
        # Compose can expose the title before the action icons in the same frame.
        if matches(root,"Android China Setup",True) and matches(root,"设置",True):
            break
        if not matches(root,"精选 Android 开源应用"):
            adb("shell","am","start","-n",PACKAGE+"/.MainActivity")
    assert_check("App launched",bool(matches(root,"Android China Setup")))
    assert_check("Category index visible",bool(matches(root,"精选 Android 开源应用")))
    assert_check("Catalog item count visible",catalog_count_visible(root, "{count} 个项目"))
    assert_check("Settings entry in top bar",bool(matches(root,"设置",True)))
    assert_check("No bottom navigation",not matches(root,"测速",True) and
        not matches(root,"关于",True))
    assert_check("No app checkbox",not any(n.attrib.get("class")==
        "android.widget.CheckBox" for n in root.iter("node")))
    shot("01_category_home")
    # Do not scroll the catalog while waiting for a fixed toolbar action.
    for attempt in range(5):
        toolbar = dump(f"search_toolbar_{attempt}")
        if matches(toolbar, "退出搜索", True):
            break
        search = matches(toolbar, "搜索应用", True)
        if search:
            tap(search[0])
        else:
            time.sleep(1)
    assert_check("Search mode opened", bool(matches(dump("search_open"), "退出搜索", True)))
    # Swiping to find a filtered result can type gestures into the on-screen IME.
    for attempt in range(6):
        search_ui = dump(f"search_query_{attempt}")
        fields = [n for n in search_ui.iter("node") if n.get("class") == "android.widget.EditText"]
        if not fields:
            time.sleep(1)
            continue
        field = fields[0]
        if field.get("text") == "goofish" and matches(search_ui, "Goofish Lite", True):
            break
        if field.get("focused") != "true":
            tap(field)
        elif not field.get("text"):
            adb("shell", "input", "text", "goofish")
        time.sleep(1)
    assert_check("Search by name", bool(matches(search_ui, "Goofish Lite", True)) and
                 any(n.get("text") == "goofish" for n in fields))
    hide_keyboard()
    click("已安装", True)
    assert_check("Filter excludes absent package", find("没有匹配的应用", attempts=3) is not None)
    click("退出搜索", True)
    find("精选 Android 开源应用", True, attempts=3)

    header = dump("home_toolbar")
    update_button = matches(header, "一键更新", True)[0]
    settings_button = matches(header, "设置", True)[0]
    assert_check("Bulk update is left of settings", bounds(update_button)[2] <= bounds(settings_button)[2])
    assert_check("Home Star row removed", not matches(header, "给项目点 Star"))
    # A busy software-rendered emulator can drop an input event. Retry only
    # while the same visible announcement still offers its Hide action.
    for attempt in range(4):
        hidden = dump(f"hidden_announcement_{attempt}")
        hide = matches(hidden, "隐藏", True)
        if not hide:
            break
        tap(hide[0])
    assert_check("Announcement hidden for this session", not matches(dump("hidden_announcement"), "隐藏", True))
    click("设置", True)
    click("English", True)
    assert_check("English settings applied", find("Refresh catalog", True, attempts=4) is not None)
    click("Back to catalog")
    assert_check("English home applied", find("Open-source Android apps", True, attempts=4) is not None)
    click("Settings", True)
    click("简体中文", True)
    click("历史公告", True)
    assert_check("Announcement history opens", find("关闭", True, attempts=3) is not None)
    click("关闭", True)
    click("恢复首页公告", True)
    click("返回应用列表")
    assert_check("Announcement restored from settings", find("隐藏", True, attempts=4) is not None)
    click("查看完整公告", True)
    assert_check("Full announcement opens", find("关闭", True, attempts=3) is not None)
    shot("announcement_expanded")
    click("关闭", True)

    # Drag past the top and require a new cloud fetch result.
    dimensions = re.findall(r"\d+x\d+", adb("shell", "wm", "size").stdout)
    width, height = map(int, dimensions[-1].split("x"))
    for attempt in range(3):
        adb("shell", "input", "swipe", str(width // 2), str(height // 5),
            str(width // 2), str(height * 3 // 4), "480")
        for _ in range(5):
            refreshed = dump("pull_to_refresh")
            if matches(refreshed, "云端目录已刷新") or matches(refreshed, "目录更新失败，已保留离线内容"):
                break
        else:
            continue
        break
    assert_check("Top pull refresh reaches cloud fetch", bool(matches(refreshed, "云端目录已刷新")
                 or matches(refreshed, "目录更新失败，已保留离线内容")))


    time.sleep(6)
    after_snackbar = dump("after_refresh_snackbar")
    assert_check("Refresh message clears automatically", not matches(after_snackbar, "云端目录已刷新")
                 and not matches(after_snackbar, "目录更新失败，已保留离线内容"))

    # Browse first detail: compact readme snapshot and canonical project links.
    click("曦码输入法")
    root=dump("02_readme_sheet")
    for attempt in range(5):
        if matches(root,"阅读原项目 README 全文"): break
        # Metadata/icon arrival can move the row between dump and tap.
        # Retry from the observed home, never press Back there (it exits).
        if matches(root, "精选 Android 开源应用"):
            click("曦码输入法")
        elif matches(root, "Android China Setup") or matches(root, "曦码输入法"):
            find("阅读原项目 README 全文", attempts=4)
        else:
            raise AssertionError("Unexpected surface while opening README")
        root=dump("02_readme_retry_"+str(attempt))
    assert_check("Upstream README area displayed",bool(matches(root,"README")))
    assert_check("README is cached or offline",bool(matches(root,"离线摘要")) or bool(matches(root,"README 原文")))
    assert_check("Original README link",bool(matches(root,"阅读原项目 README 全文")))
    assert_check("Original project link",bool(matches(root,"访问原项目",True)))
    shot("02_readme_snapshot")
    click("许可协议 · GPL-3.0")
    terms = dump("02_license")
    assert_check("License obligations and upstream source", bool(matches(terms, "对应源码"))
                 and bool(matches(terms, "查看原项目声明")))
    click("关闭")
    adb("shell","input","keyevent","4")
    time.sleep(2)

    # Scan one stable LazyColumn in a single pass instead of performing
    # dozens of separate forward/backward searches (faster and less flaky).
    categories=["日常与效率","游戏与影音","网络与连接",
                "应用与文件","系统与调试","高级与 Root"]
    projects=["osu! (lazer)","DroidDeck","TagMacro","Canta",
              "DirtyFrag","KSuRoot","LocalSend","知乎--"]
    seen_categories=set()
    seen_projects=set()
    for direction in (True,False):
        for step in range(15):
            screen=dump("scan_"+str(direction)+"_"+str(step))
            assert not matches(screen, "知乎++", True), "Removed Zhihu++ is visible"
            seen_categories.update(c for c in categories if matches(screen,c))
            seen_projects.update(p for p in projects if matches(screen,p))
            if len(seen_categories)==len(categories) and len(seen_projects)==len(projects):
                break
            swipe(direction)
        if len(seen_categories)==len(categories) and len(seen_projects)==len(projects):
            break
    for category in categories:
        assert_check("Category "+category,category in seen_categories)
    for name in projects:
        assert_check("Catalog "+name,name in seen_projects)
    shot("03_catalog_bottom")
    click("KSuRoot")
    assert_check("High-risk warning visible",
        find("上游已归档 · 高风险 · 仅展示项目资料",attempts=7) is not None)
    assert_check("High risk README is accessible",
        find("README",attempts=7) is not None)
    assert_check("High risk root entry is informational",
        find("高风险系统工具仅展示原项目",attempts=7) is not None)
    root=dump("03_high_risk_sheet_bottom")
    assert_check("No exploit download action in risk sheet",
        not matches(root,"下载官方 APK"))
    shot("04_high_risk_readme")
    adb("shell","input","keyevent","4")
    time.sleep(2)

    # Capture frame performance as evidence, but emulator software GPU is noisy.
    adb("shell","dumpsys","gfxinfo",PACKAGE,"reset",check=False)
    for i in range(6): swipe(False)
    for i in range(6): swipe(True)
    frames=adb("shell","dumpsys","gfxinfo",PACKAGE,check=False).stdout
    (OUT/"frame_stats.txt").write_text(frames[-160000:],encoding="utf-8")
    assert_check("Frame stats captured",bool(frames.strip()))
    shot("05_scroll_performance")

    # The only settings entry is in the top-right bar.
    for cycle in range(3):
        for attempt in range(4):
            root = dump(f"06_settings_{cycle}_{attempt}")
            if matches(root, "进入下载与测速"):
                break
            sheet = matches(root, "Close sheet", True)
            if sheet:
                tap(sheet[0])
                continue
            button = matches(root, "设置", True)
            if button and matches(root, "Android China Setup"):
                tap(button[-1])
        assert_check(f"Settings opens from catalog {cycle + 1}", bool(matches(root, "进入下载与测速")))
        if cycle < 2:
            click("返回应用列表")
    assert_check("Settings opened",bool(matches(root,"进入下载与测速")))
    assert_check("Online catalog controls shown",bool(matches(root,"刷新应用目录")))
    assert_check("Online catalog count shown",catalog_count_visible(root, "已收录 {count} 个开源项目"))
    assert_check("Recommendation issue entry",find("提交应用推荐", attempts=4) is not None)
    click("进入下载与测速")
    assert_check("Speed test in secondary menu",bool(matches(dump("06_download_menu"),"开始测速")))
    assert_check("Auto mirror selector",bool(matches(dump("06_mirrors"),"智能优选")))
    shot("06_settings_speed")
    for name in ["GHFast","GH-Proxy","LLKK","GHProxy.net"]:
        find(name)
        assert_check("Mirror "+name,True)
    click("GHFast")
    assert_check("Mirror choice saved","ghfast" in pref())

    fill_field("源名称", "MyMirror")
    fill_field("HTTPS 镜像前缀", "http://invalid.example.com")
    click("添加加速源")
    assert_check("HTTP mirror rejected", bool(matches(dump("07_invalid_source"), "请输入合法 HTTPS")))
    assert_check("Invalid mirror not persisted", all(value != "http://invalid.example.com" for value in custom_prefixes()))
    fill_field("HTTPS 镜像前缀", "https://mirror.example.com")
    click("添加加速源")
    assert_check("Custom mirror persisted", any(value == "https://mirror.example.com" for value in custom_prefixes()))
    assert_check("Custom mirror success feedback", bool(matches(dump("07_added"), "已添加并选中 MyMirror")))
    shot("07_custom_source")

    # The speed action must be visible and respond; external connectivity
    # is not treated as proof that all community mirrors are available.
    click("开始测速")
    root=dump("08_speed_started")
    assert_check("Speed action responds",bool(matches(root,"测速")))
    time.sleep(10)
    shot("08_speed_results")

    # Proxy and About are sections of the same Settings page.
    # The proxy row can be only partly visible at the bottom (Android 15
    # reported y=2317..2400 on a 2400px screen). A tap there can be
    # intercepted by the system gesture/navigation area. Scroll until the
    # *entire* switch is in the safe centre of the view before tapping it.
    height=int(re.findall(r"\d+",adb("shell","wm","size").stdout)[-1])
    def visible_proxy_switch(label):
        ui=dump(label)
        labels=matches(ui,"自定义代理（默认关闭）")
        if not labels:
            return None
        row=(bounds(labels[0])[1]+bounds(labels[0])[3])//2
        switches=[n for n in ui.iter("node")
                  if n.attrib.get("checkable")=="true"
                  and n.attrib.get("class")=="android.view.View"
                  and n.attrib.get("clickable")=="true"
                  and len(bounds(n))==4
                  and abs((bounds(n)[1]+bounds(n)[3])//2-row)<170]
        if not switches:
            return None
        switch=min(switches,key=lambda n:
            abs((bounds(n)[1]+bounds(n)[3])//2-row))
        box=bounds(switch)
        if box[1] < height*0.18 or box[3] > height*0.78:
            return None
        return switch
    toggle=None
    for attempt in range(12):
        toggle=visible_proxy_switch("09_proxy_visible_"+str(attempt))
        if toggle is not None:
            break
        swipe(False if attempt < 6 else True)
    assert_check("Proxy toggle fully visible in safe touch area",toggle is not None)
    # Verify actual state, not that the tap command merely returned.
    if toggle.attrib.get("checked")!="true":
        tap(toggle)
    for attempt in range(4):
        switch=visible_proxy_switch("09_proxy_on_"+str(attempt))
        if switch is not None and switch.attrib.get("checked")=="true":
            break
        if switch is not None:
            tap(switch)
        else:
            swipe(True)
        time.sleep(0.7)
    assert_check("Proxy switch enabled",
        switch is not None and switch.attrib.get("checked")=="true")
    host_field=find("代理主机/IP",attempts=8)
    assert_check("Proxy details shown",host_field is not None)
    click("SOCKS5")
    assert_check("SOCKS5 persisted","SOCKS5" in pref())
    shot("09_proxy_settings")

    # Restore a working network configuration before update/network checks.
    toggle = visible_proxy_switch("09_disable_proxy")
    if toggle is not None and toggle.attrib.get("checked") == "true": tap(toggle)
    assert_check("Proxy disabled again", 'name="proxyEnabled" value="false"' in pref())
    click("返回设置")
    find("关于与自更新")
    assert_check("About and update integrated",True)
    find("检查更新")
    assert_check("Manual update control",True)
    find("访问原项目（GitHub）")
    assert_check("Source link in settings",True)
    shot("10_settings_about")
    assert_check("Keep Android Open link visible at About bottom",
        find("Keep Android Open · 保持 Android 开放", True) is not None)
    shot("10_settings_keep_android_open")

    click("返回应用列表")
    assert_check("Back returns to categories",bool(matches(dump("11_back"),"精选 Android 开源应用")))
    # Wait for the activity and its startup coroutine before reading persisted state.
    def catalog_state():
        xml = adb("shell", "run-as", PACKAGE, "cat", "shared_prefs/catalog-update.xml").stdout
        return {n.get("name"): n.get("value", n.text) for n in ET.fromstring(xml)}
    before = catalog_state()
    today = adb("shell", "date", "+%Y-%m-%d").stdout.strip()
    prior = int(before["last_attempt"])
    now = int(adb("shell", "date", "+%s").stdout.strip()) * 1000
    adb("shell", "am", "force-stop", PACKAGE)
    adb("shell", "am", "start", "-W", "-n", PACKAGE + "/.MainActivity")
    assert_check("Relaunch after preferences", find("精选 Android 开源应用", True) is not None)
    after = catalog_state()
    if before.get("last_success_day") == today:
        assert_check("Same-day successful refresh is not repeated", before == after, (before, after))
    elif now - prior >= 60_000:
        deadline = time.monotonic() + 20
        while after["last_attempt"] == before["last_attempt"] and time.monotonic() < deadline:
            time.sleep(0.5)
            after = catalog_state()
        assert_check("Eligible failed refresh retried", int(after["last_attempt"]) - prior >= 60_000,
                     (before, after, today, now))
    else:
        elapsed = int(after["last_attempt"]) - prior
        assert_check("Failed refresh observes retry cooldown", elapsed == 0 or elapsed >= 60_000,
                     (before, after))
    assert_check("Custom source survives restart",any(value == "https://mirror.example.com" for value in custom_prefixes()))
    shot("12_relaunch")
    # Delete the selected custom mirror and verify the automatic fallback.
    click("设置", True)
    click("进入下载与测速")
    click("删除", True)
    assert_check("Custom mirror deleted", all(value != "https://mirror.example.com" for value in custom_prefixes()))
    assert_check("Deleting selected mirror restores auto", '>auto<' in pref())
    click("返回设置")
    click("返回应用列表")

    # Offline cold start must retain the catalog and a readable detail.
    adb("shell", "svc", "wifi", "disable")
    adb("shell", "svc", "data", "disable")
    adb("shell", "am", "force-stop", PACKAGE)
    adb("shell", "am", "start", "-n", PACKAGE + "/.MainActivity")
    time.sleep(3)
    assert_check("Offline cold start shows catalog", catalog_count_visible(dump("14_offline"), "{count} 个项目"))
    click("曦码输入法")
    assert_check("Offline README fallback readable", bool(matches(dump("14_offline_detail"), "README")))
    shot("14_offline_detail")
    adb("shell", "input", "keyevent", "4")
    adb("shell", "svc", "wifi", "enable")
    adb("shell", "svc", "data", "enable")

    # Exercise navigation under font/theme/size changes, capture actual UI.
    for name, font, dark, size in [
        ("15_dark_large", "1.4", "yes", None),
        ("16_font_200", "2.0", "no", None),
        ("17_narrow", "1.0", "no", "840x1800"),
        ("18_landscape", "1.0", "yes", "2400x1080"),
        ("19_tablet", "1.0", "no", "2560x1600"),
    ]:
        adb("shell", "settings", "put", "system", "font_scale", font)
        adb("shell", "cmd", "uimode", "night", dark)
        if size: adb("shell", "wm", "size", size)
        time.sleep(3)
        assert_check(name + " catalog", bool(matches(dump(name), "Android China Setup")))
        shot(name + "_home")
        click("设置", True)
        find("进入下载与测速")
        shot(name + "_settings")
        click("进入下载与测速")
        find("开始测速")
        assert_check(name + " submenu usable", True)
        shot(name + "_download")
        click("返回设置")
        click("返回应用列表")
    adb("shell", "wm", "size", "reset")
    adb("shell", "settings", "put", "system", "font_scale", "1.0")
    adb("shell", "cmd", "uimode", "night", "no")
    # Exercise both translations with deterministic, offline cached documents.
    adb("shell", "am", "force-stop", PACKAGE)
    prefix = "ximeiorg/Xime/"
    paths = ["README.md", "README.zh-CN.md"]
    prefs = ET.Element("map")
    stamp = str(int(time.time() * 1000))
    def fixture(name, value):
        ET.SubElement(prefs, "string", name=prefix + name).text = value
        ET.SubElement(prefs, "long", name=prefix + name + ":time", value=stamp)
    fixture(":index", json.dumps(dict(original=paths[0], paths=paths, ref="main", originalTag="en")))
    ET.SubElement(prefs, "long", name=prefix + ":time", value=stamp)
    fixture(paths[0], "# English fixture")
    fixture(paths[1], "# 中文阅读测试")
    subprocess.run(["adb", "shell", "run-as", PACKAGE, "tee", "shared_prefs/readme-languages-v1.xml"],
                   input=ET.tostring(prefs, encoding="utf-8"), stdout=subprocess.DEVNULL, check=True)
    adb("shell", "svc", "wifi", "disable")
    adb("shell", "svc", "data", "disable")
    def launch_fixture_detail():
        adb("shell", "am", "start", "-W", "-n", PACKAGE + "/.MainActivity")
        for attempt in range(6):
            root = dump("fixture-open-" + str(attempt))
            if matches(root, "阅读原项目 README 全文"):
                return
            if matches(root, "精选 Android 开源应用"):
                click("曦码输入法", True)
            else:
                time.sleep(1)
        raise AssertionError("Fixture project detail did not open")

    try:
        launch_fixture_detail()
        assert_check("Chinese README is the initial document", find("# 中文阅读测试", True) is not None)
        click("排版预览", True)
        assert_check("Rendered heading", find("中文阅读测试", True) is not None)
        click("README 原文", True)
        assert_check("Original heading remains intact", find("# 中文阅读测试", True) is not None)
        if matches(dump(), "README 语言"):
            click("README 语言")
        click("英语", True)
        assert_check("Language selection changes the document", find("# English fixture", True) is not None)
        adb("shell", "am", "force-stop", PACKAGE)
        launch_fixture_detail()
        assert_check("Offline restart retains selected document", find("# English fixture", True) is not None)
    finally:
        adb("shell", "svc", "wifi", "enable")
        adb("shell", "svc", "data", "enable")
    assert_check("No app fatal exception", not re.search(
        r"FATAL EXCEPTION[^\n]*\n[^\n]*Process: " + re.escape(PACKAGE),
        adb("logcat", "-d", "-v", "brief").stdout))

except Exception as exc:
    checks.append({"name":"blocking_error","passed":False,"note":repr(exc)})
    print("FAIL: blocking_error",repr(exc),flush=True)
finally:
    shot("final_state")
    try:
        dump("final_state")
        (OUT/"preferences.xml").write_text(pref(), encoding="utf-8")
    except Exception: pass
    try:
        logs=adb("logcat","-d","-v","time",timeout=40,check=False).stdout
        (OUT/"logcat.txt").write_text(logs[-500000:],encoding="utf-8",errors="replace")
    except Exception: pass
    (OUT/"results.json").write_text(json.dumps(checks,ensure_ascii=False,indent=2),encoding="utf-8")
    print("Summary:",sum(1 for x in checks if x["passed"]),
          "passed,",sum(1 for x in checks if not x["passed"]),"failed",flush=True)

if not all(x["passed"] for x in checks):
    raise SystemExit(1)
