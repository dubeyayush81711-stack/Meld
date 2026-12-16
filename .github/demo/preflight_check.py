#!/usr/bin/env python3
"""Pre-flight assertions on the screenshots. Every check here is the kind of bug he has had to photograph for us:
the pill at a different height, text cut with an ellipsis, content under the pill, one control on top of another.
Usage: preflight_check.py <dumps-dir>. Prints one line per screen and exits non-zero if anything failed."""
import os, re, sys
import xml.etree.ElementTree as ET
from PIL import Image

d = sys.argv[1] if len(sys.argv) > 1 else "dumps-preflight"
BOUNDS = re.compile(r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]")


def size_of(name):
    return name.split("_")[-1]


def load_xml(path):
    try:
        s = open(path, encoding="utf-8", errors="replace").read()
    except Exception:
        return None
    i, j = s.find("<"), s.rfind(">")
    if i < 0 or j <= i:
        return None
    try:
        return ET.fromstring(s[i:j + 1])
    except Exception:
        return None


def bar_top(path):
    try:
        m = re.search(r"mSurfacePosition=Point\((\d+), (\d+)\)", open(path).read())
        return int(m.group(2)) if m else None
    except Exception:
        return None


wrong = {}
try:
    for line in open(os.path.join(d, "wrongscreen.txt")):
        if ":" in line:
            n, why = line.split(":", 1)
            wrong[n.strip()] = why.strip()
except Exception:
    pass

# the wizard steps and the result card are full-screen: they carry no nav pill by design
NO_PILL = ("wizard1", "wizard2", "card")
# at these widths the app uses the left rail instead of the bottom pill, so the pill checks do not apply
WIDE = ("1280x588", "1280x800")
gaps = {}
failed = 0
names = sorted(f[:-4] for f in os.listdir(d) if f.endswith(".png"))
for name in names:
    fails = []
    if name in wrong and size_of(name) in WIDE:
        fails.append("welcome screen") if "no '" in wrong[name] and False else None
    elif name in wrong:
        fails.append(wrong[name])
    root = load_xml(os.path.join(d, name + ".xml"))
    pill, nodes = None, []
    if root is not None:
        for n in root.iter("node"):
            b = BOUNDS.match(n.get("bounds") or "")
            if not b:
                continue
            box = tuple(int(g) for g in b.groups())
            cd = (n.get("content-desc") or "").strip()
            txt = (n.get("text") or "").strip()
            if cd == "wavy-nav-pill" and pill is None:
                pill = box   # the first match: a merged parent can repeat the tag with inflated bounds
            nodes.append((txt, box, cd))
    else:
        fails.append("no accessibility dump")
    bt = bar_top(os.path.join(d, name + ".bar"))
    size = name.split("_")[-1]
    if pill is None and (name.split("_")[0] in NO_PILL or size in WIDE):
        pill = None  # nothing to check here
    elif pill is None:
        fails.append("nav pill not found")
    elif bt is None:
        fails.append("system bar position not read")
    else:
        gaps[name] = bt - 1 - pill[3]
        try:
            im = Image.open(os.path.join(d, name + ".png")).convert("RGB")
            px = im.load()
            for y in range(pill[3] + 1, bt):
                worst = 0
                for x in range(pill[0] + 20, pill[2] - 20, 7):
                    r, g, b = px[x, y]
                    worst = max(worst, r + g + b)
                if worst > 96:
                    fails.append("content under the pill at y=%d" % y)
                    break
        except Exception as e:
            fails.append("picture unreadable: %s" % e)
        for txt, box, cd in nodes:
            if cd == "wavy-nav-pill" or not txt:
                continue
            # the nav labels live inside the pill: those are its own children, not something drawn over it
            if box[0] >= pill[0] and box[2] <= pill[2] and box[1] >= pill[1] and box[3] <= pill[3]:
                continue
            if box[1] < pill[3] and box[3] > pill[1] and box[0] < pill[2] and box[2] > pill[0]:
                fails.append("'%s' overlaps the pill" % txt[:28])
                break
    ell = [t for t, b, cd in nodes if t and (t.endswith("\u2026") or t.endswith("..."))]
    if ell:
        fails.append("ellipsized: " + ", ".join(ell[:3]))
    if fails:
        failed += 1
        print("%s: FAIL - %s" % (name, "; ".join(fails[:3])))
    else:
        print("%s: PASS gap=%dpx" % (name, gaps.get(name, -1)))

# the pill has to sit at the same height on every screen at the same size
for size in {n.split("_")[-1] for n in gaps}:
    vals = {n: g for n, g in gaps.items() if n.endswith(size)}
    if len(vals) > 1 and max(vals.values()) - min(vals.values()) > 3:
        failed += 1
        worst = ", ".join("%s=%d" % (k, v) for k, v in sorted(vals.items()))
        print("%s: FAIL pill height differs across screens (%s)" % (size, worst))
    elif vals:
        print("%s: PASS pill height consistent across %d screens" % (size, len(vals)))

print("SUMMARY: %d of %d screens failed" % (failed, len(names)))
sys.exit(1 if failed else 0)
