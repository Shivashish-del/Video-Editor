"""Disposable 4 GB emulator only. H.264 moving chart and one test frequency per clip."""
import json, subprocess, time, xml.etree.ElementTree as ET, re
import numpy as np

def run_profile(env):
    globals().update({k:env[k] for k in ('mode','adb','ff','out','launch','snap','tap','find','memory','package','d','back','reopen','exports')})
    assert adb('shell','getprop','ro.kernel.qemu') == '1'
    long = mode in ('perfLong','perfRun')
    durations=[57]*11+[55] if long else [4]*3
    if mode=='perfSafety': durations=[4,48,4]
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
            '-t',str(durations[i]),'-pix_fmt','yuv420p','-c:v','libx264','-preset','veryfast',
            '-g','48','-bf','2','-c:a','aac',*(['-an'] if mode=='perfSafety' and i==0 else []),name],check=True)
        adb('push',name,dest)
        adb('shell',f'chown $(stat -c %u {path}) {dest} && chmod 600 {dest} && restorecon {dest}')
        uris.append('file://'+dest)
    clips=[dict(project['clips'][0],clipId=str(i),uri=uris[i%3],startMs=0,endMs=sec*1000)
           for i,sec in enumerate(durations)]
    if mode=='perfEdit':
        clips[1]['transition']='Dip'
        clips[1]['transitionMs']=600
    if mode=='perfSafety': clips[1].update(speed=.5)
    if mode=='perfRender':
        clips[0].update(speed=0.5)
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
    adb("shell","cmd media_session volume --stream 3 --set 12")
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
        assert adb('shell','getprop','ro.kernel.qemu')=='1'
        # Internal audio of our disposable synthetic test only. No microphone, screen or control.
        rec=subprocess.Popen(['env','SDL_VIDEODRIVER=dummy','scrcpy','--no-window','--audio-source=output','--no-video','--no-control','--no-playback',
            '--audio-codec=flac','--record='+title+'.flac']) if mode in ('perfCapture','perfBefore') else None
        time.sleep(2)
        button.click()
        start=time.monotonic()
        time.sleep(3)
        memory(title)
        (out/(title+'-audio.txt')).write_text(adb('shell','dumpsys','media.audio_flinger'))
        time.sleep(max(0,seconds-(time.monotonic()-start)))
        if rec is not None:
            rec.send_signal(2)
            rec.wait(timeout=8)
        if long:
            if find('Pause').exists: tap('Pause')
        else:
            assert find('Play').wait(timeout=18)
        time.sleep(.6)
        stats(title)
        if rec is None:
            snap(title)
            return
        pcm=np.frombuffer(subprocess.check_output([ff,'-v','error','-i',title+'.flac','-ac','1','-ar','16000','-f','s16le','-']),dtype='<i2')
        pcm=pcm[:len(pcm)//320*320].reshape(-1,320)
        if len(pcm):
            levels=np.abs(pcm.astype(float)).max(axis=1)
            active=np.flatnonzero(levels>20)
            print('OUTPUT',title,'20ms windows',len(active),'max silence ms',max(np.diff(active)-1,default=0)*20)
            np.savetxt(out/(title+'-peaks.txt'),levels,fmt='%d')
            freq=np.argmax(abs(np.fft.rfft(pcm,1600,axis=1)),axis=1)*10
            np.savetxt(out/(title+'-tone.txt'),freq,fmt='%d')
            print('OUTPUT',title,'ms near each tone',[int(20*sum(abs(freq-hz)<30)) for hz in (440,660,880)])
        snap(title)
    if mode in ('perfOld','perfRoute','perfDup'):
        # Hold a single capture session open across both passes. No media-service
        # dumps or polling during playback. The route exists before player init.
        tap('Audio')
        tap('Extract audio')
        assert d(textContains='Clip 1 · chart0.mp4').exists(timeout=45)
        back()
        time.sleep(3)
        adb('shell','am','force-stop',package)
        args=['--audio-dup'] if mode=='perfDup' else ['--audio-source=output']
        rec=subprocess.Popen(['env','SDL_VIDEODRIVER=dummy','scrcpy','--no-window',*args,'--no-video','--no-control',
            '--no-playback','--audio-codec=flac','--record=monitor.flac'])
        time.sleep(3)
        launch()
        find('New project').all()[-1].click()
        assert find('3 clips').wait(timeout=20)
        time.sleep(3)
        for j in range(2):
            tap('Jump to start')
            time.sleep(1)
            clear()
            tap('Play')
            time.sleep(14)
            assert find('Play').wait(timeout=8)
            stats('held'+str(j))
        rec.send_signal(2)
        rec.wait(timeout=10)
        pcm=np.frombuffer(subprocess.check_output([ff,'-v','error','-i','monitor.flac','-ac','1','-ar','16000','-f','s16le','-']),dtype='<i2')
        pcm=pcm[:len(pcm)//320*320].reshape(-1,320)
        freq=np.argmax(abs(np.fft.rfft(pcm,1600,axis=1)),axis=1)*10
        levels=np.abs(pcm.astype(float)).max(axis=1)
        np.savetxt(out/'detached-tone.txt',freq,fmt='%d')
        np.savetxt(out/'detached-peaks.txt',levels,fmt='%d')
        for hz in (440,660,880):
            matches=np.flatnonzero(abs(freq-hz)<30)
            runs=np.split(matches,np.flatnonzero(np.diff(matches)>2)+1)
            print('OUTPUT',hz,[(int(r[0]*20),int(r[-1]*20+20)) for r in runs if len(r)>1])
            assert len(matches)>200
        return
    if mode=='perfSafety':
        tap('Audio')
        tap('Extract audio')
        time.sleep(2)
        assert find('Extract audio').exists
        assert not saved()[2]['audioTracks'] and not saved()[2]['clips'][0]['audioDetached']
        print('PASS no audio leaves the original unchanged')
        back()
        tap('Next clip')
        tap('Audio')
        find('Extract audio').click(timeout=9)
        d(text='Cancel extraction').click(timeout=6)
        time.sleep(2)
        snap('cancelled')
        assert not saved()[2]['audioTracks'] and not saved()[2]['clips'][1]['audioDetached']
        assert not adb('shell',f'find {root}/files/extracted-audio -name "*.m4a" 2>/dev/null || true')
        print('PASS cancel leaves original audio and no incomplete render')
        back()
        tap('Next clip')
        tap('Audio')
        tap('Extract audio')
        assert d(textContains='Clip 3 · chart2.mp4').exists(timeout=8)
        tap('Restore audio')
        time.sleep(1.5)
        state=saved()[2]
        assert not state['clips'][2]['audioDetached'] and state['audioTracks'][0]['muted']
        tap('Extract audio')
        time.sleep(1.5)
        state=saved()[2]
        assert len(state['audioTracks'])==1 and not state['audioTracks'][0]['muted'] and state['clips'][2]['audioDetached']
        print('PASS restore and re-extract reuse the existing track without doubling')
        return
    if mode in ('perfShort','perfLong'):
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
    if mode=='perfEdit':
        tap('Move')
        tap('+0.1s')
        tap('Trim')
        snap('trim')
        slider=d(description='Source in').info['bounds']
        d.click(int(slider['left']+.25*(slider['right']-slider['left'])),int((slider['top']+slider['bottom'])/2))
        time.sleep(.8)
        snap('edited')
    back()
    reopen()
    state=saved()[2]
    assert len(state['audioTracks'])==1 and state['clips'][0]['audioDetached']
    print('RESTORED',state['audioTracks'][0])
    assert d(descriptionStartsWith='Move A1').exists(timeout=10)
    track=state['audioTracks'][0]
    if mode=='perfEdit':
        assert track['start']==100 and 500<track['from']<1500, track
        from PIL import Image, ImageStat
        def brightness(stamp):
            exact(stamp)
            name='join-'+stamp.replace(':','-')
            snap(name)
            return ImageStat.Stat(Image.open(out/(name+'.png')).convert('L').crop((110,320,610,475))).mean[0]
        values=[brightness(t) for t in ('0:06.000','0:07.990','0:08.010','0:09.000')]
        print('JOIN brightness',values)
        assert min(values[0],values[3])>45 and max(values[1:3])<25
    if mode=='perfRender':
        assert track['uri']!=uris[0] and abs(track['until']-8000)<150, track
        durations[0]=8
    elif 'profile' not in adb('shell','dumpsys package '+package+' | grep versionName'):
        assert track['uri']==uris[0], track
    if mode in ('perfBefore','perfCapture'):
        play('detached',15)
        freq=np.loadtxt(out/'detached-tone.txt')
        assert all(sum(abs(freq-hz)<30)>120 for hz in (440,660,880)), 'incomplete audio capture'
        print('PASS recorded three distinct internal playback tones')
        return
    if mode=='perfRun':
        tap('Jump to start')
        adb('logcat','-G','16M')
        clear()
        tap('Play')
        for t in range(12):
            time.sleep(55)
            memory('minute'+str(t+1))
            assert adb('shell','pidof',package)
            if t==5: snap('halfway')
        assert find('11:22 / 11:22').wait(timeout=65)
        snap('ended')
        stats('continuous')
        assert not (out/'crash.txt').exists()
        print('PASS continuous playback to the project end')
        return
    play('detached',18 if mode=='perfRender' else 14 if not long else 11)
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
        spectrum=abs(np.fft.rfft(samples[start:start+16000]))/16000
        expected=220 if mode=='perfRender' and i==0 else 440+i%3*220
        print('SPECTRUM',i,np.argmax(spectrum),max(spectrum),'expected',expected)
        level=spectrum[expected]
        print('TONE',i,level)
        assert (1050 if i==0 else 1400)<level<2400
    # Locate each AAC transition from the actual decoded PCM with a sliding 20 ms DFT.
    offsets=[]
    for i in range(1,count):
        cut=sum(durations[:i])*16000
        before=440+(i-1)%3*220
        after=440+i%3*220
        basis=np.exp(-2j*np.pi*np.array([before,after])[:,None]*np.arange(320)/16000)
        changes=[ms for ms in range(-180,181,2)
                 if (abs(basis @ samples[cut+ms*16-160:cut+ms*16+160])[1]>320*800)]
        offsets.append(changes[0] if changes else None)
    print('EXPORT audio onset offsets ms',offsets)
    if mode=='perfEdit':
        assert np.max(abs(samples[300:1000]))<150
        assert np.max(abs(samples[55500:59000]))<150
    print('PASS single audio, draft and export')
