"""Exercise UI state transitions only. This does not prove audible DSP or hardware effects."""
import subprocess, xml.etree.ElementTree as ET, re, json, time, sys
SKIP = {'Share what I\'m listening to','Send error reports','Beat-sync flashlight','Beat-sync vibrate','Color Strobe',
# Beat-reactive visuals: the emulator cannot verify them (no audible beat to react to) and
# toggling them live-animates the screen mid-dump, so the walk cannot re-find the row.
'Screen colors change with the beat.','Waves and bars in the player.'}
def dump():
    subprocess.run(['adb','shell','uiautomator','dump','/sdcard/toggle.xml'],capture_output=True)
    raw=subprocess.check_output(['adb','exec-out','cat','/sdcard/toggle.xml']).decode()
    return ET.fromstring(raw[raw.find('<'):])
def bounds(n):
    a,b,c,d=map(int,re.findall(r'\d+',n.get('bounds')))
    return a,b,c,d
def rows():
    # One entry per checkable node with ALL its text labels. A row half-hidden under the
    # mini player can dump with only its description visible, so it keys by the desc until
    # it scrolls clear; matching must look at every label, not the first.
    out=[]
    for n in dump().iter('node'):
        if n.get('checkable') != 'true': continue
        labels=[c.get('text','') for c in n.iter('node') if c.get('text')]
        if not labels: continue
        out.append((labels,n))
    return out
def byLabel(rs,label):
    for labels,n in rs:
        if label in labels: return n
    return None
def xy(node):
    a,b,c,d=bounds(node)
    return (a+c)//2,(b+d)//2
def real(n):
    a,b,c,d=bounds(n)
    return c>a and d>b
def swipe_up():
    # Start the drag in the middle of the list so the floating mini player never eats it.
    subprocess.run(['adb','shell','input','swipe','540','1200','540','450','400'],capture_output=True); time.sleep(1.2)
def swipe_down():
    subprocess.run(['adb','shell','input','swipe','540','600','540','1400','400'],capture_output=True); time.sleep(1.2)
def nudge_down():
    # a short drag: brings a row out from under the top bar without throwing the list back to its start
    subprocess.run(['adb','shell','input','swipe','540','900','540','1150','400'],capture_output=True); time.sleep(1.2)
def overlay_top():
    # Bottom of the tappable zone = top edge of the docked/floating mini player, measured from the live dump
    # (its pause/play button), minus a safety margin. Pages reserve different bottom padding (settings 120dp,
    # main tabs 210dp), so a fixed y cut-off either refuses tappable rows or taps through the bar.
    best=None
    try:
        for n in dump().iter('node'):
            if n.get('content-desc') in ('Pause','Play'):
                a,b,c,d=bounds(n)
                if best is None or b>best: best=b
    except Exception: pass
    return (best-60) if best else 2020
out=[]; seen=set(); stale=0
# Walk the page top to bottom. Rows not yet scrolled into view dump with zero-size
# bounds; scroll until they become real instead of tapping (0,0).
# Process ONE row per iteration from a FRESH dump: nudging a row out from under a bar
# scrolls the list, so coordinates of every other row go stale after each tap (the
# Playback-bottom failures were stale-coordinate taps hitting the wrong row).
while stale < 4:
    rs=rows()
    nxt=None
    for labels,n in rs:
        if any(l in SKIP for l in labels): continue
        if any(l in seen for l in labels): continue
        if not real(n): continue
        nxt=(labels,n); break
    if nxt is None:
        before={tuple(l) for l,_ in rs}; swipe_up(); stale+=1
        if {tuple(l) for l,_ in rows()} != before: stale=0
        continue
    stale=0
    labels,n=nxt
    for l in labels: seen.add(l)
    label=labels[0]
    # The floating mini player and navbar cover the bottom of the screen: a row whose centre
    # sits under them eats the tap. Scroll until the row is clear of the overlay zone. The row
    # can vanish mid-scroll (half-hidden dumps), so keep swiping instead of giving up at once.
    x,y=xy(n); tries=0
    # Rows half-hidden under the TOP app bar are as untappable as rows under the bottom bars.
    while (not real(n) or y>overlay_top() or y<400) and tries<6:
        nudge_down() if y<400 else swipe_up()
        n2=byLabel(rows(),label)
        if n2 is None or not real(n2):
            swipe_down(); n2=byLabel(rows(),label)
            if n2 is None or not real(n2): tries+=1; continue
        n=n2; x,y=xy(n); tries+=1
    if not real(n) or y>overlay_top() or y<400:
        out.append({'label':label,'result':'stayed under an overlay bar'}); continue
    before=n.get('checked')
    subprocess.run(['adb','shell','input','tap',str(x),str(y)],check=True); time.sleep(0.7)
    after=byLabel(rows(),label)
    if after is None or not real(after):
        time.sleep(1.5); after=byLabel(rows(),label)
    if after is None or not real(after):
        # the tap can nudge the list: scroll back once and look again before calling it gone
        swipe_down(); time.sleep(1.0); after=byLabel(rows(),label)
        if after is None or not real(after): swipe_down(); time.sleep(1.0); after=byLabel(rows(),label)
    if after is None or not real(after):
        subprocess.run(['adb','exec-out','screencap','-p'],stdout=open('dumps/aftertap_'+re.sub(r'[^A-Za-z0-9]+','_',label)[:40]+'.png','wb'))
        out.append({'label':label,'result':'not visible after tap'}); continue
    changed=after.get('checked')!=before
    x,y=xy(after)
    subprocess.run(['adb','shell','input','tap',str(x),str(y)],check=True); time.sleep(0.7)
    reset=byLabel(rows(),label)
    out.append({'label':label,'changed':changed,'restored':reset is not None and real(reset) and reset.get('checked')==before})
for labels,_ in rows():
    if not any(m in seen or m in SKIP for m in labels): out.append({'label':labels[0],'result':'never became visible after scrolling'})
print(json.dumps(out))
bad=[r for r in out if not r.get('changed') or not r.get('restored')]
if bad: print('FAILED_TOGGLES: '+', '.join(r['label'] for r in bad))
if bad: raise SystemExit(1)
