import re
import subprocess
import sys
import xml.etree.ElementTree as ET

# Find a node whose text is exactly the label, and print the centre of its bounds as "x y".
# The UI dump is the only honest source of where a row really is: guessing coordinates from a screenshot
# is how a tap lands on the wrong row.
name = sys.argv[1]
xml = ""
try:
    xml = open("/tmp/u.xml", encoding="utf-8", errors="replace").read()
except Exception:
    xml = subprocess.run(["adb", "exec-out", "cat", "/sdcard/u.xml"], capture_output=True, text=True).stdout
# the dump can arrive with a shell banner in front of it: cut to the document itself
i = xml.find("<")
j = xml.rfind(">")
if i >= 0 and j > i:
    xml = xml[i:j + 1]
try:
    root = ET.fromstring(xml)
except Exception:
    sys.exit(1)
for node in root.iter("node"):
    labels = [(node.get("text") or "").strip(), (node.get("content-desc") or "").strip()]
    if name in labels:
        m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
        if m:
            x = (int(m.group(1)) + int(m.group(3))) // 2
            y = (int(m.group(2)) + int(m.group(5))) // 2
            print(f"{x} {y}")
            sys.exit(0)
sys.exit(1)
