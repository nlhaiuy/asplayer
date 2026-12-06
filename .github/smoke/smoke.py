import glob, math, os, re, struct, subprocess, time, xml.etree.ElementTree as ET

PKG = "com.nlhaiuy.asplayer"
os.makedirs("shots", exist_ok=True)
failures = []


def adb(*args, check=False):
    return subprocess.run(["adb", *args], capture_output=True, check=check).stdout


def shell(cmd):
    return adb("shell", cmd).decode(errors="replace")


def shot(name):
    open(f"shots/{name}.png", "wb").write(adb("exec-out", "screencap", "-p"))


def dismiss_anr(found):
    # 慢速模拟器上系统桌面偶尔无响应，弹窗会挡住应用
    if not any("isn't responding" in (n.get("text") or "") for n in found):
        return False
    if any(PKG in (n.get("text") or "") or "asplayer" in (n.get("text") or "").lower() for n in found):
        failures.append("app ANR")
    for n in found:
        if n.get("text") == "Close app":
            box = [int(v) for v in re.findall(r"\d+", n.get("bounds"))]
            shell(f"input tap {(box[0] + box[2]) // 2} {(box[1] + box[3]) // 2}")
    return True


def nodes():
    for _ in range(3):
        shell("rm -f /data/local/tmp/u.xml; uiautomator dump /data/local/tmp/u.xml")
        text = shell("cat /data/local/tmp/u.xml")
        if text.startswith("<?xml"):
            found = list(ET.fromstring(text.encode()).iter("node"))
            if not dismiss_anr(found):
                return found
        time.sleep(2)
    return []


def find(pattern):
    for n in nodes():
        for value in (n.get("text"), n.get("content-desc")):
            if value and re.search(pattern, value, re.I):
                return [int(v) for v in re.findall(r"\d+", n.get("bounds"))]
    return None


def tap(pattern, required=True, wait=2):
    box = find(pattern)
    for _ in range(5 if required else 0):
        if box:
            break
        time.sleep(3)
        box = find(pattern)
    if not box:
        if required:
            failures.append(f"not found: {pattern}")
            shot(f"missing-{len(failures)}")
        return False
    shell(f"input tap {(box[0] + box[2]) // 2} {(box[1] + box[3]) // 2}")
    time.sleep(wait)
    return True


def launch():
    shell(f"am start -n {PKG}/.MainActivity")
    time.sleep(6)
    tap(r"^(Allow|允许)$", required=False)


def alive(stage):
    if not shell(f"pidof {PKG}").strip():
        failures.append(f"process dead after {stage}")



def position():
    return re.findall(r"state=PLAYING\(3\), position=(\d+)", shell("dumpsys media_session"))


def back():
    shell("input keyevent BACK")
    time.sleep(2)


adb("logcat", "-c")
adb("install", "app/build/outputs/apk/release/app-release.apk", check=True)
launch()
shot("01-local-empty")
tap("^音声库$|切换音声库", wait=6)
for _ in range(8):
    if find("字幕|下载|★"):
        break
    time.sleep(3)
shot("02-online-list")
if not find("★"):
    failures.append("online list empty")
tap("^热门$", wait=6)
shot("03-popular")
tap("^仅字幕$", wait=6)
shot("04-subtitle-only")
tap("^搜索$")
shot("05-search")
back()
tap("^登录$|^账号$", wait=2)
shot("06-account")
back()
time.sleep(1)
# 打开第一部作品
shell("input tap 270 900")
time.sleep(6)
shot("07-work")
for _ in range(10):
    if not find("^重试$") and find("个|音频|\\d+:\\d+"):
        break
    time.sleep(3)
shell("input swipe 540 1800 540 700 400")
time.sleep(2)
shot("08-work-tracks")
if not tap("\\d+:\\d\\d", wait=10, required=False):
    failures.append("no track row")
shot("09-playing")
for _ in range(6):
    if position():
        break
    time.sleep(5)
if not position():
    failures.append("online track not playing")
else:
    print("ONLINE POSITION", position())
shell("input tap 540 2150")
time.sleep(3)
shot("10-nowplaying")
alive("end")
log = adb("logcat", "-d").decode(errors="replace")
open("shots/logcat.txt", "w").write(log)
crashes = [l for l in log.splitlines() if "FATAL EXCEPTION" in l or "ANR in " + PKG in l]
failures += crashes
errors = [l for l in log.splitlines() if re.search(r"ExoPlayerImpl|AndroidRuntime|HttpDataSource", l) and " E " in l]
open("shots/result.txt", "w").write("\n".join(["FAILURES:", *failures, "", "ERRORS:", *errors[:60]]))
print(open("shots/result.txt").read())
raise SystemExit(1 if failures else 0)
