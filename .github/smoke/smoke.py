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
rate, seconds = 96000, 90
data = bytearray()
for i in range(rate * seconds):
    v = int(math.sin(2 * math.pi * 440 * i / rate) * 0.2 * 8388607)
    b = v.to_bytes(3, "little", signed=True)
    data += b + b
header = struct.pack("<4sI4s4sIHHIIHH4sI", b"RIFF", 36 + len(data), b"WAVE", b"fmt ", 16, 1, 2, rate,
                     rate * 6, 6, 24, b"data", len(data))
open("t.wav", "wb").write(header + data)
open("t.vtt", "w").write("WEBVTT\n\n00:00.000 --> 01:00.000\nこんばんは 晚上好\n")
folder = "/sdcard/Music/RJ299717test"
shell(f"mkdir -p {folder}")
adb("push", "t.wav", f"{folder}/01.wav", check=True)
adb("push", "t.vtt", f"{folder}/01.wav.vtt", check=True)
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

tap("RJ299717", wait=3)
shot("05-work")
tap("^播放$", wait=4)
alive("play")
shot("06-playing")
session = shell("dumpsys media_session")
open("shots/media_session.txt", "w").write(session)
if not re.search(r"state=PLAYING|state=3", session):
    failures.append("not playing after start")
open("shots/audio_flinger.txt", "w").write(shell("dumpsys media.audio_flinger"))

def position():
    m = re.findall(r"state=PLAYING\(3\), position=(\d+).*?updated=(\d+)", shell("dumpsys media_session"))
    return m


def expect_playing(stage):
    if not position():
        failures.append(f"not playing: {stage}")


def our_tracks(stage):
    pid = shell(f"pidof {PKG}").strip()
    text = shell("dumpsys media.audio_flinger")
    lines = [l for l in text.splitlines() if re.search(rf"\s{pid}\s", l) and re.search(r"\s(48000|96000)\s", l)]
    print(f"TRACK {stage}:", *lines[:4], sep="\n")
    return lines


def back_to(pattern):
    for _ in range(4):
        if find(pattern):
            return
        shell("input keyevent BACK")
        time.sleep(2)


def toggle(label):
    box = find(label)
    if not box:
        failures.append(f"not found: {label}")
        return
    shell(f"input tap 930 {(box[1] + box[3]) // 2}")
    time.sleep(3)


# 打开迷你播放器
tap("^01$")
shot("07-nowplaying")
expect_playing("now playing")
tap("音频信息", wait=3)
shot("08-info")
shell("input swipe 540 1900 540 300 300")
time.sleep(2)
shot("09-info-more")
back_to("^声场调节$")
tap("^声场调节$", wait=3)
toggle("左右声道互换")
toggle("单声道混合")
shot("10-sound")
time.sleep(5)
alive("dsp")
expect_playing("dsp on")
our_tracks("dsp on, hires on")
back_to("^音频信息$")
tap("音频信息", wait=3)
shell("input swipe 540 1900 540 300 300")
time.sleep(2)
shot("11-info-dsp")
if not find("已启用"):
    failures.append("dsp not reported as active")
back_to("^歌词$")
tap("^歌词$", wait=3)
shot("12-lyrics")
back_to("^设置$")
tap("^设置$")
shell("input swipe 540 1700 540 700 400")
time.sleep(2)
toggle("高解析度 PCM 输出")
time.sleep(5)
shot("13-hires-off")
alive("hires off")
expect_playing("hires off")
our_tracks("hires off")
toggle("高解析度 PCM 输出")
time.sleep(5)
alive("hires on again")
expect_playing("hires on again")
our_tracks("hires on again")
shell("input swipe 540 700 540 1900 300")
shell("input swipe 540 700 540 1900 300")
time.sleep(2)
tap("^音声库$")
tap("^曲目$")
shot("14-tracks")
tap("^声优$")
shot("15-voices")
shell("cmd uimode night yes")
time.sleep(4)
shot("16-dark")
alive("dark mode")

log = adb("logcat", "-d").decode(errors="replace")
open("shots/logcat.txt", "w").write(log)
crashes = [l for l in log.splitlines() if "FATAL EXCEPTION" in l or "ANR in " + PKG in l]
failures += crashes
errors = [l for l in log.splitlines() if re.search(r"ExoPlayerImpl|AudioSink|AndroidRuntime", l) and " E " in l]
open("shots/result.txt", "w").write("\n".join(["FAILURES:", *failures, "", "ERRORS:", *errors[:100]]))
print(open("shots/result.txt").read())
raise SystemExit(1 if failures else 0)
