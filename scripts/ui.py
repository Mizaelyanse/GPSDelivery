"""Acha um elemento na tela do emulador e imprime o centro "x y".

Uso: python3 ui.py arquivo.xml texto=ON | desc=Ligar | item=0
"""
import re
import sys
import xml.etree.ElementTree as ET

xml, query = sys.argv[1], sys.argv[2]
kind, _, value = query.partition("=")
root = ET.parse(xml).getroot()


def center(node):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
    return f"{(x1 + x2) // 2} {(y1 + y2) // 2}"


if kind == "item":
    # n-ésima linha da lista (filho de um ListView)
    for parent in root.iter("node"):
        if parent.get("class", "").endswith("ListView"):
            kids = list(parent)
            idx = int(value)
            if idx < len(kids):
                print(center(kids[idx]))
                sys.exit(0)
    sys.exit(1)

for node in root.iter("node"):
    attr = node.get("text" if kind == "texto" else "content-desc", "")
    if attr == value or (kind == "desc" and value in attr):
        print(center(node))
        sys.exit(0)
sys.exit(1)
