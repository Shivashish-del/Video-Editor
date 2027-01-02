"""Black-box release regression tests. Only run on a fresh disposable emulator."""
import hashlib
import pathlib
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

import uiautomator2 as ui
from imageio_ffmpeg import get_ffmpeg_exe

mode = sys.argv[1]
package = 'com.framevideoeditor'
out = pathlib.Path(sys.argv[2] if len(sys.argv)>2 else 'evidence')
ff = get_ffmpeg_exe()
sample = '/sdcard/Movies/sample.mp4'


def adb(*args):
    return subprocess.check_output(['adb', *args], text=True, timeout=50).strip()


def install(name):
    print(adb('install', '-r', name))
    installed = adb('shell', 'pm', 'path', package).split('package:')[1].strip()
    digest = adb('shell', 'sha256sum', installed).split()[0]
    assert digest == hashlib.sha256(pathlib.Path(name).read_bytes()).hexdigest()
    print('Installed', digest)


def snap(name):
    time.sleep(.8)
    (out / (name+'.png')).write_bytes(subprocess.check_output(['adb','exec-out','screencap','-p'], timeout=20))
    xml = d.dump_hierarchy()
    (out / (name+'.xml')).write_text(xml)
    print(name, [n.get('text') or n.get('content-desc') for n in ET.fromstring(xml).iter('node')
                 if n.get('text') or n.get('content-desc')][:45])


def find(label):
    return d.xpath('//*[@text="'+label+'" or @content-desc="'+label+'"]')


def tap(label, timeout=9):
    find(label).click(timeout=timeout)
    time.sleep(.6)


def back():
    if find('All editing tools').exists:
        tap('All editing tools')


def memory(label):
    info = adb('shell','dumpsys','meminfo',package)
    (out / (label+'.txt')).write_text(info)
    print(label, [l for l in info.splitlines() if 'TOTAL' in l][:2])


def launch():
    adb('shell','am','start','-W','-n',package+'/.MainActivity')
    assert find('New project').wait(timeout=30)


def stock(name):
    tap('Stock')
    tap(name)
    tap('Add (1)')


def prepare_media():
    if mode in ('portrait','subtitles'):
        if mode=='subtitles':
            subprocess.run(['espeak-ng','-v','en-us','-s','130','-w','words.wav','one two three four five'],check=True)
            sound=['-i','words.wav','-af','apad']
        else:
            sound=['-f','lavfi','-i','sine=frequency=440:sample_rate=44100']
        subprocess.run([ff,'-loglevel','error','-f','lavfi','-i','color=c=black:size=1080x1906:rate=24',
                        *sound,'-t','3','-c:v','libx264','-preset','ultrafast','-pix_fmt','yuv420p',
                        '-ar','44100','-ac','2','-c:a','aac','sample.mp4'],check=True)
        adb('push','sample.mp4',sample)
        adb('shell','am','broadcast','-a','android.intent.action.MEDIA_SCANNER_SCAN_FILE','-d','file://'+sample)
        return
    size = '3840x2160' if mode=='uhd' else '640x360'
    subprocess.run([ff,'-loglevel','error','-f','lavfi','-i',f'testsrc2=size={size}:rate=24',
                    '-f','lavfi','-i','sine=frequency=440:sample_rate=44100','-t','3',
                    '-c:v','libx264','-preset','veryfast','-pix_fmt','yuv420p','-c:a','aac','short.mp4'],check=True)
    if mode=='long':
        subprocess.run([ff,'-loglevel','error','-stream_loop','-1','-i','short.mp4','-t','1800',
                        '-c','copy','sample.mp4'],check=True)
    else:
        pathlib.Path('short.mp4').rename('sample.mp4')
    adb('push','sample.mp4',sample)
    adb('shell','am','broadcast','-a','android.intent.action.MEDIA_SCANNER_SCAN_FILE','-d','file://'+sample)


def browse():
    tap('Browse device')
    if not d(textContains='sample').exists(timeout=6):
        tap('Show roots')
        d(textStartsWith='sdk_gphone').click(timeout=8)
        time.sleep(1)
        if find('Movies').wait(timeout=3):
            tap('Movies')
    d(textContains='sample').click(timeout=10)
    time.sleep(1)
    if d(textMatches='(?i)open|select').exists:
        d(textMatches='(?i)open|select').click()
    tap('Add (1)')


def reopen():
    time.sleep(3)
    adb('shell','am','force-stop',package)
    launch()
    snap('reopened-home')
    find('New project').all()[-1].click()
    assert find('Export').wait(timeout=20)
    time.sleep(4)
    snap('restored')


def key():
    tap('Keyframes')
    tap('Add keyframe')
    assert find('Remove keyframe').wait(timeout=5)
    snap('key')
    back()


def exports(count):
    def videos():
        return set(adb('shell', 'find /sdcard/Movies/PulseSplice -type f 2>/dev/null || true').splitlines())
    seen = videos()
    for i in range(1,count+1):
        tap('Export')
        tap('4K' if mode=='export4k' else '1080p' if mode in ('scopes','layers1080','portrait') else '360p')
        if mode=='export4k':
            snap('4k')
            if d(textContains='cannot encode').exists and find('HEVC').exists:
                tap('HEVC')
                snap('hevc')
            assert not d(textContains='cannot encode').exists, '4K encoder unavailable'
        if mode=='portrait':
            snap('requested')
            resolution=d(textStartsWith='Resolution · ').get_text(timeout=4)
            assert '1080 × 19' in resolution or '1080 × 18' in resolution
        tap('Watch ad & export')
        tap('Watch Ad and Export')
        started = time.monotonic()
        ready = False
        while time.monotonic()-started < (750 if mode.startswith(('nav','perf')) else 100):
            if find('Video ready').exists:
                ready = True
                break
            if not adb('shell','pidof',package):
                raise AssertionError('process lost')
            if d(textStartsWith='Export failed').exists:
                break
            if time.monotonic()-started > 12 and videos()-seen and find('Export').exists:
                break
            time.sleep(1)
        files = videos()
        print('EXPORT',i, 'ready',ready,'new files',files-seen,'seconds',round(time.monotonic()-started,1))
        new = files - seen
        assert len(new)==1, files
        seen = files
        adb('pull',new.pop(),'check.mp4')
        subprocess.run([ff,'-v','error','-xerror','-i','check.mp4','-map','0:v','-map','0:a','-f','null','-'],check=True)
        if mode=='export4k':
            streams = subprocess.run([ff,'-i','check.mp4'],capture_output=True,text=True).stderr
            assert '3840x2160' in streams or '2160x3840' in streams, streams
        if mode in ('scopes','layers1080'):
            streams = subprocess.run([ff,'-i','check.mp4'],capture_output=True,text=True).stderr
            assert '1920x1080' in streams or '1080x1920' in streams, streams
        if mode=='portrait':
            streams=subprocess.run([ff,'-i','check.mp4'],capture_output=True,text=True).stderr
            print('STREAM', [l for l in streams.splitlines() if 'Video:' in l])
            w,h=resolution.split(' · ')[1].split(' × ')
            assert w+'x'+h in streams or h+'x'+w in streams
        print('DECODED', i)
        assert ready, 'Video decoded but completion confirmation missing'
        assert find('Share video').wait(timeout=5)
        snap('confirmed-'+str(i))
        tap('Done')
        memory('export-'+str(i))
    snap('finished')


def graph_tests():
    tap('Keyframes')
    assert find('Video keyframes').wait(timeout=10)
    snap('opacity')
    tap('Add current keyframe')
    assert find('Remove keyframe').wait(timeout=6)
    tap('Remove keyframe')
    tap('Add keyframe')
    tap('Edit keyframe')
    tap('Ease in/out')
    tap('Save keyframe')
    tap('Speed')
    assert find('Speed keyframes').wait(timeout=5)
    tap('Add current keyframe')
    assert find('Remove keyframe').wait(timeout=5)
    snap('speed')
    tap('All properties')
    snap('picker')
    tap('Close')
    tap('Mask')
    tap('Oval')
    assert find('Mask keyframes').wait(timeout=6)
    tap('Add current keyframe')
    assert find('Remove keyframe').wait(timeout=5)
    snap('mask')
    back()
    reopen()
    tap('Keyframes')
    assert find('Remove keyframe').wait(timeout=5)
    tap('Speed')
    assert find('Remove keyframe').wait(timeout=5)
    tap('Mask')
    tap('Mask size')
    assert find('Remove keyframe').wait(timeout=5)
    snap('saved-mask')


def effect_graph_tests():
    tap('Keyframes')
    tap('Effects')
    tap('Watch Ad and Unlock')
    assert find('Effects keyframes').wait(timeout=50)
    tap('Glow')
    tap('Add current keyframe')
    assert find('Remove keyframe').wait(timeout=6)
    snap('glow')
    tap('Adjust')
    tap('Watch Ad and Unlock')
    assert find('Adjust keyframes').wait(timeout=50)
    tap('Add keyframe')
    assert find('Remove current keyframe').wait(timeout=5)
    snap('adjust')
    back()
    tap('+ Add video overlay')
    stock('Afterglow')
    assert find('Remove video overlay').wait(timeout=40)
    tap('Keyframes')
    assert find('Overlay keyframes').wait(timeout=8)
    tap('Add current keyframe')
    assert find('Remove keyframe').wait(timeout=8)
    snap('overlay-graph')
    back()
    exports(1)


def property_test():
    tap('Keyframes')
    names = {
        'transform': ['Scale','X tilt','Y tilt','Z rotation','Mirror','X position','Y position','Z depth','Clip volume'],
        'mask': ['Mask X','Mask Y','Mask size','Mask angle','Mask feather'],
        'adjust': ['Brightness','Contrast','Saturation','Exposure','Warmth','Highlights','Shadow lift','Tint','Vibrance','Midtones','Whites','Blacks'],
    }[mode]
    for i, name in enumerate(names):
        tap('All properties')
        d(className='android.widget.EditText').set_text(name)
        time.sleep(.6)
        # Match the button below the search input, not the text field itself.
        rows = [item for item in find(name).all() if item.attrib.get('class') != 'android.widget.EditText']
        assert rows, name
        # Mirror also exists in Effects. Select the first match under Video.
        rows[-2 if name=='Mirror' else -1].click()
        time.sleep(.6)
        if mode=='mask' and i==0:
            tap('Oval')
        if mode=='adjust' and i==0:
            tap('Watch Ad and Unlock')
        tap('Add current keyframe',25)
        assert find('Remove keyframe').wait(timeout=5), name
        assert find(name).exists, name
        print('KEYED',name)
        if i==0 or i==len(names)-1: snap(mode+str(i))
    back()
    exports(1)


def animated_test():
    tap('Keyframes')
    if mode=='ramp':
        tap('Speed')
    tap('Add current keyframe')
    tap('Edit keyframe')
    tap('Custom')
    def coords():
        return d(textStartsWith='A  ').get_text(timeout=4)
    before=coords()
    l,t,r,b=find('Custom easing graph').get().bounds
    d.swipe(int(l+.35*(r-l)),int(t+.84*(b-t)),int(l+.18*(r-l)),int(t+.52*(b-t)),duration=.6)
    time.sleep(.5)
    after=coords()
    print('DRAG',before,after)
    assert after != before
    tap('Save preset')
    d(className='android.widget.EditText').set_text('Glide')
    tap('Save')
    tap('Reset')
    assert coords()==before
    tap('Glide')
    assert coords()==after
    snap('curve')
    tap('Save keyframe')
    d(className='android.widget.SeekBar')[0].click(offset=(.65,.5))
    time.sleep(1)
    tap('Add current keyframe')
    tap('Edit keyframe')
    fields=d(className='android.widget.EditText')
    assert fields.count==2
    fields[0].set_text('1500')
    fields[1].set_text('2' if mode=='ramp' else '0')
    time.sleep(.6)
    tap('Save keyframe')
    tap('Previous')
    tap('Edit keyframe')
    tap('Custom')
    assert coords()==after
    assert find('Glide').exists
    tap('Save keyframe')
    assert find('1.0×' if mode=='ramp' else '100%').wait(timeout=5)
    tap('Next')
    assert find('2.0×' if mode=='ramp' else '0%').wait(timeout=5)
    snap('edited')
    back()
    exports(1)
    probe=subprocess.run([ff,'-i','check.mp4'],capture_output=True,text=True).stderr
    duration=re.search(r'Duration: 00:00:([0-9.]+)',probe)
    assert duration,probe
    seconds=float(duration[1])
    print('DURATION',seconds)
    if mode=='ramp':
        assert 1.6<seconds<2.15,seconds
    else:
        def brightness(t):
            data=subprocess.check_output([ff,'-v','error','-ss',str(t),'-i','check.mp4','-frames:v','1','-pix_fmt','gray','-f','rawvideo','-'])
            return sum(data)/len(data)
        levels=[brightness(t) for t in (.04,.75,2.1)]
        print('LEVELS',levels)
        assert levels[0]>levels[1]>levels[2] and levels[0]>40 and levels[2]<5,levels


def scopes():
    tap('Adjust')
    tap('Watch Ad and Unlock')
    assert find('Brightness').wait(timeout=50)
    sliders=d(className='android.widget.SeekBar')
    sliders[sliders.count-1].click(offset=(.92,.5))
    time.sleep(2)
    snap('adjust-alone')
    tap('Reset selected')
    time.sleep(1)
    tap('Scopes')
    assert d(textStartsWith='Near black').wait(timeout=18)
    time.sleep(3)
    snap('waveform')
    def stats():
        return d(textStartsWith='Near black').get_text()
    before=stats()
    sliders=d(className='android.widget.SeekBar')
    sliders[sliders.count-1].click(offset=(.92,.5))
    for _ in range(24):
        time.sleep(.5)
        if stats()!=before: break
    snap('brighter')
    print('BRIGHTNESS',before,stats())
    changed=stats()!=before
    tap('Reset selected')
    tap('Expand scopes')
    tap('Freeze scope')
    snap('expanded')
    d(className='android.widget.SeekBar')[0].click(offset=(.85,.5))
    assert not find('Trace intensity 100%').exists
    name='Waveform'
    for choice in ['RGB Parade','Histogram','Vectorscope','Waveform']:
        tap(name)
        tap(choice)
        assert find('Vectorscope, Rec.709 chroma' if choice=='Vectorscope' else choice+', 0 to 100 IRE').wait(timeout=5)
        snap(choice.replace(' ','-'))
        name=choice
    tap('Resume scope')
    tap('Done')
    tap('Scopes')
    back()
    exports(1)
    assert changed


def curve_test():
    tap('Adjust')
    tap('Watch Ad and Unlock')
    tap('Curves',50)
    def position(channel,x,y):
        l,t,r,b=find(channel+' tone curve').get().bounds
        return int(l+x*(r-l)),int(t+y*(b-t))
    d.click(*position('Master',.5,.5))
    time.sleep(.6)
    before=d.xpath('//*[starts-with(@text,"Input  ")]').get(timeout=12).text
    d.swipe(*position('Master',.5,.5),*position('Master',.48,.31),duration=.6)
    time.sleep(.8)
    after=d.xpath('//*[starts-with(@text,"Input  ")]').get(timeout=12).text
    print('CURVE',before,after)
    assert before != after
    snap('curve')
    if not find('Delete point').exists:
        d.swipe(.45,.68,.45,.52,duration=.55)
        time.sleep(1)
    tap('Delete point')
    tap('S-curve')
    tap('Reset curve')
    tap('Green')
    tap('S-curve')
    tap('Reset curve')
    tap('Blue')
    tap('S-curve')
    tap('Reset curve')
    tap('Red')
    # Raise the red black point to full output. Exported pixels must be red-dominant.
    d.swipe(*position('Red',.04,.91),*position('Red',.05,.03),duration=.8)
    time.sleep(2)
    snap('red')
    assert find('Input  0      Output  255').wait(timeout=15)
    tap('Compare')
    snap('compare')
    tap('Show edits')
    back()
    reopen()
    tap('Adjust')
    if find('Watch Ad and Unlock').wait(timeout=3):
        tap('Watch Ad and Unlock')
    tap('Curves',50)
    tap('Red')
    snap('restored-red')
    d.click(*position('Red',.04,.08))
    assert find('Input  0      Output  255').wait(timeout=20)
    back()
    exports(1)
    data=subprocess.check_output([ff,'-v','error','-ss','1','-i','check.mp4','-frames:v','1','-pix_fmt','rgb24','-f','rawvideo','-'])
    avg=[sum(data[i::3])/(len(data)//3) for i in range(3)]
    print('RGB',avg)
    assert avg[0]>235 and min(avg[1:])<200,avg


def audio_test():
    import array, cmath
    for name, freq in [('low.wav',440),('high.wav',880)]:
        subprocess.run([ff,'-y','-v','error','-f','lavfi','-i',f'sine=frequency={freq}:duration=2',name],check=True)
        path='/sdcard/Download/'+name
        adb('push',name,path)
        adb('shell','am','broadcast','-a','android.intent.action.MEDIA_SCANNER_SCAN_FILE','-d','file://'+path)
    time.sleep(2)
    for _ in range(5):
        if find('Audio').exists: break
        d.swipe(.9,.95,.2,.95,.4)
    tap('Audio')
    for i,name in enumerate(['low.wav','high.wav'],1):
        tap('Add audio')
        if not d(textContains=name).exists(timeout=5):
            tap('Show roots')
            tap('Downloads')
        d(textContains=name).click(timeout=10)
        time.sleep(2)
        if find('Open').exists: tap('Open')
        snap('import'+str(i))
        assert d(textContains=f'A{i} · '+name).exists(timeout=10)
    tap('Mute')
    assert find('Unmute').wait(timeout=5)
    tap('Unmute')
    tap('Trim')
    snap('trim')
    tap('Fades')
    snap('fades')
    back()
    snap('lanes')
    b=d(descriptionStartsWith='Move A2').info['bounds']
    x=(b['left']+b['right'])//2+20
    y=(b['top']+b['bottom'])//2
    d.swipe(x,y,x+70,y,.65)
    time.sleep(1)
    snap('moved')
    back()
    reopen()
    for i,name in enumerate(['low.wav','high.wav'],1):
        assert d(descriptionStartsWith=f'Move A{i} · '+name).exists(timeout=6)
    exports(1)
    samples=array.array('h',subprocess.check_output([ff,'-v','error','-i','check.mp4','-ac','1','-ar','16000','-f','s16le','-']))
    def power(start,f):
        data=samples[int(start*16000):int(start*16000)+3200]
        assert len(data)==3200
        return round(abs(sum(v*cmath.exp(-2j*cmath.pi*f*i/16000) for i,v in enumerate(data)))/len(data))
    levels=[[power(t,f) for f in [440,880]] for t in [.2,1.55,2.4]]
    print('TONE LEVELS',levels)
    (a,b),(c,e),(g,h)=levels
    assert min(a,c,e,h)>50 and b<e*.15 and g<c*.15,levels

def segment_check():
    def seek(x):
        d.click(x,885)
        time.sleep(1)
    def rows(name):
        return sorted([e.bounds for e in find(name).all() if e.bounds[1]>730])
    def drag(name):
        start=rows(name)[0]
        x,y=start[0]+25,(start[1]+start[3])//2
        d.swipe(x,y,x+85,y,.55)
        time.sleep(1)
        print('DRAG',name,start,rows(name))
        assert rows(name)[0][0]>start[0]+30
    tap('+ Add video overlay')
    stock('Afterglow')
    assert find('Remove video overlay').wait(timeout=40)
    back()
    tap('+ Add text')
    d(className='android.widget.EditText').set_text('Spring')
    time.sleep(1)
    if not find('Apply').exists: d.press('back')
    tap('Apply')
    back()
    snap('new-layers')
    seek(435)
    assert d(textContains='0:01 / 0:03').exists
    tap('V1 · Overlay')
    tap('Split overlay')
    back()
    snap('overlay-split')
    assert rows('V2 · Overlay')
    a=rows('Spring')[0]
    d.click(a[0]+16,a[1]+12)
    tap('Split text')
    back()
    snap('text-split')
    assert len(rows('Spring'))==2
    drag('Spring')
    tap('V2 · Overlay')
    tap('Remove video overlay')
    back()
    drag('V1 · Overlay')
    snap('retimed')
    reopen()
    assert len(rows('Spring'))==2 and rows('Spring')[0][0]>115
    assert rows('V1 · Overlay')[0][0]>45
    assert find('1 clips').exists
    exports(1)

def track_test():
    tap('Add to timeline')
    tap('Video clips')
    stock('Afterglow')
    assert find('2 clips').wait(timeout=20)
    time.sleep(2)
    def cards():
        return sorted([e.bounds for e in find('Clip thumbnail').all()])
    snap('two')
    before=cards()
    join=find('Join 1 to 2, Cut').get().bounds[0]
    assert len(before)==2, before
    def center(b):
        l,t,r,b=b
        return ((l+r)//2,(t+b)//2)
    x,y=center(before[1])
    d.click(x,y)
    assert find('Extract audio').wait(timeout=10)
    time.sleep(2)
    snap('selected')
    print('CARD LOCATION',before,cards())
    assert before[0][0]==cards()[0][0] and before[1][2]==cards()[1][2]
    assert join==find('Join 1 to 2, Cut').get().bounds[0]
    assert find('0:03 / 0:06').exists
    x,y=center(cards()[0])
    d.click(x,y)
    time.sleep(1)
    assert find('0:00 / 0:06').exists
    back()
    x,y=center(cards()[0])
    d.touch.down(x,y)
    time.sleep(1.2)
    for i in range(1,13):
        d.touch.move(x-i*17,y)
        time.sleep(.04)
    d.touch.up(x-204,y)
    time.sleep(1)
    snap('scrubbed')
    assert d(textMatches='0:0[3-6] / 0:06').exists
    assert cards()[0][0] < before[0][0]-140
    d.click(29,cards()[0][1]-50)
    time.sleep(1)
    assert find('0:00 / 0:06').exists
    x,y=center(cards()[0])
    tx,_=center(cards()[1])
    d.touch.down(x,y)
    time.sleep(4)
    assert not d(textStartsWith='Moving clip').exists
    time.sleep(1.4)
    assert d(textStartsWith='Moving clip').exists(timeout=3)
    for i in range(1,9):
        d.touch.move(x+(tx-x)*i//8,y)
        time.sleep(.08)
    snap('moving')
    d.touch.up(tx,y)
    time.sleep(1)
    snap('moved')
    assert find('0:03 / 0:06').exists
    d.click(*center(cards()[1]))
    tap('Extract audio')
    assert d(textContains='sample.mp4').exists(timeout=28)
    snap('moved-audio')
    assert d(textContains='Clip 2 · sample.mp4').exists

def extraction_test():
    tap('Audio')
    tap('Extract audio')
    assert d(textContains='Clip 1 · sample.mp4').exists(timeout=28)
    snap('extracted')
    back()
    reopen()
    assert d(descriptionStartsWith='Move A1').exists(timeout=10)
    exports(1)
    import array,cmath
    samples=array.array('h',subprocess.check_output([ff,'-v','error','-i','check.mp4','-ac','1','-ar','16000','-f','s16le','-']))
    data=samples[8000:16000]
    level=abs(sum(v*cmath.exp(-2j*cmath.pi*440*i/16000) for i,v in enumerate(data)))/len(data)
    print('EXTRACT LEVEL',level)
    assert 1100<level<2100,level

def exercise():
    if mode=='track7': return track_test()
    if mode=='extract7': return extraction_test()
    if mode in ('portrait','subtitles'):
        exports(2 if mode=='portrait' else 1)
        if mode=='subtitles':
            pixels=subprocess.check_output([ff,'-v','error','-i','check.mp4','-vf','fps=4,scale=320:-2','-pix_fmt','gray','-f','rawvideo','-'])
            print('Maximum caption luminance',max(pixels))
            assert max(pixels)>80
        return
    if mode=="segments": return segment_check()
    if mode=="audio": return audio_test()
    if mode=='curves':
        return curve_test()
    if mode=='scopes':
        return scopes()
    if mode=='export4k':
        return exports(2)
    if mode in ('ramp','fade'):
        return animated_test()
    if mode in ('transform','mask','adjust'):
        return property_test()
    if mode=='graphs':
        return graph_tests()
    if mode=='effects':
        return effect_graph_tests()
    if mode in ('upgrade','timeline'):
        key()
        tap('Edit')
        d.swipe(.91,.94,.21,.94,.4)
        for n in range(2,21 if mode=='timeline' else 3):
            tap('Duplicate')
            assert find(f'{n} clips').wait(timeout=4), n
        back()
        snap('duplicates')
        if mode=='upgrade':
            time.sleep(3)
            install('PulseSplice.apk')
        reopen()
        assert find(f'{n} clips').exists
        tap('Keyframes')
        if mode=='upgrade':
            # The old version defaults to Z rotation. The new version opens opacity.
            tap('Z rotation')
        assert find('Remove keyframe').wait(timeout=8)
        snap('restored-key')
    elif mode in ('layers','layers1080'):
        tap('+ Add video overlay')
        stock('Afterglow')
        assert find('Remove video overlay').wait(timeout=40)
        snap('overlay')
        back()
        tap('Effects')
        tap('Cancel')
        assert not find('All effects').exists
        tap('Effects')
        tap('Watch Ad and Unlock')
        assert find('All effects').wait(timeout=50)
        snap('effects')
        tap('Vignette',10)
        tap('Glow')
        snap('layers')
        back()
        exports(1)
    elif mode=='exports':
        exports(10)
    elif mode=='missing':
        key()
        time.sleep(3)
        adb('shell','am','force-stop',package)
        adb('shell','rm',sample)
        reopen()
        assert find('1 clips').exists
        assert find('Retry preview').wait(timeout=20)
        snap('missing-source')
    else:
        if find('Retry preview').exists:
            snap('initial-decode-error')
            tap('Retry preview')
            time.sleep(3)
        if not find('Pause').exists:
            tap('Play')
        time.sleep(1)
        snap('playing')
        assert not find('Retry preview').exists
        if find('Pause').exists:
            tap('Pause')
        if mode=='long':
            tap('Edit')
            tap('Trim')
            tap('Set start')
            snap('trimmed')
            back()
            key()
            reopen()
            assert d(textMatches='.*/ (29:5[0-9]|30:00)').exists
        else:
            exports(1)


def subtitle_check():
    tap('Add caption')
    if find('Cancel').exists: tap('Cancel')
    snap('languages')
    tap('Download & generate')
    for _ in range(180):
        if d(textStartsWith='Added ').exists: break
        if not adb('shell','pidof',package): raise AssertionError('Process lost')
        if find('Download & generate').exists or find('Generate subtitles').exists: break
        time.sleep(1)
    snap('transcribed')
    assert d(textStartsWith='Added ').exists
    assert d(textContains='one two three four five').exists, 'wrong words'
    tap('Generate subtitles')
    time.sleep(1)
    assert d(textStartsWith='Added ').exists(timeout=60)
    assert d(textContains='one two three four five').exists
    back()
    reopen()
    assert not find('Add caption').exists

def long_navigation(count):
    import json,io
    from PIL import Image
    # Synthetic fixtures in this job's fresh Google APIs emulator only.
    assert adb('shell','getprop','ro.kernel.qemu') == '1'
    time.sleep(3)
    adb('shell','am','force-stop',package)
    root='/data/user/0/'+package
    path=root+'/shared_prefs/projects.xml'
    xml=ET.fromstring(adb('shell','cat',path))
    item=next(x for x in xml if x.get('name','').startswith('edit:'))
    project=json.loads(item.text)
    length=57 if count==12 else 36
    durations=[length]*count
    if count==12: durations[-1]=55
    total=sum(durations)
    uris=[]
    for j,color in enumerate(('red','lime','blue')):
        seconds=durations[-1] if j==2 else length
        name=f'nav{j}.mp4'
        dest=root+'/files/'+name
        subprocess.run([ff,'-v','error','-f','lavfi','-i',f'color=c={color}:s=320x180:r=4',
            '-f','lavfi','-i',f'sine=frequency={440+220*j}:sample_rate=44100',
            '-vf',f"drawbox=x=0:y=0:w=iw:h=ih:color=yellow:t=fill:enable='gte(t,{seconds-.25})'",
            '-t',str(seconds),'-pix_fmt','yuv420p','-c:v','libx264','-g','8','-bf','0','-c:a','aac',name],check=True)
        adb('push',name,dest)
        adb('shell',f'chown $(stat -c %u {path}) {dest} && chmod 600 {dest} && restorecon {dest}')
        uris.append('file://'+dest)
    clips=[]
    for i,secs in enumerate(durations):
        clip=dict(project['clips'][0],uri=uris[2 if i==count-1 else 1 if i==8 else 0],startMs=0,endMs=secs*1000)
        if i==3 and count==12:
            clip['curves']={'Saturation':[{'time':0,'value':0},{'time':2000,'value':0},{'time':4000,'value':1}]}
        if i==8:
            clip['textLayers']=[dict(id='nine',text='NINE',startMs=0,endMs=4000)]
        clips.append(clip)
    project.update(clips=clips,selected=0,startMs=0,endMs=length*1000,
        audioTracks=[dict(uri=uris[0],id='tone',name='Test tone',start=8*length*1000,
        duration=length*1000,**{'from':0},until=length*1000,gain=.3)])
    item.text=json.dumps(project,separators=(',',':'))
    ET.ElementTree(xml).write('fixture.xml',encoding='utf-8',xml_declaration=True)
    adb('push','fixture.xml','/data/local/tmp/fixture.xml')
    adb('shell','cat /data/local/tmp/fixture.xml > '+path)
    launch()
    find('New project').all()[-1].click()
    label=f'{count} clips'
    assert find(label).wait(timeout=25)
    def stamp(t): return f'{t//60}:{t%60:02d}'
    def clock(t): return stamp(t)+' / '+stamp(total)
    assert find(clock(0)).wait(timeout=15)
    def pixel(image):
        return image.convert('RGB').resize((72,150)).getpixel((27,38))
    def expect(color,timeout=12):
        start=time.monotonic()
        while True:
            pic=Image.open(io.BytesIO(subprocess.check_output(['adb','exec-out','screencap','-p'])))
            r,g,b=pixel(pic)
            if {'gray':r>24 and max(r,g,b)-min(r,g,b)<10,'red':r>150 and g<90,'green':g>150 and r<90,'blue':b>150 and r<90,'yellow':r>150 and g>150 and b<80}[color]:
                return
            if time.monotonic()-start>timeout: raise AssertionError((color,r,g,b))
            time.sleep(.15)
    def measured(node,t,color):
        l,y,r,b=node.bounds
        start=time.monotonic()
        d.click((l+r)//2,(y+b)//2)
        assert d(text=clock(t)).wait(timeout=12),clock(t)
        print('METRIC',mode,stamp(t),'clock ms',round(1000*(time.monotonic()-start)))
        expect(color)
        print('METRIC',mode,stamp(t),color,'screenshot ms',round(1000*(time.monotonic()-start)))
    def jump(index):
        tap(label)
        assert find('Clips · '+str(count)).wait(timeout=7)
        for _ in range(12):
            time.sleep(.4)
            rows=[(int(n.get('text')[5:]),list(map(int,re.findall(r'\d+',n.get('bounds'))))) for n in
                ET.fromstring(d.dump_hierarchy()).iter('node') if re.fullmatch(r'Clip [0-9]+',n.get('text',''))]
            if any(i==index and box[3]-box[1]>14 for i,box in rows): break
            up=not rows or rows[0][0]<index
            d.swipe(370,900 if up else 730,370,730 if up else 900,.5)
        snap(f'list{index}')
        measured(find(f'Clip {index}').get(),(index-1)*length,'green' if index==9 else 'blue')
    time.sleep(3)
    snap('long-initial')
    expect('red')
    memory('loaded')
    jump(9)
    snap('nine')
    assert find('NINE').exists
    assert find('Timeline, clip audio and music waveforms').exists
    measured(find('Previous clip').get(),7*length,'red')
    measured(find('Next clip').get(),8*length,'green')
    measured(find('Jump to start').get(),0,'red')
    if count==12: jump(12)
    measured(find('Jump to end').get(),total,'yellow')
    snap('final')
    tap('Go to time')
    d(className='android.widget.EditText').set_text('0:16.250')
    d.press('back') if d(focused=True,className='android.widget.EditText').exists and 'mInputShown=true' in adb('shell','dumpsys','input_method') else None
    tap('Go')
    assert find('0:16.250').wait(timeout=8)
    expect('red')
    tap('Fit entire project')
    snap('fit')
    assert find('0:16.250').exists
    tap('Zoom timeline in')
    tap('Zoom timeline out')
    assert find('0:16.250').exists
    wave=d(description='Timeline, clip audio and music waveforms')
    wave.pinch_out(percent=75,steps=16)
    time.sleep(1)
    snap('pinch')
    assert find('0:16.250').exists
    assert d(description='Zoom timeline out').info['enabled']
    l,t,r,b=find('Project overview').get().bounds
    y=(t+b)//2
    x=(l+r)//2
    trace=[l+3,r-3,l+8,r-4,l+5,r-10,x+9]
    expected=int(total*(trace[-1]-l)/(r-l))
    adb('shell','dumpsys','gfxinfo',package,'reset')
    d.touch.down(x,y)
    for target in trace:
        for n in range(1,7): d.touch.move(x+(target-x)*n//6,y)
        x=target
    start=time.monotonic()
    d.touch.up(x,y)
    time.sleep(.15)
    assert any(d(text=clock(expected+i)).exists(timeout=1) for i in [0,-1,1])
    expect('red')
    print('METRIC',mode,'reversal settle upper bound ms',round(1000*(time.monotonic()-start)))
    snap('reversal')
    info=adb('shell','dumpsys','gfxinfo',package)
    (out/'gfx.txt').write_text(info)
    print('METRIC',mode,'gfx', [s.strip() for s in info.splitlines() if 'frames rendered' in s or 'Janky frames:' in s or 'percentile:' in s][:6])
    memory('reversal')
    measured(find('Jump to end').get(),total,'yellow')
    measured(find('Jump to start').get(),0,'red')
    tap('Next clip')
    assert find(clock(length)).exists
    tap('Previous clip')
    assert find(clock(0)).exists
    assert find(label).exists
    preview_failure=None
    try:
        if count==12:
            # Sample the video surface during a separate scrub (after gfxinfo).
            from concurrent.futures import ThreadPoolExecutor
            def observe():
                pixels=[]
                for _ in range(14):
                    data=subprocess.check_output(['adb','exec-out','screencap','-p'])
                    pixels.append(pixel(Image.open(io.BytesIO(data))))
                return pixels
            with ThreadPoolExecutor(1) as pool:
                frames=pool.submit(observe)
                d.touch.down(l+5,y)
                for target in [r-5,l+10,r-25,l+55,r-65,l+2]:
                    d.touch.move(target,y)
                    time.sleep(.27)
                d.touch.up(l+2,y)
                pixels=frames.result()
                print('METRIC preview samples',pixels,'dark',sum(max(px)<25 for px in pixels))
            expect('red')
            # Cross a cut from a plain clip into one with a separate URI, audio and text.
            def seek_to(time_string):
                tap('Go to time')
                d(className='android.widget.EditText').set_text(time_string)
                if 'mInputShown=true' in adb('shell','dumpsys','input_method'): d.press('back')
                tap('Go')
            seek_to('7:34.000')
            expect('red')
            tap('Play')
            assert d(text='NINE').wait(timeout=15)
            expect('green')
            tap('Pause')
            snap('played-cut')
            seek_to('2:51.000')
            expect('gray')
            snap('saturation-zero')
            seek_to('2:56.000')
            expect('red')
            snap('saturation-one')
            measured(find('Next clip').get(),228,'red')
            for iteration in range(3):
                measured(find('Previous clip').get(),171,'gray')
                measured(find('Next clip').get(),228,'red')
            print('PASS repeated effect boundaries')
    except Exception as e:
        snap("preview-mismatch")
        preview_failure=e
        print("Preview check failed",e)
    if not preview_failure: print('PASS navigation',mode)
    if count>=12:
        exports(1)
        info=subprocess.run([ff,'-i','check.mp4'],capture_output=True,text=True).stderr
        print('METRIC', [l for l in info.splitlines() if 'Duration:' in l])
        def sample_at(seconds):
            return list(subprocess.check_output([ff,'-v','error','-ss',str(seconds),'-i','check.mp4',
                '-frames:v','1','-vf','crop=16:16:40:40,scale=1:1,format=rgb24','-f','rawvideo','-']))
        tail=subprocess.check_output([ff,'-v','error','-sseof','-2','-i','check.mp4',
            '-vf','crop=16:16:40:40,scale=1:1,format=rgb24','-fps_mode','passthrough','-f','rawvideo','-'])
        colors=[sample_at(at) for at in (1,length*8+1,total-3)]+[list(tail[-3:])]
        print('METRIC decoded RGB',colors)
        assert colors[0][0]>160 and colors[1][1]>160 and colors[2][2]>160 and min(colors[3][:2])>160
        if count==12:
            def white_count(seconds):
                pixels=subprocess.check_output([ff,'-v','error','-ss',str(seconds),'-i','check.mp4',
                    '-frames:v','1','-pix_fmt','rgb24','-f','rawvideo','-'])
                return sum(min(rgb)>180 for rgb in zip(pixels[::3],pixels[1::3],pixels[2::3]))
            visible=white_count(length*8+1)
            after=white_count(length*8+5)
            print('METRIC text layer white pixels at +1s, +5s',visible,after)
            gray=sample_at(length*3+1)
            assert gray[0]>24 and max(gray)-min(gray)<10,gray
            assert sample_at(length*3+5)[0]>160
            print('METRIC animated saturation',gray,sample_at(length*3+5))
            assert visible>10 and after==0
        import array,cmath
        samples=array.array('h',subprocess.check_output([ff,'-v','error','-ss',str(length*8+2),'-i','check.mp4',
            '-t','1','-ac','1','-ar','16000','-f','s16le','-']))
        levels=[round(abs(sum(v*cmath.exp(-2j*cmath.pi*hz*i/16000) for i,v in enumerate(samples)))/len(samples))
            for hz in (440,660)]
        print('METRIC decoded audio A1 and original',levels)
        assert min(levels)>80
        if count==12: assert '00:11:22' in info or '00:11:21.9' in info
        if count==50: assert '00:30:00' in info or '00:29:59.9' in info
        if count==100: assert '01:00:00' in info or '00:59:59.9' in info
    if preview_failure: raise preview_failure


def reorder_checks(count):
    import json,io
    from PIL import Image
    assert adb('shell','getprop','ro.kernel.qemu') == '1'
    time.sleep(2)
    adb('shell','am','force-stop',package)
    root='/data/user/0/'+package
    path=root+'/shared_prefs/projects.xml'
    def read():
        return ET.fromstring(adb('shell','cat',path))
    xml=read()
    def saved(xml):
        return next(x for x in xml if x.get('name','').startswith('edit:'))
    item=saved(xml)
    project=json.loads(item.text)
    uris=[]
    for j,color in enumerate(('red','lime','blue')):
        name=f'clip{j}.mp4'
        dest=root+'/files/'+name
        subprocess.run([ff,'-v','error','-f','lavfi','-i',f'color=c={color}:s=320x180:r=10',
            '-f','lavfi','-i',f'sine=frequency={440+220*j}:sample_rate=44100',
            '-t','3' if count==5 else '61','-pix_fmt','yuv420p','-c:v','libx264','-g','10','-bf','0','-c:a','aac',name],check=True)
        adb('push',name,dest)
        adb('shell',f'chown $(stat -c %u {path}) {dest} && chmod 600 {dest} && restorecon {dest}')
        uris.append('file://'+dest)
    original='ABCDEFGHIJKL'[:count]
    clips=[]
    for i,id in enumerate(original):
        duration=3000 if count==5 else 61000 if i==11 else 57000
        clip=dict(project['clips'][0],clipId=id,uri=uris[i%3],startMs=0,endMs=duration)
        if i==0 and count==5:
            clip.update(audioDetached=True,textLayers=[dict(id='letter',text='A-TEXT',startMs=0,endMs=1800)],
                     captions=[dict(id='cue1',text='A-CAP',startMs=0,endMs=2200)],
                     videoOverlay=dict(uri=uris[2],durationMs=2000,aspect=1.777,startMs=0,x=.75,y=.5))
        clips.append(clip)
    tracks=[dict(id='mix',name='Independent',uri=uris[1],duration=3000,start=1250,**{'from':0},until=3000)]
    if count==5:
        tracks.append(dict(id='linked',sourceClipId='A',name='Clip 1 · source.m4a',uri=uris[0],
                           duration=3000,start=0,**{'from':0},until=3000))
    project.update(clips=clips,selected=0,startMs=0,endMs=clips[0]['endMs'],audioTracks=tracks)
    item.text=json.dumps(project,separators=(',',':'))
    ET.ElementTree(xml).write('fixture.xml',encoding='utf-8',xml_declaration=True)
    adb('push','fixture.xml','/data/local/tmp/fixture.xml')
    adb('shell','cat /data/local/tmp/fixture.xml > '+path)
    launch()
    find('New project').all()[-1].click()
    assert find(f'{count} clips').wait(timeout=25)
    time.sleep(2)
    def check(order,selected=None):
        time.sleep(1.4)
        state=json.loads(saved(read()).text)
        actual=''.join(c['clipId'] for c in state['clips'])
        print('METRIC order',actual,'selected',actual[state['selected']])
        assert actual==order,(order,actual)
        if selected is not None: assert actual[state['selected']]==selected
        assert [(c['uri'],c['startMs'],c['endMs']) for c in state['clips']]==[(clips[original.index(c)]['uri'],0,clips[original.index(c)]['endMs']) for c in order]
        assert state['audioTracks'][0]['start']==1250
        if count==5:
            a=state['clips'][order.index('A')]
            assert a['captions'][0]['id']=='cue1' and a['textLayers'][0]['text']=='A-TEXT'
            assert a['videoOverlay']['uri']==uris[2] and a['audioDetached']
            assert state['audioTracks'][1]['start']==order.index('A')*3000
        assert find('Play').exists
    def lane():
        l,t,r,b=find('Video track').get().bounds
        return l,r,(t+b)//2
    def drag(origin,dest,where,edge=False,cancel=False):
        l,r,y=lane()
        x=round(l+(r-l)*origin)
        target=round(l+(r-l)*dest)
        d.touch.down(x,y)
        try:
            time.sleep(.57)
            print('METRIC touch',x,y,target)
            snap('lift-'+where.replace(' ','-'))
            assert 'Moving clip ' in (out/('lift-'+where.replace(' ','-')+'.xml')).read_text()
            for i in range(1,11):
                d.touch.move(x+(target-x)*i//10,y)
                time.sleep(.033)
            if edge:
                for _ in range(11):
                    if find(where).exists: break
                    time.sleep(.58)
            if cancel:
                y-=210
                d.touch.move(target,y)
                time.sleep(.5)
            held='held-'+where.replace(' ','-')+('-cancel' if cancel else '')
            snap(held)
            view=(out/(held+'.xml')).read_text()
            if cancel: assert 'Release to cancel' in view
            else: assert where in view and 'Insert at position '+where.split()[-1] in view
        finally:
            d.touch.up(target,y)
        time.sleep(.6)
    def exact(stamp):
        tap('Go to time')
        d(className='android.widget.EditText').set_text(stamp)
        if 'mInputShown=true' in adb('shell','dumpsys','input_method'): d.press('back')
        tap('Go')
        assert find(stamp).wait(timeout=7)
    snap('start')
    if mode=='stability9':
        exact('6:38.000')
        l,r,y=lane()
        d.click((l+r)//2-90,y)
        assert find('Extract audio').wait(timeout=10)
        assert find('6:38.000').exists
        snap('selected')
        l,t,r,b=find('Project overview').get().bounds
        d.swipe(r-7,(t+b)//2,r-6,(t+b)//2-100,.48)
        time.sleep(1.3)
        assert find('6:38.000').exists
        check(original,'G')
        l,r,y=lane()
        x=(l+r)//2-85
        d.touch.down(x,y)
        for i in range(1,17):
            d.touch.move(x-7*i,y)
            time.sleep(.048)
        time.sleep(.2)
        d.touch.up(x-112,y)
        time.sleep(1.5)
        snap('panned')
        clock=d(textMatches=r'6:4[34][.][0-9]{3}').get_text(timeout=4)
        check(original,'H')
        assert find(clock).exists
        time.sleep(3)
        assert find(clock).exists
        print('PASS stable selection, vertical overview scroll, ordinary swipe',clock)
        return
    if mode=='edge9':
        tap('Zoom timeline out')
        tap('Zoom timeline out')
        drag(.62,.995,'Moving clip 1 to 12',True)
        check(original[1:]+'A','A')
        drag(.62,.005,'Moving clip 12 to 1',True)
        check(original,'A')
        print('PASS both edge scroll directions and end slots')
        return
    tap('Fit entire project')
    exact('0:01.250')
    drag(.1,.6,'Moving clip 1 to 3',cancel=True)
    check(original,'A')
    assert find('0:01.250').exists
    drag(.1,.6,'Moving clip 1 to 3')
    check('BCADE','A')
    assert find('0:07.250').exists
    tap('Undo')
    check(original,'A')
    assert find('0:01.250').exists
    tap('Redo')
    check('BCADE','A')
    assert find('0:07.250').exists
    drag(.9,.009,'Moving clip 5 to 1')
    check('EBCAD','A')
    drag(.9,.2,'Moving clip 5 to 2')
    check('EDBCA','A')
    print('PASS cancel, first to middle, last to first, long move, undo/redo, sound, overlay and captions')
    reopen()
    check('EDBCA','A')
    tap('Jump to start')
    assert find('0:00.000').wait(timeout=6)
    snap('jumped-start')
    tap('Play')
    # UIAutomator waits for an idle UI and can miss timestamps during playback.
    # Check the consecutive decoded colors instead of transient second labels.
    sequence=[]
    start=time.monotonic()
    while time.monotonic()-start<25:
        frame=Image.open(io.BytesIO(subprocess.check_output(['adb','exec-out','screencap','-p'])))
        pixel=frame.convert('RGB').getpixel((132,390))
        channel=max(range(3),key=lambda i:pixel[i])
        if pixel[channel]>150 and sum(pixel)-pixel[channel]<140 and (not sequence or sequence[-1]!=channel):
            frame.save(out/f'play-{len(sequence)}.png')
            sequence.append(channel)
            print('METRIC playback',round(time.monotonic()-start,2),pixel)
            if len(sequence)>=5: break
        time.sleep(.15)
    assert sequence==[1,0,1,2,0],sequence
    assert find('Play').wait(timeout=12)
    snap('finished-playback')
    assert find('0:15 / 0:15').exists
    print('PASS playback after reopen E-D-B-C-A')


if mode.startswith('nav') or mode.endswith('9') or mode.startswith('perf'):
    print(adb('root'))
    adb('wait-for-device')
if mode.startswith('perf'): adb('shell','setprop','log.tag.PulsePerf','DEBUG')
install('previous.apk' if mode=='upgrade' else 'PulseSplice.apk')
d = ui.connect()
d.set_orientation('natural')
adb('shell','wm','size','720x1500')
adb('shell','wm','density','240')
use_picker = mode in ('track7','extract7','long','uhd','missing','portrait','subtitles')
if use_picker:
    prepare_media()
try:
    launch()
    tap('New project')
    time.sleep(2)
    if not find('Import clips').exists:
        tap('Add media')
    if use_picker:
        browse()
    else:
        stock('Tidal Light')
    if mode in ('track7','extract7','uhd','portrait','export4k'):
        for attempt in range(3):
            if find('0:00 / 0:03').wait(timeout=10): break
            if find('Retry preview').exists:
                snap('preview-retry'+str(attempt))
                tap('Retry preview')
                if find('Pause').wait(timeout=6): tap('Pause')
                if find('0:00 / 0:03').exists: break
                if d(textEndsWith='/ 0:03').exists:
                    d.click(30,885)
                    time.sleep(1)
    assert find('0:00 / 30:00' if mode=='long' else '0:00 / 0:03').wait(timeout=60)
    snap('timeline')
    memory('baseline')
    providers = adb('shell','dumpsys','activity','providers')
    (out/'providers.txt').write_text(providers)
    if mode=='subtitles': subtitle_check()
    adb('shell','svc','wifi','disable')
    adb('shell','svc','data','disable')
    adb('shell','cmd','connectivity','airplane-mode','enable')
    if mode.startswith('perf'):
        from playback_profile import run_profile
        run_profile(globals())
    elif mode.endswith('9'): reorder_checks(5 if mode=='move9' else 12)
    elif mode.startswith('nav'): long_navigation(int(mode[3:]))
    else: exercise()
    memory('end')
    print('PASS',mode)
except Exception:
    snap('failure')
    raise
finally:
    (out/'exit.txt').write_text(adb('shell','dumpsys','activity','exit-info',package))
    (out/'crash.txt').write_text(adb('logcat','-b','crash','-d'))
    (out/'logcat.txt').write_text(adb('logcat','-d','ExoPlayerImplInternal:V','MediaCodec:V','VideoFrameProcessor:V','ActivityManager:I','libc:E','lmkd:I','AndroidRuntime:E','ActivityTaskManager:I','*:S'))
