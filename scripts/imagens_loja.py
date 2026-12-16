"""Monta as imagens da Play Store (1080x1920) a partir de prints do celular.

Uso: python3 scripts/imagens_loja.py PASTA_DOS_PRINTS
Os prints devem se chamar ligado.png, dicas.png e resumo_do_turno.png
(ou os nomes do ramo "prints"). Saída: loja/print_1.png, print_2.png, print_3.png.
Precisa da biblioteca Pillow e da fonte Inter.
"""
import glob
import os
import sys
from PIL import Image, ImageDraw, ImageFont

LARANJA = (252, 92, 1)
BRANCO = (255, 255, 255)
FONTE = "/usr/share/fonts/opentype/inter/Inter-Bold.otf"
ITENS = [
    ("ligado", "Veja de onde vem", "o sinal do GPS"),
    ("dicas", "Dicas para", "melhorar o GPS"),
    ("resumo_do_turno", "Resumo do turno", "ao desligar"),
]


def achar(pasta, nome):
    # Aceita "ligado.png" ou os nomes numerados do ramo prints ("11_ligado.png")
    achados = sorted(glob.glob(os.path.join(pasta, nome + ".png"))) + \
        sorted(glob.glob(os.path.join(pasta, "*_" + nome + ".png")))
    if achados:
        return achados[0]
    raise SystemExit(f"Não achei {nome}.png em {pasta}")


def montar(pasta):
    fnt = ImageFont.truetype(FONTE, 68)
    for i, (nomes, l1, l2) in enumerate(ITENS, 1):
        c = Image.new("RGB", (1080, 1920), LARANJA)
        d = ImageDraw.Draw(c)
        for j, t in enumerate((l1, l2)):
            w = d.textlength(t, font=fnt)
            d.text(((1080 - w) / 2, 90 + j * 84), t, font=fnt, fill=BRANCO)
        s = Image.open(achar(pasta, nomes)).convert("RGB")
        h = 1600
        w = int(s.width * h / s.height)
        s = s.resize((w, h), Image.LANCZOS)
        m = Image.new("L", (w, h), 0)
        ImageDraw.Draw(m).rounded_rectangle((0, 0, w - 1, h - 1), 40, fill=255)
        x, y = (1080 - w) // 2, 300
        d.rounded_rectangle((x - 8, y - 8, x + w + 8, y + h + 8), 48, fill=BRANCO)
        c.paste(s, (x, y), m)
        c.save(f"loja/print_{i}.png")


if __name__ == "__main__":
    montar(sys.argv[1])
