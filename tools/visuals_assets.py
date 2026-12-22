#!/usr/bin/env python3
"""The incursion's newer art, drawn here from noise (original): the meteors' rock (dark scorched basalt, pitted), the
molten cracks that glow through it (a mask, white on black, drawn added in the incursion's heat colour), the plasma of
the bow shock in front of a falling meteor (streaks flowing back), and the dust of an impact's cloud (soft, billowing).

Run this file alone: python3 tools/visuals_assets.py
"""
import math

import numpy as np
from PIL import Image, ImageFilter

import gen_assets as g

TEX = "textures/environment/incursion/"


def _tile_noise(w, h, cells, seed, octaves=4):
    """Smooth noise that tiles over a w x h picture, 0 to 1 (value noise on a wrapping grid, octaves added)."""
    rng = np.random.default_rng(seed)
    out = np.zeros((h, w))
    amp, total = 1.0, 0.0
    for o in range(octaves):
        cx, cy = cells * 2 ** o, max(1, int(cells * 2 ** o * h / w))
        grid = rng.random((cy, cx))
        ys = np.arange(h) / h * cy
        xs = np.arange(w) / w * cx
        y0, x0 = np.floor(ys).astype(int), np.floor(xs).astype(int)
        fy, fx = ys - y0, xs - x0
        fy, fx = fy * fy * (3 - 2 * fy), fx * fx * (3 - 2 * fx)
        a = grid[y0 % cy][:, x0 % cx]
        b = grid[y0 % cy][:, (x0 + 1) % cx]
        c = grid[(y0 + 1) % cy][:, x0 % cx]
        d = grid[(y0 + 1) % cy][:, (x0 + 1) % cx]
        top = a + (b - a) * fx[None, :]
        bot = c + (d - c) * fx[None, :]
        out += amp * (top + (bot - top) * fy[:, None])
        total += amp
        amp *= .5
    return out / total


def _ridged(w, h, cells, seed, octaves=4):
    return 1 - np.abs(_tile_noise(w, h, cells, seed, octaves) * 2 - 1)


def _rgba(rgb, alpha):
    return Image.fromarray(np.dstack([np.clip(rgb, 0, 255), np.clip(alpha, 0, 255)]).astype(np.uint8), "RGBA")


def _shade(height, strength=3.0):
    gx = (np.roll(height, -1, 1) - np.roll(height, 1, 1)) * strength
    gy = (np.roll(height, -1, 0) - np.roll(height, 1, 0)) * strength
    n = np.dstack([-gx, -gy, np.ones_like(height)])
    n /= np.linalg.norm(n, axis=2, keepdims=True)
    l = np.array((-.5, -.6, .8))
    l /= np.linalg.norm(l)
    return np.clip((n * l).sum(2), 0, 1)


def meteor_rock(size=256):
    """The meteors' rock: dark basalt scorched black, lumpy, pitted with vesicles, its high parts paler (tiles)."""
    big = _tile_noise(size, size, 3, 101, 5)
    mid = _tile_noise(size, size, 9, 102, 3)
    # Vesicles: round pits of all sizes, soft-edged (drawn, then blurred)
    rng = np.random.default_rng(103)
    yy, xx = np.mgrid[0:size, 0:size].astype(float)
    pits = np.zeros((size, size))
    for _ in range(140):
        cx, cy, r = rng.random() * size, rng.random() * size, 1 + abs(rng.normal(0, 2.4))
        dx = np.minimum(np.abs(xx - cx), size - np.abs(xx - cx))
        dy = np.minimum(np.abs(yy - cy), size - np.abs(yy - cy))
        pits = np.maximum(pits, np.clip(1 - np.hypot(dx, dy) / r, 0, 1) ** .6)
    height = .6 * big + .3 * mid - .25 * pits
    lit = _shade(height, 5)
    t = np.clip(.2 + .55 * big + .25 * mid, 0, 1)
    base = np.array((26, 22, 22)) + (np.array((96, 84, 78)) - np.array((26, 22, 22))) * t[..., None]
    scorch = np.clip((_tile_noise(size, size, 4, 104, 3) - .45) * 3, 0, 1)
    base = base * (1 - .55 * scorch[..., None])
    rgb = base * (.45 + .75 * lit[..., None])
    rgb = rgb * (1 - .6 * pits[..., None])
    return _rgba(rgb, np.full((size, size), 255))


def meteor_cracks(size=256):
    """The molten cracks glowing through the rock: a branching net, bright at its heart, a soft glow round it (white on
    black, drawn added; tiles)."""
    r1 = np.clip((_ridged(size, size, 4, 111, 5) - .93) / .06, 0, 1)
    r2 = np.clip((_ridged(size, size, 7, 112, 4) - .95) / .04, 0, 1) * .6
    core = np.maximum(r1, r2)
    img = Image.fromarray((core * 255).astype(np.uint8))
    halo = np.asarray(img.filter(ImageFilter.GaussianBlur(4)), float) / 255
    pools = np.clip((_tile_noise(size, size, 6, 113, 3) - .72) / .12, 0, 1) * .35
    v = np.clip(core * 1.0 + halo * .7 + pools, 0, 1)
    c = (v * 255).astype(np.uint8)
    return Image.fromarray(np.dstack([c, c, c, np.full((size, size), 255, np.uint8)]), "RGBA")


def plasma(w=128, h=256):
    """The bow shock's plasma: streaks flowing back along V (U round the cone), brighter at the front (V = 0), torn into
    tongues further back (white on black, drawn added)."""
    u = np.arange(w)[None, :] / w
    v = np.arange(h)[:, None] / h
    streaks = _tile_noise(w, h, 10, 121, 3)
    streaks = np.clip((streaks - .3) * 1.8, 0, 1)
    flow = _tile_noise(w, h, 5, 122, 4)
    front = np.exp(-v * 3.2)
    tongues = np.clip(1 - (v - flow * .7) * 1.6, 0, 1)
    val = np.clip(front * (.55 + .45 * streaks) + .6 * tongues * streaks * (1 - v), 0, 1)
    val = val * (np.sin(u * np.pi * 2 * 0) * 0 + 1)
    c = (val * 255).astype(np.uint8)
    return Image.fromarray(np.dstack([c, c, c, np.full((h, w), 255, np.uint8)]), "RGBA")


def dust(size=128):
    """A puff of an impact's dust: soft, billowing at its edge, clear outside (white; tinted and faded by the game)."""
    yy, xx = np.mgrid[0:size, 0:size].astype(float)
    c = size / 2
    r = np.hypot(xx - c, yy - c) / (size / 2)
    a = np.arctan2(yy - c, xx - c)
    n = _tile_noise(size, size, 6, 131, 4)
    edge = .72 + .18 * np.sin(a * 5 + n * 6) + .1 * n
    alpha = np.clip((edge - r) / .25, 0, 1) ** 1.3 * (.65 + .35 * n)
    shade = 210 + 45 * (n - .5) - 40 * np.clip(r - .4, 0, 1)
    return _rgba(np.dstack([shade] * 3), alpha * 255)


def debris(size=64):
    """A chunk of rock thrown out of a crater, seen flat (a billboard's sprite): jagged, dark, glowing at its edge."""
    yy, xx = np.mgrid[0:size, 0:size].astype(float)
    c = size / 2
    a = np.arctan2(yy - c, xx - c)
    r = np.hypot(xx - c, yy - c) / (size / 2)
    rng = np.random.default_rng(141)
    k = np.zeros_like(a)
    for f in range(3, 9):
        k += rng.normal(0, .12 / f * 3) * np.cos(f * a + rng.random() * 6)
    edge = .7 + k
    inside = r < edge
    rgb = np.dstack([np.full_like(r, 40), np.full_like(r, 34), np.full_like(r, 32)])
    rim = np.clip(1 - np.abs(r - edge * .9) / .12, 0, 1)
    rgb = rgb + np.array((255, 120, 40)) * (rim * .8)[..., None]
    return _rgba(rgb, np.where(inside, 255, 0))


def moon(w=512, h=256):
    """The other world's moon, mapped round a sphere (U round, V pole to pole): grey regolith, dark seas, craters of all
    sizes (a dark floor, a bright raised rim, rays round the youngest)."""
    yy, xx = np.mgrid[0:h, 0:w].astype(float)
    base = _tile_noise(w, h, 4, 151, 5)
    seas = np.clip((_tile_noise(w, h, 3, 152, 4) - .55) / .12, 0, 1)
    height = .4 * base - .2 * seas
    rng = np.random.default_rng(153)
    rays = np.zeros((h, w))
    for k in range(110):
        cx, cy = rng.random() * w, (.08 + .84 * rng.random()) * h
        r = 2 + abs(rng.normal(0, 5 if k > 10 else 12))
        dx = np.minimum(np.abs(xx - cx), w - np.abs(xx - cx)) * .5
        dy = yy - cy
        d = np.hypot(dx, dy) / r
        bowl = np.clip(1 - d * d, 0, 1)
        rim = np.exp(-((d - 1.05) / .35) ** 2)
        height = height - .3 * bowl + .07 * rim
        if k < 3:
            a = np.arctan2(dy, dx)
            rays = np.maximum(rays, np.clip(1 - d / 5, 0, 1) ** 2 * (.5 + .5 * np.cos(a * 11 + k)) ** 4)
    lit = _shade(height, 4)
    t = np.clip(.35 + .55 * base - .45 * seas, 0, 1)
    tone = 55 + 140 * t
    rgb = np.dstack([tone, tone * .97, tone * .93]) * (.6 + .5 * lit[..., None])
    rgb = rgb + 35 * rays[..., None]
    return _rgba(rgb, np.full((h, w), 255))


def main():
    g.save(moon(), TEX + "moon.png")
    g.save(meteor_rock(), TEX + "meteor_rock.png")
    g.save(meteor_cracks(), TEX + "meteor_cracks.png")
    g.save(plasma(), TEX + "plasma.png")
    g.save(dust(), TEX + "dust.png")
    g.save(debris(), TEX + "debris.png")


if __name__ == "__main__":
    main()
