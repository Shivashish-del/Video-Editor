"""Run independent trials on a disposable CI emulator. A failure stays a failure."""
import pathlib
import subprocess
import sys
import time

def shell(*args):
    return subprocess.check_output(['adb', 'shell', *args], text=True, timeout=20).strip()

# The launcher may be ready before the BOOT_COMPLETED receivers finish.
end = time.monotonic() + 150
while time.monotonic() < end:
    if (shell('getprop', 'sys.boot_completed') == '1'
            and shell('getprop', 'init.svc.bootanim') == 'stopped'
            and 'RUNNING_UNLOCKED' in shell('dumpsys','user')
            and 'Finished processing BOOT_COMPLETED for u0' in shell('logcat', '-b', 'all', '-d', '-s', 'ActivityManager:I')):
        break
    time.sleep(2)
else:
    # Some system images omit the broadcast log. Require actual system readiness.
    assert shell('getprop', 'sys.boot_completed') == '1'
    assert shell('pm', 'path', 'android').startswith('package:')
    print('Broadcast completion log unavailable')
print('System ready', shell('uptime'))
errors = []
trials = 1 if sys.argv[1] == 'upgrade' else 3
for trial in range(1, trials+1):
    folder = pathlib.Path('evidence') / str(trial)
    folder.mkdir()
    if trial > 1:
        assert shell('pm','clear','com.framevideoeditor') == 'Success'
    start = time.monotonic()
    print('TRIAL', trial, sys.argv[1], flush=True)
    try:
        subprocess.run([sys.executable, '-u', 'stability.py', sys.argv[1], str(folder)],
                       timeout=360, check=True)
    except (subprocess.CalledProcessError,subprocess.TimeoutExpired):
        errors.append(trial)
        (folder/'full-log.txt').write_text(shell('logcat','-d','-t','1200'))
    print('RESULT', trial, 'FAIL' if trial in errors else 'PASS', round(time.monotonic()-start,1),flush=True)
if errors:
    sys.exit('Failed trials: '+str(errors))
