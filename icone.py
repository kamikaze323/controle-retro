"""Gera o ícone do app (um controle branco sobre fundo roxo)."""
import os
from PIL import Image, ImageDraw

AQUI = os.path.dirname(os.path.abspath(__file__))


def desenhar(t):
    s = 4  # desenha grande e reduz, para ficar liso
    T = t * s
    im = Image.new("RGBA", (T, T), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    d.rounded_rectangle([0, 0, T - 1, T - 1], radius=T * 0.22, fill=(110, 86, 207, 255))
    # corpo do controle
    d.rounded_rectangle([T * 0.14, T * 0.32, T * 0.86, T * 0.70], radius=T * 0.17, fill="white")
    roxo = (110, 86, 207, 255)
    # direcional
    cx, cy, a, b = T * 0.32, T * 0.51, T * 0.11, T * 0.035
    d.rectangle([cx - a, cy - b, cx + a, cy + b], fill=roxo)
    d.rectangle([cx - b, cy - a, cx + b, cy + a], fill=roxo)
    # botões
    r = T * 0.04
    for (x, y, cor) in [(0.66, 0.43, (229, 72, 77)), (0.74, 0.51, (245, 197, 24)),
                        (0.66, 0.59, (48, 164, 108)), (0.58, 0.51, (62, 123, 250))]:
        d.ellipse([T * x - r, T * y - r, T * x + r, T * y + r], fill=cor)
    return im.resize((t, t), Image.LANCZOS)


for pasta, t in [("mipmap-mdpi", 48), ("mipmap-hdpi", 72), ("mipmap-xhdpi", 96),
                 ("mipmap-xxhdpi", 144), ("mipmap-xxxhdpi", 192)]:
    os.makedirs(os.path.join(AQUI, "res", pasta), exist_ok=True)
    desenhar(t).save(os.path.join(AQUI, "res", pasta, "ic_launcher.png"))
desenhar(512).save(os.path.join(AQUI, "icone-512.png"))
print("ok")
