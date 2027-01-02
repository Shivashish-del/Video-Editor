"""Disposable 4 GB emulator only. H.264 moving chart and one test frequency per clip."""
import json, subprocess, time, xml.etree.ElementTree as ET, re
import numpy as np

def run_profile(env):
    globals().update({k:env[k] for k in ('mode','adb','ff','out','launch','snap','tap','find','memory','package','d','back','reopen','exports')})
    assert adb('shell','getprop','ro.kernel.qemu') == '1'
    long = mode=='perfLong'
    durations=[57]*11+[55] if long else [4]*3
    count=len(durations)
    root='/data/user/0/'+package
    path=root+'/shared_prefs/projects.xml'
    print('RAM',adb('shell','head -1 /proc/meminfo'))
    def saved():
        xml=ET.fromstring(adb('shell','cat',path))
        entry=next(x for x in xml if x.get('name','').startswith('edit:'))
        return xml,entry,json.loads(entry.text)
    time.sleep(3)
    adb('shell','am','force-stop',package)
    xml,entry,project=saved()
    uris=[]
    for i in range(3):
        name=f'chart{i}.mp4'
        dest=root+'/files/'+name
        subprocess.run([ff,'-v','error','-y','-f','lavfi','-i','testsrc2=size=640x360:rate=24',
            '-f','lavfi','-i',f'sine=frequency={440+i*220}:sample_rate=44100',
            '-t',str(durations[0]),'-pix_fmt','yuv420p','-c:v','libx264','-preset','veryfast',
            '-g','48','-bf','2','-c:a','aac',name],check=True)
        adb('push',name,dest)
        adb('shell',f'chown $(stat -c %u {path}) {dest} && chmod 600 {dest} && restorecon {dest}')
        uris.append('file://'+dest)
    clips=[dict(project['clips'][0],clipId=str(i),uri=uris[i%3],startMs=0,endMs=sec*1000)
           for i,sec in enumerate(durations)]
    project.update(clips=clips,selected=0,startMs=0,endMs=clips[0]['endMs'],audioTracks=[])
    entry.text=json.dumps(project,separators=(',',':'))
    ET.ElementTree(xml).write('fixture.xml',encoding='utf-8',xml_declaration=True)
    adb('push','fixture.xml','/data/local/tmp/fixture.xml')
    adb('shell','cat /data/local/tmp/fixture.xml > '+path)
    launch()
    find('New project').all()[-1].click()
    assert find(f'{count} clips').wait(timeout=30)
    time.sleep(3)
    snap('loaded')
    def exact(stamp):
        tap('Go to time')
        d(className='android.widget.EditText').set_text(stamp)
        if 'mInputShown=true' in adb('shell','dumpsys','input_method'): d.press('back')
        tap('Go')
        assert find(stamp).wait(timeout=8)
    def clear():
        adb('logcat','-c')
        adb('shell','dumpsys','gfxinfo',package,'reset')
    def log(title):
        data=adb('logcat','-d','-v','raw','PulsePerf:D','*:S')
        (out/(title+'.log')).write_text(data)
        return data
    def stats(title):
        data=log(title)
        gfx=adb('shell','dumpsys','gfxinfo',package)
        (out/(title+'.gfx')).write_text(gfx)
        print(title,[s.strip() for s in gfx.splitlines() if 'frames rendered' in s or 'Janky frames:' in s][:2])
        def numbers(exp):
            return [int(v) for v in re.findall(exp,data)]
        frames=numbers(r'frame -?\d+ (\d+)')
        pts=[abs(int(clock)-int(frame)/1000) for clock,frame in re.findall(r'clock (\d+) (\d+)',data)]
        drift=numbers(r'mix drift (-?\d+)')
        result=dict(dropped=sum(numbers(r'dropped (\d+)')),underruns=data.count(' underrun '),
            audioDecoders=data.count(' audioDecoder '),videoDecoders=data.count(' videoDecoder '),
            seeks=data.count(' seek'),buffering=data.count('main state 2'),
            frames=len(frames),gaps100=sum(int(b-a>100000000) for a,b in zip(frames,frames[1:])),
            maxGapMs=round(max(np.diff(frames),default=0)/1e6,1),
            videoClockP95=round(float(np.percentile(pts,95)),1) if pts else None,
            mixDriftP95=round(float(np.percentile(np.abs(drift),95)),1) if drift else None)
        print('METRIC',title,result)
        (out/(title+'.json')).write_text(json.dumps(result))
    def play(title,seconds):
        if long: exact('0:51.000')
        else: tap('Jump to start')
        time.sleep(1)
        button=find('Play').get()
        clear()
        raw=open(title+'.raw','wb')
        rec=subprocess.Popen(['parec','-d','measurement.monitor','--format=s16le','--channels=1','--rate=16000'],stdout=raw)
        time.sleep(.3)
        button.click()
        start=time.monotonic()
        time.sleep(3)
        memory(title)
        time.sleep(max(0,seconds-(time.monotonic()-start)))
        rec.terminate()
        rec.wait(timeout=5)
        raw.close()
        if find('Pause').exists: tap('Pause')
        time.sleep(.6)
        stats(title)
        pcm=np.fromfile(title+'.raw',dtype='<i2')
        pcm=pcm[:len(pcm)//320*320].reshape(-1,320)
        if len(pcm):
            levels=np.abs(pcm.astype(float)).max(axis=1)
            active=np.flatnonzero(levels>20)
            print('OUTPUT',title,'20ms windows',len(active),'max silence ms',max(np.diff(active)-1,default=0)*20)
            np.savetxt(out/(title+'-peaks.txt'),levels,fmt='%d')
        snap(title)
    play('original',14 if not long else 11)
    tap('Jump to start')
    tap('Audio')
    clear()
    t=time.monotonic()
    find('Extract audio').click(timeout=10)
    assert d(textContains='Clip 1 · chart0.mp4').exists(timeout=90)
    print('METRIC visible ms upper bound',round((time.monotonic()-t)*1000))
    snap('extraction')
    data=log('extract')
    print('EXTRACT TRACE',[s for s in data.splitlines() if 'extract' in s])
    back()
    reopen()
    state=saved()[2]
    assert len(state['audioTracks'])==1 and state['clips'][0]['audioDetached']
    print('RESTORED',state['audioTracks'][0])
    assert d(descriptionStartsWith='Move A1').exists(timeout=10)
    play('detached',14 if not long else 11)
    clear()
    l,t,r,b=find('Project overview').get().bounds
    y=(t+b)//2
    d.touch.down(l+5,y)
    for f in [.1,.2,.4,.7,.85,.75,.5,.35,.15,.02]:
        d.touch.move(round(l+f*(r-l)),y)
        time.sleep(.11)
    d.touch.up(l+6,y)
    time.sleep(2)
    stats('scrub')
    snap('scrub')
    if long:
        exact('10:25.000')
        tap('Play')
        time.sleep(6)
        if find('Pause').exists: tap('Pause')
        snap('late-cut')
    if long and 'profile' in adb('shell','dumpsys package '+package+' | grep versionName'): return
    exports(1)
    samples=np.frombuffer(subprocess.check_output([ff,'-v','error','-i','check.mp4','-ac','1','-ar','16000','-f','s16le','-']),dtype='<i2')
    print('EXPORT audio length',len(samples)/16000)
    assert abs(len(samples)/16000-sum(durations))<.4
    for i in range(count):
        start=sum(durations[:i])*16000+8000
        level=abs(np.fft.rfft(samples[start:start+16000]))[440+i%3*220]/16000
        print('TONE',i,level)
        assert (1050 if i==0 else 1400)<level<2400
    print('PASS single audio, draft and export')
