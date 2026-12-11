import sys,re,subprocess,xml.etree.ElementTree as ET
def dump():
    import time
    last=None
    for attempt in range(3):
        subprocess.run(['adb','shell','uiautomator','dump','/sdcard/u.xml'],capture_output=True)
        x=subprocess.run(['adb','exec-out','cat','/sdcard/u.xml'],capture_output=True,text=True).stdout
        try:
            return ET.fromstring(x[x.find('<'):])
        except Exception as e:
            # uiautomator on API 30 crashes dumping lone emoji surrogates (e.g. an
            # ellipsised title or the keyboard suggestion strip). Retry briefly.
            last=e; time.sleep(1)
    raise last
def nodes(r):
    for n in r.iter('node'):
        m=re.findall(r'\d+',n.get('bounds'))
        if len(m)==4:
            a,b,c,d=map(int,m)
            if c > a and d > b: yield n,((a+c)//2,(b+d)//2)
mode,pat=sys.argv[1],sys.argv[2]
r=dump()
if mode=='find':   # print center of first node whose text/desc matches
    parents={child:parent for parent in r.iter() for child in parent}
    for target in r.iter('node'):
        if not (re.search(pat,target.get('text') or '',re.I) or re.search(pat,target.get('content-desc') or '',re.I)): continue
        n=target
        while n is not None:
            m=re.findall(r'\d+',n.get('bounds',''))
            if len(m)==4:
                a,b,c,d=map(int,m)
                if c>a and d>b and (n is target or n.get('clickable')=='true'):
                    print((a+c)//2,(b+d)//2); sys.exit(0)
            n=parents.get(n)

    sys.exit(1)
if mode=='findmin':   # matching node with the smallest centre y (the player's own top-right 3-dot, not a row's)
    parents={child:parent for parent in r.iter() for child in parent}
    best=None
    for target in r.iter('node'):
        if not (re.search(pat,target.get('text') or '',re.I) or re.search(pat,target.get('content-desc') or '',re.I)): continue
        n=target
        while n is not None:
            m=re.findall(r'\d+',n.get('bounds',''))
            if len(m)==4:
                a,b,c,d=map(int,m)
                if c>a and d>b and (n is target or n.get('clickable')=='true'):
                    y=(b+d)//2
                    if best is None or y<best[0]: best=(y,(a+c)//2,y)
                    break
            n=parents.get(n)
    if best: print(best[1],best[2]); sys.exit(0)
    sys.exit(1)
if mode=='findtop':   # like find, but only nodes whose centre is in the top 60% (a list row, not the mini player)
    parents={child:parent for parent in r.iter() for child in parent}
    H=max(int(re.findall(r'\d+',n.get('bounds'))[3]) for n in r.iter('node') if n.get('bounds') and len(re.findall(r'\d+',n.get('bounds')))==4)
    for target in r.iter('node'):
        if not (re.search(pat,target.get('text') or '',re.I) or re.search(pat,target.get('content-desc') or '',re.I)): continue
        n=target
        while n is not None:
            m=re.findall(r'\d+',n.get('bounds',''))
            if len(m)==4:
                a,b,c,d=map(int,m)
                if c>a and d>b and (n is target or n.get('clickable')=='true'):
                    if (b+d)//2 < H*0.6: print((a+c)//2,(b+d)//2); sys.exit(0)
                    break
            n=parents.get(n)
    sys.exit(1)
if mode=='pill':   # widest clickable node in the bottom 30% of the screen (the mini player)
    best=None; H=max(int(re.findall(r'\d+',n.get('bounds'))[3]) for n in r.iter('node') if n.get('bounds') and len(re.findall(r'\d+',n.get('bounds')))==4)
    for n in r.iter('node'):
        m=re.findall(r'\d+',n.get('bounds') or '')
        if len(m)==4 and n.get('clickable')=='true':
            a,b,c,d=map(int,m)
            if d>H*0.9 and c-a>500 and 60<=d-b<=260 and (best is None or d>best[0]): best=(d,(a+c)//2-100,(b+d)//2)   # the mini player is the WIDE clickable closest to the screen bottom; feed rows sit higher
    if best: print(best[1],best[2]); sys.exit(0)
    sys.exit(1)
if mode=='corner':   # top-right clickable icon (the player's 3-dot): small clickable node in the top 18% right side
    W=max(int(re.findall(r'\d+',n.get('bounds'))[2]) for n in r.iter('node') if n.get('bounds') and len(re.findall(r'\d+',n.get('bounds')))==4)
    H=max(int(re.findall(r'\d+',n.get('bounds'))[3]) for n in r.iter('node') if n.get('bounds') and len(re.findall(r'\d+',n.get('bounds')))==4)
    best=None
    for n,c in nodes(r):
        m=re.findall(r'\d+',n.get('bounds'))
        a,b,cc,d=map(int,m)
        if n.get('clickable')=='true' and d<H*0.18 and a>W*0.62 and (cc-a)<260 and (d-b)<260:
            if best is None or a>best[0]: best=(a,c)
    if best: print(*best[1]); sys.exit(0)
    sys.exit(1)
if mode=='edit':   # nth EditText
    es=[c for n,c in nodes(r) if 'EditText' in n.get('class','')]
    i=int(pat)
    if i<len(es): print(*es[i]); sys.exit(0)
    sys.exit(1)
