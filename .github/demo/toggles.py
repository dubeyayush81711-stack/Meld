"""Exercise UI state transitions only. This does not prove audible DSP or hardware effects."""
import subprocess, xml.etree.ElementTree as ET, re, json, time, sys
SKIP = {'Share what I\'m listening to','Send error reports','Beat-sync flashlight','Beat-sync vibrate','Color Strobe'}
def dump():
    subprocess.run(['adb','shell','uiautomator','dump','/sdcard/toggle.xml'],capture_output=True)
    raw=subprocess.check_output(['adb','exec-out','cat','/sdcard/toggle.xml']).decode()
    return ET.fromstring(raw[raw.find('<'):])
def bounds(n):
    a,b,c,d=map(int,re.findall(r'\d+',n.get('bounds')))
    return a,b,c,d
def switches():
    root=dump(); out={}
    for n in root.iter('node'):
        if n.get('checkable') != 'true': continue
        labels=[c.get('text','') for c in n.iter('node') if c.get('text')]
        if not labels: continue
        out[labels[0]]=n
    return out
def xy(node):
    a,b,c,d=bounds(node)
    return (a+c)//2,(b+d)//2
def real(n):
    a,b,c,d=bounds(n)
    return c>a and d>b
def swipe_up():
    subprocess.run(['adb','shell','input','swipe','540','1500','540','700','400'],capture_output=True); time.sleep(1.2)
rows=[]; seen=set(); stale=0
# Walk the page top to bottom. Rows not yet scrolled into view dump with zero-size
# bounds; scroll until they become real instead of tapping (0,0).
while stale < 4:
    sw=switches()
    todo=[l for l in sw if l not in SKIP and l not in seen and real(sw[l])]
    if not todo:
        before=set(sw); swipe_up(); stale+=1
        if set(switches())!=before: stale=0
        continue
    stale=0
    for label in todo:
        n=sw[label]
        before=n.get('checked'); x,y=xy(n)
        subprocess.run(['adb','shell','input','tap',str(x),str(y)],check=True); time.sleep(0.7)
        after=switches().get(label)
        if after is None or not real(after):
            time.sleep(1.5); after=switches().get(label)
        if after is None or not real(after): rows.append({'label':label,'result':'not visible after tap'}); seen.add(label); continue
        changed=after.get('checked')!=before
        x,y=xy(after)
        subprocess.run(['adb','shell','input','tap',str(x),str(y)],check=True); time.sleep(0.7)
        reset=switches().get(label)
        rows.append({'label':label,'changed':changed,'restored':reset is not None and real(reset) and reset.get('checked')==before})
        seen.add(label)
unreached=[l for l,n in switches().items() if l not in SKIP and l not in seen]
for l in unreached: rows.append({'label':l,'result':'never became visible after scrolling'})
print(json.dumps(rows))
if any(not r.get('changed') or not r.get('restored') for r in rows): raise SystemExit(1)
