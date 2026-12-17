#!/usr/bin/env python3
"""Pre-flight assertions on the screenshots. Every check here is the kind of bug he has had to photograph for us:
the pill at a different height, text cut with an ellipsis, content under the pill, one control on top of another.
Usage: preflight_check.py <dumps-dir>. Prints one line per screen and exits non-zero if anything failed."""
import os, re, sys
import xml.etree.ElementTree as ET
from PIL import Image

d = sys.argv[1] if len(sys.argv) > 1 else "dumps-preflight"
BOUNDS = re.compile(r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]")
# screens that carry the floating nav pill; the wizard steps and the result card are full-screen pages with no pill
# settings is a full-screen page with no bottom bar by design (Ayush: the navbar goes away when settings opens)
PILL_SCREENS = ("home", "search", "podcasts", "songpage", "miniplayer", "lyricsA", "lyricsB")
# wide screens navigate with the left rail, not the bottom pill, so the pill checks do not apply there
WIDE = ("1280x588", "1280x800")


def size_of(name):
    return name.split("_")[-1]


def screen_of(name):
    return name.rsplit("_", 1)[0]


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


def bar_top(path, screen_h):
    """Top edge of the system navigation bar.

    dumpsys reports the nav bar twice on this image: a real surface position, and a second line that sits at
    (0, 0). Reading the last match took the (0, 0) one and made every gap read -1185 while the pixel check
    silently checked nothing (16 Dec). So: take every y the dump offers, keep the ones in the bottom third of
    the screen, and use the highest of those."""
    try:
        txt = open(path).read()
    except Exception:
        return None
    ys = []
    for m in re.finditer(r"mSurfacePosition=Point\((\d+),\s*(\d+)\)", txt):
        ys.append(int(m.group(2)))
    for m in re.finditer(r"mFrame=\[(-?\d+),\s*(-?\d+)\]\[(-?\d+),\s*(-?\d+)\]", txt):
        ys.append(int(m.group(2)))
    ys = [y for y in ys if screen_h * 0.6 < y <= screen_h]
    return min(ys) if ys else None


wrong = {}
try:
    for line in open(os.path.join(d, "wrongscreen.txt")):
        if ":" in line:
            n, why = line.split(":", 1)
            wrong[n.strip()] = why.strip()
except Exception:
    pass

def bar_band(png_path, bt, h):
    """The pixels of the system navigation bar, as grey levels."""
    try:
        im = Image.open(png_path).convert("L")
        px = im.load()
        return [[px[x, y] for x in range(im.size[0])] for y in range(bt + 2, h)]
    except Exception:
        return None


def bar_reference(d, size, h):
    """The bar as it looks on a screen with nothing behind it. Home is captured first and its bar is the system's own."""
    ref_png = os.path.join(d, "home_" + size + ".png")
    ref_bar = os.path.join(d, "home_" + size + ".bar")
    bt = bar_top(ref_bar, h) if os.path.exists(ref_bar) else None
    return bar_band(ref_png, bt, h) if bt is not None else None


def over_bar(png_path, ref, bt, h):
    """Share of the bar's pixels that differ from the clean bar: anything above a hair means app content is drawn over
    the system bar. The equalizer's frequency labels sat right across it while their text nodes reported bounds above the
    bar, so a rectangle test on the tree could not see it and a pixel comparison can (main, 17 Dec)."""
    if ref is None or bt is None:
        return None
    band = bar_band(png_path, bt, h)
    if band is None:
        return None
    # The system draws its own buttons on the bar and shades them differently from screen to screen: home came back
    # with them at grey 102 and settings at 141 on 17 Dec, which made twenty screens look like app content drawn over
    # the bar. Only the bar's empty surface is compared, so a button's own shading cannot fail a screen while anything
    # the app draws across the bar still can.
    fill = {}
    for row in ref:
        for v in row:
            fill[v] = fill.get(v, 0) + 1
    if not fill:
        return None
    bar_fill = max(fill.items(), key=lambda kv: kv[1])[0]
    diff = total = 0
    for y in range(min(len(band), len(ref))):
        row, ref_row = band[y], ref[y]
        for x in range(0, min(len(row), len(ref_row)), 2):
            if abs(ref_row[x] - bar_fill) > 6:
                continue   # one of the system's own buttons, not empty bar
            total += 1
            if abs(row[x] - ref_row[x]) > 10:
                diff += 1
    return (100.0 * diff / total) if total else None


def edge_sliver(png_path):
    """A stray 1-2px vertical line hugging a screen edge, as on the player where a thin white line sits under the header
    (main, 17 Dec). Looks for a run of at least 24 rows where the outermost columns are much brighter than the same row a
    few pixels in, which is what a sliver looks like and what a page background, a cover or the system bar do not."""
    try:
        im = Image.open(png_path).convert("L")
        px = im.load()
        w, h = im.size
        for x, inward in ((0, 6), (1, 6), (2, 7), (w - 1, w - 7), (w - 2, w - 7), (w - 3, w - 8)):
            run = 0
            for y in range(h):
                if px[x, y] - px[inward, y] > 40:
                    run += 1
                    if run >= 24:
                        return (x, y - run + 1, y)
                else:
                    run = 0
    except Exception:
        return None
    return None


gaps = {}
bar_refs = {}
failed = 0
names = sorted(f[:-4] for f in os.listdir(d) if f.endswith(".png"))
for name in names:
    fails = []
    if name in wrong:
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
    size = size_of(name)
    scr = screen_of(name)
    try:
        im = Image.open(os.path.join(d, name + ".png")).convert("RGB")
        px = im.load()
        W, H = im.size
    except Exception as e:
        im, px, W, H = None, None, 0, 0
        fails.append("picture unreadable: %s" % e)
    bt = bar_top(os.path.join(d, name + ".bar"), H) if H else None
    if bt is not None and W:
        size_key = "%dx%d" % (W, H)
        if size_key not in bar_refs:
            bar_refs[size_key] = bar_reference(d, size_key, H)
        share = over_bar(os.path.join(d, name + ".png"), bar_refs[size_key], bt, H)
        if share is not None and share > 0.1:
            fails.append("%.2f%% of the navigation bar has app content drawn over it" % share)
        sliver = edge_sliver(os.path.join(d, name + ".png"))
        if sliver is not None:
            fails.append("a %dpx sliver is drawn at the screen edge, column %d, rows %d to %d" % (1, sliver[0], sliver[1], sliver[2]))

    if scr == "queue":
            # The queue is a full-height view inside the player, not a bottom sheet, so the sheet geometry below does not
            # describe it. It used to be judged by a "wavy-sheet" tag it never had, which failed a screen that was
            # perfectly correct on every size (16 Dec).
            if not any(cd == "wavy-queue" for tx, b, cd in nodes):
                fails.append("the queue is not on screen")
            if not any(tx == "Playing Next" for tx, b, cd in nodes):
                fails.append("no 'Playing Next' heading")
            # The queue used to be drawn over a see-through panel, so the player's own header showed through it and the
            # track title appeared twice, one over the other (Ayush spotted it in the queue screenshot, 16 Dec). One
            # title on screen is the rule.
            titles = [b for tx, b, cd in nodes if tx.strip().lower() == "ashke"]
            if not titles:
                fails.append("no track title on the queue")
            # Two titles are correct here (the now-playing header and the row itself). What is not correct is two of
            # them drawn on top of each other, which is what the see-through panel produced (16 Dec).
            for i in range(len(titles)):
                for j in range(i + 1, len(titles)):
                    a, b2 = titles[i], titles[j]
                    if a[0] < b2[2] and b2[0] < a[2] and a[1] < b2[3] and b2[1] < a[3]:
                        fails.append("two track titles are drawn over each other")
                        break
    elif scr == "equalizer":
            # Text that is cut by its container does not show up in the bounds: the node keeps its own box and the parent
            # clips it. What does show up is the width. "500 Hz" arrived 17px wide next to "250 Hz" at 74px, so a label
            # narrower than a third of what its own character count needs is being clipped (calibrated on the 84 dumps
            # of the 84/84 gate, 17 Dec: one true hit here, and the same rule on every screen flags 23 screens of which
            # most are content hidden behind an overlay, so it stays scoped to this page until it can see z-order).
            widths = [((b[2] - b[0]) / len(tx)) for tx, b, cd in nodes if tx and (b[2] - b[0]) > 0 and len(tx) >= 3]
            if widths:
                med = sorted(widths)[len(widths) // 2]
                for tx, b, cd in nodes:
                    if not tx or len(tx) < 4 or (b[2] - b[0]) <= 0:
                        continue
                    if (b[2] - b[0]) < 0.35 * len(tx) * med:
                        fails.append("the label \"%s\" is cut to %dpx" % (tx[:24], b[2] - b[0]))
                        break
            # The player-options sheet carries "wavy-sheet" too, so asking for that let a capture of the options sheet
            # pass as the equalizer. The page has its own marker now (16 Dec).
            if not any(cd == "wavy-equalizer" for tx, b, cd in nodes):
                fails.append("the equalizer page is not on screen")
    elif scr in ("songmenu", "songmenu_end", "playeroptions", "langsheet"):
            # Each sheet carries its own marker. They all used to say "wavy-sheet", so a capture of the player-options
            # sheet could be counted as the language sheet or the equalizer and prove nothing (16 Dec).
            want = {"songmenu": "wavy-song-sheet", "songmenu_end": "wavy-song-sheet",
                    "playeroptions": "wavy-player-options", "langsheet": "wavy-lang-sheet"}.get(scr)
            if want and not any(cd == want for tx, b, cd in nodes):
                fails.append("this is not the %s sheet" % scr)
            # The song menu has to open part-way with its handle in view, and its last row has to be reachable above the
            # system bar. Ayush photographed it slamming open to full height with the last row cut off (16 Dec).
            sheet = next((b for tx, b, cd in nodes if cd in ("wavy-song-sheet", "wavy-player-options", "wavy-lang-sheet")), None)
            handle = next((b for tx, b, cd in nodes if cd == "wavy-sheet-handle"), None)
            if sheet is None:
                fails.append("the song sheet is not on screen")
            else:
                if handle is None:
                    fails.append("no drag handle")
                elif handle[3] <= sheet[1]:
                    fails.append("the handle is outside the sheet")
                if sheet[1] < H * 0.18:
                    fails.append("the sheet opens at the top of the screen (y=%d of %d), not part-way" % (sheet[1], H))
                if bt is None:
                    fails.append("system bar position not read")
                else:
                    rows = [b for tx, b, cd in nodes if tx and cd not in ("wavy-song-sheet", "wavy-sheet") and b[1] >= sheet[1] and b[3] <= H]
                    if scr in ("songmenu_end", "playeroptions", "langsheet"):
                        low = max((b[3] for b in rows), default=0)
                        if low > bt:
                            fails.append("the last row still ends at y=%d, under the system bar at %d" % (low, bt))
    elif scr == "home":
            if not any(cd == "wavy-home" for tx, b, cd in nodes):
                fails.append("this is not the Home screen")
    elif scr == "search":
            if not any(cd == "wavy-search-page" for tx, b, cd in nodes):
                fails.append("the search field is not on screen")
    elif scr in ("player", "playerc", "playerm"):
            # the label reads "Now playing" since 17 Dec; the old wording is still accepted so an older build's
            # captures are not failed for a rename
            if not any(tx.strip().lower().startswith("now playing") or tx.strip().lower().startswith("playing from") for tx, b, cd in nodes):
                fails.append("the player header is not on screen")
    elif px is not None and pill is not None:
        if scr in PILL_SCREENS and size not in WIDE:
            if bt is None:
                fails.append("system bar position not read")
            else:
                gaps[name] = bt - pill[3]   # 0 means the pill ends exactly where the system bar starts
                for y in range(pill[3] + 1, bt):
                    worst = 0
                    for x in range(pill[0] + 20, pill[2] - 20, 7):
                        r, g, b = px[x, y]
                        worst = max(worst, r + g + b)
                    if worst > 96:
                        fails.append("content under the pill at y=%d" % y)
                        break
            for txt, box, cd in nodes:
                if cd == "wavy-nav-pill" or not txt:
                    continue
                # the nav labels live inside the pill: those are its own children, not something drawn over it
                if box[0] >= pill[0] and box[2] <= pill[2] and box[1] >= pill[1] and box[3] <= pill[3]:
                    continue
                if box[1] < pill[3] and box[3] > pill[1] and box[0] < pill[2] and box[2] > pill[0]:
                    fails.append("'%s' overlaps the pill" % txt[:28])
                    break
        elif scr == "card":
            # the result card is a full-screen page: nothing it draws may sit in the band the pill occupies on the
            # pages around it. Checked on pixels, because the page underneath it still reports its own nodes and
            # those made the node check blame a hidden "Add to Playlist" row (16 Dec).
            top = pill[1] + 4
            for y in range(top, min(pill[3], H - 1), 3):
                worst = 0
                for x in range(40, W - 40, 7):
                    r, g, b = px[x, y]
                    worst = max(worst, r + g + b)
                if worst > 96:
                    fails.append("card drawn under the pill at y=%d" % y)
                    break
    elif scr in PILL_SCREENS and size not in WIDE:
        fails.append("nav pill not found")

    ell = [t for t, b, cd in nodes if t and (t.endswith("\u2026") or t.endswith("..."))]
    if ell:
        fails.append("ellipsized: " + ", ".join(ell[:3]))
    if fails:
        failed += 1
        print("%s: FAIL - %s" % (name, "; ".join(fails[:3])))
    else:
        print("%s: PASS gap=%dpx" % (name, gaps.get(name, -1)))

# one lyric document at a time. Ayush photographed two documents on one screen, so the fixture pages have to prove the
# opposite: the alpha page shows alpha and never beta, the beta page shows beta and never alpha, at every size.
def page_text(name):
    root = load_xml(os.path.join(d, name + ".xml"))
    if root is None:
        return ""
    return " ".join((n.get("text") or "") for n in root.iter("node")).lower()


for size in sorted({n.split("_")[-1] for n in names if n.startswith("lyricsA_")}):
    a, b = page_text("lyricsA_" + size), page_text("lyricsB_" + size)
    if not a or not b:
        continue
    bad = []
    if "alpha" not in a:
        fails_a = "the first lyric document did not render"
        bad.append("lyricsA_" + size + ": " + fails_a)
    if "beta" not in b:
        bad.append("lyricsB_" + size + ": the second lyric document did not render")
    if "beta" in a:
        bad.append("lyricsA_" + size + ": the second document's line is on screen with the first")
    if "alpha" in b:
        bad.append("lyricsB_" + size + ": a line from the first document survived the second loading")
    for line in bad:
        failed += 1
        print(line)
if any(n.startswith("lyricsA_") for n in names):
    print("lyrics: one document at a time checked at every size")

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
