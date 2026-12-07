"""Check real Android foreground recovery of an idle scene without touch input."""
from __future__ import annotations
import argparse
from datetime import datetime
import io
import json
import socket
import subprocess
import re
import xml.etree.ElementTree as ET
from pathlib import Path
import time
from zoneinfo import ZoneInfo

from PIL import Image, ImageChops, ImageStat

ROOT = Path(__file__).resolve().parents[2]
ADB = Path('D:/AndroidSDK-recovered/platform-tools/adb.exe')


def adb(serial, *args, binary=False):
    result = subprocess.run([str(ADB), '-s', serial, *args], capture_output=True, timeout=60, check=True)
    return result.stdout if binary else result.stdout.decode('utf-8', 'replace')


def debug(port, command):
    with socket.create_connection(('127.0.0.1', port), timeout=10) as stream:
        stream.sendall((command + '\n').encode('ascii'))
        response = bytearray()
        while b'\n' not in response:
            block = stream.recv(65536)
            if not block: raise OSError('Debug bridge closed before its response')
            response.extend(block)
            if len(response) > 16 * 1024 * 1024: raise ValueError('Oversize debug reply')
        return json.loads(response)


def verify(serial, package, component, backend, rounds, evidence, recent_task=None):
    evidence.mkdir(parents=True, exist_ok=True)
    port = int(adb(serial, 'forward', 'tcp:0', 'localabstract:majiro-debug-' + package).strip())
    report = {'status': 'running', 'package': package, 'backend': backend, 'touch_events_sent': 0, 'system_recents_selections': 0, 'rounds': []}
    try:
        if backend != 'current': debug(port, 'RENDER_BACKEND ' + backend)
        time.sleep(1)
        pid = adb(serial, 'shell', 'pidof', package + ':game').strip()
        def capture(name):
            raw = adb(serial, 'exec-out', 'screencap', '-p', binary=True)
            (evidence / (name + '.png')).write_bytes(raw)
            picture = Image.open(io.BytesIO(raw)).convert('RGB')
            w, h = picture.size
            # Avoid the system status/navigation bars and host menu button.
            return picture.crop((w//8, h//5, w*7//8, h*4//5)).resize((320,160))
        baseline = capture('before')
        for n in range(rounds):
            before = debug(port, 'RENDER_STATS')
            status = debug(port, 'STATUS')
            assert status.get('status') == 'running' and not status.get('problem')
            adb(serial, 'shell', 'input', 'keyevent', '3')
            time.sleep(1.5)
            if recent_task is None:
                launch = adb(serial, 'shell', 'am', 'start', '-W', '-a', 'android.intent.action.MAIN', '-c', 'android.intent.category.LAUNCHER', '-n', component)
            else:
                # Select only the observed system task card, never a game view.
                width, height = Image.open(evidence/'before.png').size
                adb(serial, 'shell', 'input', 'swipe', str(width//2), str(height-10), str(width//2), str(height//3), '1000')
                time.sleep(1)
                remote = '/data/local/tmp/majiro-resume-recents.xml'
                adb(serial, 'shell', 'uiautomator', 'dump', remote)
                raw = adb(serial, 'exec-out', 'cat', remote)
                (evidence/('recents_' + str(n+1) + '.xml')).write_text(raw, 'utf8')
                adb(serial, 'shell', 'rm', '-f', remote)
                nodes = [node for node in ET.fromstring(raw).iter('node')
                         if node.get('resource-id') == 'recents_task_' + str(recent_task)]
                assert len(nodes) == 1 and nodes[0].get('package') == 'com.miui.home', 'Expected system task card unavailable'
                left, top, right, bottom = map(int, re.findall(r'\d+', nodes[0].get('bounds')))
                adb(serial, 'shell', 'input', 'tap', str((left+right)//2), str((top+bottom)//2))
                report['system_recents_selections'] += 1
                launch = 'selected system recents task ' + str(recent_task)
            time.sleep(2)
            frame = capture('resume_' + str(n+1))
            after = debug(port, 'RENDER_STATS')
            current = debug(port, 'STATUS')
            difference = max(ImageStat.Stat(ImageChops.difference(baseline, frame)).mean)
            row = {'round': n+1, 'launch': launch, 'presented_delta': after['presented']-before['presented'],
                'same_process': adb(serial,'shell','pidof',package+':game').strip()==pid,
                'same_save_identity': current['save_identity']==status['save_identity'],
                'image_mean_difference_255': difference,
                'game_status': current.get('status'), 'game_problem': current.get('problem'),
                'render_backend': after.get('render_backend'),
                'scene_color_count': len(frame.getcolors(320*160) or []),
                'before': before, 'after': after}
            report['rounds'].append(row)
            assert row['game_status'] == 'running' and not row['game_problem']
            if backend != 'current': assert row['render_backend'] == backend
            assert after['failures'] == before['failures'], 'Renderer failed while recovering the Android surface'
            assert row['presented_delta'] >= 1, 'Foreground did not submit a recovered frame'
            assert row['same_process'] and row['same_save_identity']
            assert difference <= 3, 'Foreground did not restore the idle scene'
            assert row['scene_color_count'] > 32, 'Recovered screen is uniform/blank'
        report['status'] = 'passed'
    except Exception as error:
        report.update(status='failed', error=str(error))
        raise
    finally:
        (evidence/'report.json').write_text(json.dumps(report,indent=2)+'\n','utf-8')
        adb(serial,'forward','--remove','tcp:'+str(port))
    return report


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('--serial', default='ea615a82')
    p.add_argument('--package', default='io.jingyue.narcissu.psp')
    p.add_argument('--component', default='io.jingyue.narcissu.psp/.NarcissuActivity')
    p.add_argument('--backend', choices=('current','cpu','gpu'), default='current')
    p.add_argument('--rounds',type=int,default=3)
    p.add_argument('--recent-task',type=int,help='MIUI task id for selecting an existing non-exported game via system recents')
    p.add_argument('--evidence',type=Path)
    a = p.parse_args()
    stamp = datetime.now(ZoneInfo('Asia/Shanghai'))
    evidence = a.evidence or ROOT/'archive'/stamp.strftime('%Y-%m/%Y%m%d_android_resume')
    r = verify(a.serial,a.package,a.component,a.backend,a.rounds,evidence,a.recent_task)
    print(json.dumps({'status':r['status'],'backend':a.backend,'rounds':len(r['rounds']),'touch_events_sent':0}))


if __name__=='__main__': main()
