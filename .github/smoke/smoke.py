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


# 24 bit / 96 kHz 测试音频与字幕
rate, seconds = 96000, 150
second = bytearray()
for i in range(rate):
    v = int(math.sin(2 * math.pi * 440 * i / rate) * 0.2 * 8388607)
    b = v.to_bytes(3, "little", signed=True)
    second += b + b
data = bytes(second) * seconds
header = struct.pack("<4sI4s4sIHHIIHH4sI", b"RIFF", 36 + len(data), b"WAVE", b"fmt ", 16, 1, 2, rate,
                     rate * 6, 6, 24, b"data", len(data))
open("t.wav", "wb").write(header + data)
open("t.vtt", "w").write("WEBVTT\n\n00:00.000 --> 04:00.000\nこんばんは 晚上好\n\n04:01.000 --> 04:02.000\n下一句不应出现\n")
folder = "/sdcard/Music/RJ299717test"
# 刚开机时外部存储可能还没就绪，失败就重试并打印原因
for attempt in range(8):
    shell(f"mkdir -p {folder}")
    results = [subprocess.run(["adb", "push", src, dst], capture_output=True)
               for src, dst in (("t.wav", f"{folder}/01.wav"), ("t.vtt", f"{folder}/01.wav.vtt"))]
    if all(r.returncode == 0 for r in results):
        break
    print("PUSH", attempt, [r.stdout[-300:] + r.stderr[-300:] for r in results], shell("df -h /sdcard /data"))
    time.sleep(15)
adb("logcat", "-c")

# 旧版先运行一次，再覆盖安装新版
adb("install", glob.glob("old/*.apk")[0], check=True)
launch()
alive("old launch")
shell(f"am force-stop {PKG}")
adb("install", "-r", "app/build/outputs/apk/release/app-release.apk", check=True)
launch()
alive("upgrade launch")
shot("01-start")

tap("添加文件夹|选择文件夹", wait=4)
for _ in range(10):
    if find("^(Music|RJ299717test)$|Show roots"):
        break
    time.sleep(3)
shot("02-picker")
if not find("^RJ299717test$"):
    if not find("^Music$"):
        tap("Show roots", required=False)
        shot("03-roots")
        tap("sdk_gphone|Android SDK|Pixel", required=False)
    tap("^Music$", required=False)
tap("^RJ299717test$")
tap("Use this folder", wait=3)
tap("^Allow$", wait=8)
alive("scan")
shot("04-library")


def position():
    return re.findall(r"state=PLAYING\(3\), position=(\d+)", shell("dumpsys media_session"))


def expect_playing(stage):
    if not position():
        failures.append(f"not playing: {stage}")


def our_tracks(stage):
    pid = shell(f"pidof {PKG}").strip()
    text = shell("dumpsys media.audio_flinger")
    lines = [l for l in text.splitlines() if re.search(rf"\s{pid}\s", l) and re.search(r"\s(48000|96000)\s", l)]
    print(f"TRACK {stage}:", *lines[:2], sep="\n")


def back():
    shell("input keyevent BACK")
    time.sleep(2)


def up():
    shell("input swipe 540 1800 540 500 400")
    time.sleep(2)


tap("RJ299717|悪魔|恶魔", wait=3)
shot("05-work")
up()
shot("06-work-tracks")
tap("^01$", wait=4)
expect_playing("start")
shot("07-mini")
tap("^01$", wait=3)
shot("08-nowplaying")
def gone(pattern, stage):
    time.sleep(2)
    if find(pattern):
        failures.append(f"still open: {stage}")


tap("^更多$")
shot("09-more")
back()
gone("^播放速度$", "more")
# 上滑展开后只按一次返回就应关闭
tap("^声场与音量$")
shell("input swipe 540 1900 540 300 300")
time.sleep(2)
shot("10-sound-up")
back()
gone("^左右声道互换$", "sound after one back")
tap("WAV", wait=3)
shell("input swipe 540 1900 540 300 300")
time.sleep(2)
shot("11-info-up")
back()
gone("^解码与输出$|^源文件$", "info after one back")
tap("^A-B 循环：设置起点$", wait=3)
shot("12-ab")
tap("^A-B 循环：设置终点$")
tap("^A-B 循环：清除$")
# 点封面进歌词，点空白回封面
shell("input tap 540 700")
time.sleep(3)
shot("13-lyrics")
if not find("^更换字幕$"):
    failures.append("lyrics not opened by cover")
tap("^歌词提前 0.5 秒$")
shell("input tap 950 700")
time.sleep(3)
shot("14-cover-again")
if find("^更换字幕$"):
    failures.append("tap on blank did not close lyrics")
shell("input tap 540 700")
time.sleep(2)
back()
gone("^更换字幕$", "lyrics after back")
if not find("^收起$"):
    failures.append("back from lyrics closed player")
tap("^播放$|^暂停$", wait=3)
shot("15-paused")
tap("^播放$", wait=2)
shell(f"appops set {PKG} SYSTEM_ALERT_WINDOW allow")
tap("^悬浮歌词$", wait=3)
shell("input keyevent HOME")
time.sleep(4)
shot("16-floating")
launch()
if find("^收起$") is None:
    tap("^01$", wait=3)
tap("^悬浮歌词$", wait=2)
tap("^收起$", wait=3)
tap("^返回$", required=False)
# 授权齐全后冷启动应显示已授权
shell(f"pm grant {PKG} android.permission.POST_NOTIFICATIONS")
shell(f"appops set {PKG} REQUEST_INSTALL_PACKAGES allow")
shell(f"dumpsys deviceidle whitelist +{PKG}")
shell(f"am force-stop {PKG}")
launch()
tap("^设置$")
for _ in range(2):
    shell("input swipe 540 1800 540 500 400")
    time.sleep(2)
shot("17-granted")
if not find("^悬浮窗、通知、安装、后台权限$") or not find("^已授权$") or find("^一键授权$"):
    failures.append("permission row not showing granted")
alive("end")

log = adb("logcat", "-d").decode(errors="replace")
open("shots/logcat.txt", "w").write(log)
crashes = [l for l in log.splitlines() if "FATAL EXCEPTION" in l or "ANR in " + PKG in l]
failures += crashes
errors = [l for l in log.splitlines() if re.search(r"ExoPlayerImpl|AudioSink|AndroidRuntime", l) and " E " in l]
open("shots/result.txt", "w").write("\n".join(["FAILURES:", *failures, "", "ERRORS:", *errors[:100]]))
print(open("shots/result.txt").read())
raise SystemExit(1 if failures else 0)
