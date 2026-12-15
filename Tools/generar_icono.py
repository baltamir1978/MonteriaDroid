#!/usr/bin/env python3
"""Icono del lanzador de Montería: la cuerna de un venado sobre un fondo de monte al atardecer,
con la diana naranja de un puesto entre las cuernas. A sangre completa (icono adaptativo: cada
lanzador recorta su forma) y con el dibujo dentro de la zona segura (el 66 % central).
Necesita Pillow.

    Tools/generar_icono.py

Escribe app/src/main/res/drawable-nodpi/ic_launcher_full.png (432 px = 108 dp a xxxhdpi) y
docs/icono.png (512 px, para el README).
"""

import math
import os

from PIL import Image, ImageDraw, ImageFilter

RAIZ = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
LADO = 432
K = 4  # se dibuja a 4x y se reduce: bordes suaves
S = LADO * K

CREMA = (246, 233, 205, 255)
# El dibujo se hace en dp (0-108) y se encoge hacia el centro para que quepa en la zona segura
# (21-87 dp): de las puntas de la cuerna (16 dp) a la diana (90 dp).
ESCALA, BAJA = 0.74, 1.5


def T(x, y):
    """dp del dibujo → píxeles del lienzo, ya encogido."""
    u = S / 108
    return ((54 + (x - 54) * ESCALA) * u, (54 + BAJA + (y - 54) * ESCALA) * u)
NARANJA = (232, 93, 4, 255)


def fondo():
    """Degradado vertical: cielo de atardecer arriba, monte oscuro abajo, con dos lomas."""
    im = Image.new("RGBA", (S, S))
    arriba, medio, abajo = (233, 160, 92), (120, 120, 70), (30, 52, 30)
    px = im.load()
    for y in range(S):
        t = y / (S - 1)
        if t < 0.55:
            u = t / 0.55
            c = tuple(int(arriba[i] + (medio[i] - arriba[i]) * u) for i in range(3))
        else:
            u = (t - 0.55) / 0.45
            c = tuple(int(medio[i] + (abajo[i] - medio[i]) * u) for i in range(3))
        for x in range(S):
            px[x, y] = c + (255,)
    d = ImageDraw.Draw(im)
    # Dos lomas superpuestas, la de delante más oscura.
    for base, amp, fase, color in ((0.70, 0.06, 0.3, (52, 78, 40, 255)), (0.80, 0.05, 2.0, (34, 54, 30, 255))):
        pts = [(x, S * (base - amp * math.sin(x / S * math.pi * 1.6 + fase))) for x in range(0, S + 1, 8)]
        d.polygon(pts + [(S, S), (0, S)], fill=color)
    return im


def rama(d, p0, p1, ancho):
    d.line([p0, p1], fill=CREMA, width=int(ancho))
    r = ancho / 2
    for x, y in (p0, p1):
        d.ellipse([x - r, y - r, x + r, y + r], fill=CREMA)


def curva(d, pts, ancho0, ancho1):
    ancho0 *= ESCALA
    ancho1 *= ESCALA
    """Un tramo de cuerna: polilínea por `pts` que se va afinando."""
    n = len(pts) - 1
    for i in range(n):
        a = ancho0 + (ancho1 - ancho0) * i / max(1, n - 1)
        rama(d, pts[i], pts[i + 1], a)


def bezier(p0, p1, p2, n=48):
    return [((1 - t) ** 2 * p0[0] + 2 * (1 - t) * t * p1[0] + t * t * p2[0],
             (1 - t) ** 2 * p0[1] + 2 * (1 - t) * t * p1[1] + t * t * p2[1]) for t in (i / n for i in range(n + 1))]


def cuerna(im):
    capa = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(capa)
    u = S / 108  # 1 dp
    cx = S / 2
    for lado in (-1, 1):
        def P(x, y):
            return T(54 + lado * x, y)
        # Vara principal: sale de la base, se abre hacia fuera y vuelve hacia dentro arriba.
        vara = bezier(P(7, 66), P(30, 46), P(20, 20))
        curva(d, vara, 5.2 * u, 2.6 * u)
        # Candiles: luchadera (abajo, hacia delante), segundo y puntas de la corona.
        curva(d, bezier(P(14, 59), P(13, 51), P(7, 47), 10), 3.6 * u, 2.2 * u)
        curva(d, bezier(P(22, 47), P(20, 39), P(13, 35), 10), 3.2 * u, 2.0 * u)
        curva(d, bezier(P(24, 33), P(28, 26), P(31, 21), 10), 2.8 * u, 1.8 * u)
        curva(d, bezier(P(21, 25), P(16, 20), P(14, 16), 10), 2.4 * u, 1.6 * u)
    # Roseta y base: un óvalo que une las dos varas.
    (x0, y0), (x1, y1) = T(45, 63), T(63, 70)
    d.ellipse([x0, y0, x1, y1], fill=CREMA)
    # Sombra suave para despegarla del fondo.
    sombra = capa.split()[3].filter(ImageFilter.GaussianBlur(2.5 * u))
    negro = Image.new("RGBA", (S, S), (10, 20, 10, 0))
    negro.putalpha(sombra.point(lambda a: int(a * 0.55)))
    im.alpha_composite(negro, (int(0.8 * u), int(1.2 * u)))
    im.alpha_composite(capa)


def diana(im):
    d = ImageDraw.Draw(im)
    u = S / 108
    cx, cy = T(54, 79)
    for r, c in ((11.5, CREMA), (9.0, NARANJA), (6.0, CREMA), (3.4, NARANJA)):
        r *= ESCALA * u
        d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=c)


def icono(lado):
    im = fondo()
    cuerna(im)
    diana(im)
    return im.resize((lado, lado), Image.LANCZOS)


def main():
    salida = os.path.join(RAIZ, "app", "src", "main", "res", "drawable-nodpi")
    os.makedirs(salida, exist_ok=True)
    icono(LADO).save(os.path.join(salida, "ic_launcher_full.png"))
    # Para el README, con las esquinas redondeadas como lo enseña un lanzador.
    grande = icono(512)
    mascara = Image.new("L", (512, 512), 0)
    ImageDraw.Draw(mascara).rounded_rectangle([0, 0, 511, 511], radius=112, fill=255)
    grande.putalpha(mascara)
    grande.save(os.path.join(RAIZ, "docs", "icono.png"))


if __name__ == "__main__":
    main()
