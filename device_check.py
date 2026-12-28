import subprocess as sp, time, traceback, re, hashlib, pathlib, os
import uiautomator2 as u
import sys
from PIL import Image
mode=sys.argv[1]
from imageio_ffmpeg import get_ffmpeg_exe
from xml.etree import ElementTree as ET

out = pathlib.Path("evidence")
package = "com.framevideoeditor"
def run(*args):
    return sp.check_output(args, text=True).strip()
def adb(*args):
    return run("adb", *args)

ff = get_ffmpeg_exe()
run(ff,"-loglevel","error","-f","lavfi","-i","testsrc2=size=640x360:rate=24","-f","lavfi","-i","sine=frequency=440:sample_rate=44100","-af","volume='if(lt(mod(t,1),0.5),7,0.03)':eval=frame","-t","3","-c:v","libx264","-pix_fmt","yuv420p","-c:a","aac","sample.mp4")
print(adb("install","-r","PulseSplice.apk"), flush=True)
installed = adb("shell","pm","path",package).split("package:")[1].strip()
assert adb("shell","sha256sum",installed).split()[0] == hashlib.sha256(open("PulseSplice.apk","rb").read()).hexdigest()

adb("push","sample.mp4","/sdcard/Movies/sample.mp4")
adb("shell","am","broadcast","-a","android.intent.action.MEDIA_SCANNER_SCAN_FILE","-d","file:///sdcard/Movies/sample.mp4")
d = u.connect()
d.set_orientation("natural")
d.settings["wait_timeout"] = 5
adb("shell","wm","size","720x1500")
adb("shell","wm","density","240")
time.sleep(2)

def snap(name):
    time.sleep(.8)
    (out/(name+".png")).write_bytes(sp.check_output(["adb","exec-out","screencap","-p"]))
    xml=d.dump_hierarchy()
    (out/(name+".xml")).write_text(xml)
    print(name, [n.get("text") or n.get("content-desc") for n in ET.fromstring(xml).iter("node") if n.get("text") or n.get("content-desc")],flush=True)

def find(label):
    return d.xpath('//*[@text="'+label+'" or @content-desc="'+label+'"]')
def tap(label, timeout=5):
    find(label).click(timeout=timeout)
    time.sleep(.6)
def back():
    if find("All editing tools").exists:
        tap("All editing tools")

def attempt(name, fn):
    try:
        fn()
    except Exception:
        traceback.print_exc()
        snap(name+"-error")
        if find("Cancel").exists:
            tap("Cancel")
    back()

def adjust():
    tap("Adjust")
    tap("Cancel")
    tap("Adjust")
    snap("declined")
    tap("Watch Ad and Unlock")
    assert find("Brightness").wait(timeout=35)
    sliders=d(className="android.widget.SeekBar")
    if sliders.count:
        sliders[sliders.count-1].click(offset=(.74,.5))
    snap("adjust")

def effects():
    tap("Effects")
    tap("Cancel")
    tap("Effects")
    snap("effects-declined")
    tap("Watch Ad and Unlock")
    assert find("All effects").wait(timeout=45)
    snap("effects")
    for name in ["Vignette","Glow","Gaussian Blur","Blur"]:
        if find(name).exists:
            tap(name)
            snap("effect-applied")
            break

def keys():
    tap("Keyframes")
    tap("Add keyframe")
    snap("keyframes")
    assert find("Remove keyframe").exists

def edit():
    tap("Edit")
    tap("Trim")
    snap("trim")
    row=find("Set start").get().bounds
    y=row[1]-83
    d.swipe(475,y,397,y,.55)
    time.sleep(1)
    snap("seek")
    tap("Set start")
    snap("trimmed")
    d.swipe(475,y,385,y,.55)
    time.sleep(1)
    tap("Split")
    snap("split")
    back()
    snap("after-split")
    assert find("2 clips").exists
    assert not find("0:00 / 0:00").exists
    with Image.open(out/"after-split.png") as img:
        assert max(hi-lo for lo,hi in img.convert("RGB").crop((260,215,460,680)).getextrema()) > 45

def export():
    tap("Export")
    tap(mode)
    snap("export")
    print("selected",mode,find(mode).get().attrib,flush=True)
    target = mode
    if mode == "4K" and d(textContains="cannot encode").exists(timeout=2):
        assert d(textContains="3840 × 2160").exists
        tap("Watch ad & export")
        assert not find("Watch Ad and Export").exists
        assert not find("Video ready").exists
        assert "PulseSplice_" not in adb("shell","find","/sdcard/Movies","-type","f")
        snap("unsupported")
        print("4K blocked before ad and publication", flush=True)
        tap("1080p")
        assert not d(textContains="cannot encode").exists
        target="1080p"
    tap("Watch ad & export")
    tap("Cancel")
    tap("Watch ad & export")
    snap("export-declined")
    if find("Watch Ad and Export").wait(timeout=3): tap("Watch Ad and Export")
    for _ in range(150):
        if find("Video ready").exists:
            break
        if find("Try again").exists or find("Watch ad & export").exists:
            snap("export-error")
            raise RuntimeError("Export returned to settings")
        time.sleep(2)
    assert find("Video ready").exists
    snap("result")
    files=adb("shell","find","/sdcard/Movies","-type","f").splitlines()
    print(files,flush=True)
    path=next(p for p in files if p.endswith(".mp4") and not p.endswith("sample.mp4"))
    adb("pull",path,"exported.mp4")
    sp.run([ff,"-v","error","-xerror","-i","exported.mp4","-map","0:v","-map","0:a","-f","null","-"],check=True)
    probe = sp.run([ff, "-hide_banner", "-i", "exported.mp4"], capture_output=True,text=True).stderr
    print("Decoded audio + video",probe,flush=True)
    (out/"probe.txt").write_text(probe)
    expected = "3840x2160" if target=="4K" else "1920x1080"
    assert any(expected in line and "Video:" in line for line in probe.splitlines()), probe
    if find("Done").exists:
        tap("Done")
    media=adb("shell","content","query","--uri","content://media/external/video/media","--projection","_id:_display_name")
    print(media)
    video_id=re.search(r"_id=(\d+), _display_name=PulseSplice",media).group(1)
    adb("shell","am","start","-a","android.intent.action.VIEW","-d","content://media/external/video/media/"+video_id,"-t","video/mp4","-f","1")
    time.sleep(2)
    snap("playback")

try:
    d.press("home")
    d.swipe(.5,.9,.5,.12,.3)
    time.sleep(1)
    snap("launcher")
    print(adb("shell","am","start","-W","-n",package+"/.MainActivity"))
    if not find("New project").wait(timeout=15):
        adb("shell","am","force-stop",package)
        adb("shell","am","start","-W","-n",package+"/.MainActivity")
        find("New project").wait(timeout=30)
    snap("home")
    assert find("New project").exists
    tap("New project")
    time.sleep(2)
    snap("new")
    if not find("Import clips").exists and find("Add media").exists:
        tap("Add media")
    time.sleep(2)
    snap("picker")
    if mode in ("edit","1080p","4K"):
        tap("Browse device")
        time.sleep(2)
        snap("documents")
        if not d(textContains="sample").exists(timeout=3):
            tap("Show roots")
            snap("roots")
            if d(text="Videos").exists:
                d(text="Videos").click()
                time.sleep(1)
                if d(text="Movies").exists:
                    d(text="Movies").click()
                time.sleep(1)
            else:
                d.press("back")
        if d(textContains="sample").exists(timeout=5):
            d(textContains="sample").click()
            time.sleep(1)
            if d(textMatches="(?i)open|select").exists:
                d(textMatches="(?i)open|select").click()
        if not find("Add (1)").wait(timeout=6):
            d.press("back")
            if not find("Stock").exists:
                tap("Add media")
            tap("Stock")
            tap("Media preview")
    else:
        tap("Stock")
        tap("Media preview")
    tap("Add (1)")
    time.sleep(8)
    assert find("0:00 / 0:03").wait(timeout=60), "Source metadata did not load"
    snap("timeline")
    tap("Zoom timeline in")
    snap("zoom")
    tap("Zoom timeline out")
    time.sleep(1)
    back()
    adb("shell","svc","wifi","disable")
    adb("shell","svc","data","disable")
    adb("shell","cmd","connectivity","airplane-mode","enable")
    if mode in ("1080p","4K"):
        export()
    elif mode=="edit":
        edit()
        keys()
        back()
        adjust()
        back()
        export()
    else:
        effects()
        assert find("Add keyframe").wait(timeout=10) or find("Remove keyframe").exists
        time.sleep(3)
        snap("effect-settled")
        assert d.app_current()["package"] == package
except Exception:
    snap("failure")
    raise
finally:
    (out/"logcat.txt").write_text(adb("logcat","-d","EffectsGallery:V","AndroidRuntime:E","LightCutAds:V","Ads:V","ActivityTaskManager:I","*:S"))
