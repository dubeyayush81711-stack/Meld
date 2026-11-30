"""Exercise UI state transitions only. This does not prove audible DSP or hardware effects."""
import subprocess, xml.etree.ElementTree as ET, re, json, time
SKIP = {'Share what I\'m listening to','Send error reports','Beat-sync flashlight','Beat-sync vibrate','Color Strobe'}
def dump():
    subprocess.run(['adb','shell','uiautomator','dump','/sdcard/toggle.xml'],capture_output=True)
    raw=subprocess.check_output(['adb','exec-out','cat','/sdcard/toggle.xml']).decode()
    return ET.fromstring(raw[raw.find('<'):])
def switches():
    root=dump(); out={}
    for n in root.iter('node'):
        if n.get('checkable') != 'true': continue
        labels=[c.get('text','') for c in n.iter('node') if c.get('text')]
        if not labels: continue
        out[labels[0]]=n
    return out
def xy(node):
    a,b,c,d=map(int,re.findall(r'\d+',node.get('bounds')))
    return (a+c)//2,(b+d)//2
rows=[]
for label,n in switches().items():
    if label in SKIP: continue
    before=n.get('checked'); x,y=xy(n)
    subprocess.run(['adb','shell','input','tap',str(x),str(y)],check=True); time.sleep(0.5)
    after=switches().get(label)
    if after is None: rows.append({'label':label,'result':'not visible after tap'}); continue
    changed=after.get('checked')!=before
    x,y=xy(after)
    subprocess.run(['adb','shell','input','tap',str(x),str(y)],check=True); time.sleep(0.5)
    reset=switches().get(label)
    rows.append({'label':label,'changed':changed,'restored':reset is not None and reset.get('checked')==before})
print(json.dumps(rows))
if any(not r.get('changed') or not r.get('restored') for r in rows): raise SystemExit(1)
