#!/usr/bin/env python3
"""The incursion's art, its film grade and its sound (all original, made here from noise and maths):

- the other world, an Earth that is not ours, mapped round a sphere (U round it, V from the north pole down): its day
  side (seas deep to shelf, continents by latitude and rain, relief shaded, snowy ranges, ice caps), its night side (the
  lights of its cities along coasts and plains), its clouds (cyclones, storm tracks); each at two sizes, the small one
  for while it is far (no shimmer);
- our own sky going wrong: a storm layer (tiling, its density and the rim the light catches), the halo of the other
  world's air, a lens flare's discs, the shock wave's ring;
- the film grade laid over the screen while it lasts (shaders/post + program: a filmic curve, cold shadows, warm lights,
  washed colour, a bloom of the bright parts, chromatic fringes, vignette, grain, the white of the impact);
- the sound: a drone of the two worlds grinding (looped), the "braam" of each step closer, quakes, the sky cracking,
  thunder, the rush before the impact, the impact, the ringing in the ears after.

Run this file alone (python3 tools/incursion_assets.py). Needs ffmpeg with libvorbis for the sounds.
"""
import json
import math
import os
import subprocess
import tempfile
import wave

import numpy as np
from PIL import Image

import gen_assets as g

TEX = "textures/environment/incursion/"


# ================================================================================================ noise

def _hash(ix, iy, iz, seed):
    n = (ix * 73856093) ^ (iy * 19349663) ^ (iz * 83492791) ^ (seed * 2654435761)
    n = n & 0xFFFFFFFF
    n ^= n >> 13
    n = (n * 0x5BD1E995) & 0xFFFFFFFF
    n ^= n >> 15
    return (n & 0xFFFFFF) / 16777216.0


def noise3(x, y, z, seed):
    """Smooth value noise in 3D, 0 to 1."""
    ix, iy, iz = np.floor(x).astype(np.int64), np.floor(y).astype(np.int64), np.floor(z).astype(np.int64)
    fx, fy, fz = x - ix, y - iy, z - iz
    fx, fy, fz = fx * fx * (3 - 2 * fx), fy * fy * (3 - 2 * fy), fz * fz * (3 - 2 * fz)
    out = 0.0
    for a in (0, 1):
        wx = fx if a else 1 - fx
        for b in (0, 1):
            wy = fy if b else 1 - fy
            for c in (0, 1):
                wz = fz if c else 1 - fz
                out = out + wx * wy * wz * _hash(ix + a, iy + b, iz + c, seed)
    return out


def fbm3(p, octaves, seed, freq=1.0, gain=.5):
    x, y, z = p
    out, amp, total = 0.0, 1.0, 0.0
    for o in range(octaves):
        out = out + amp * noise3(x * freq + 17.3 * o, y * freq - 9.1 * o, z * freq + 3.7 * o, seed + o)
        total += amp
        amp *= gain
        freq *= 2.03
    return out / total


def ridged3(p, octaves, seed, freq=1.0):
    x, y, z = p
    out, amp, total = 0.0, 1.0, 0.0
    for o in range(octaves):
        n = noise3(x * freq + 5.1 * o, y * freq + 2.3 * o, z * freq - 7.7 * o, seed + 31 * o)
        out = out + amp * (1 - np.abs(2 * n - 1)) ** 2
        total += amp
        amp *= .5
        freq *= 2.1
    return out / total


def sphere(w, h):
    """The unit vectors of a w x h map of a sphere, row 0 at the north pole, as the game wraps it."""
    th = np.pi * (np.arange(h) + .5) / h
    ph = 2 * np.pi * (np.arange(w) + .5) / w
    th, ph = np.meshgrid(th, ph, indexing="ij")
    return np.sin(th) * np.cos(ph), np.cos(th), np.sin(th) * np.sin(ph)


def smooth(a, b, x):
    t = np.clip((x - a) / (b - a), 0, 1)
    return t * t * (3 - 2 * t)


def blur_wrap(a, r):
    """A box blur that wraps left to right (a sphere's map), r passes of 3."""
    for _ in range(r):
        a = (np.roll(a, 1, 1) + a + np.roll(a, -1, 1)) / 3
        a = (np.vstack([a[:1], a[:-1]]) + a + np.vstack([a[1:], a[-1:]])) / 3
    return a


# ================================================================================================ the other world

DATA = os.path.join(os.path.dirname(os.path.abspath(__file__)), "data", "earth")


def _mask(name, w, h):
    """A Natural Earth mask (public domain, rasterised into tools/data/earth), turned to the game's way round: the
    game wraps a sphere's map the other way about, so each map is flipped east to west to read the right way."""
    img = Image.open(os.path.join(DATA, name + ".png")).convert("L").resize((w, h), Image.BILINEAR)
    return np.fliplr(np.asarray(img).astype(float) / 255)


def world_maps(w, h):
    """Its day side, its night lights and its clouds, each w x h: an Earth, with our continents (from Natural Earth),
    seen from space."""
    x, y, z = sphere(w, h)
    latitude = np.degrees(np.arcsin(np.clip(y, -1, 1)))
    lat = np.abs(latitude)
    land = _mask("land", w, h)
    lakes = _mask("lakes", w, h) * land
    ice = _mask("glaciers", w, h)
    ranges = blur_wrap(_mask("ranges", w, h), 2)
    deserts = blur_wrap(_mask("deserts", w, h), 6)
    plateaus = blur_wrap(_mask("plateaus", w, h), 4)
    tundra = blur_wrap(_mask("tundra", w, h), 4)
    detail = fbm3((x * 26, y * 26, z * 26), 5, 450)
    broad = fbm3((x * 4, y * 4, z * 4), 4, 451)

    # How far inland, how dry (the desert belts, the hearts of continents, the deserts themselves)
    inland = blur_wrap(land, 24)
    belt = np.exp(-((lat - 24) / 10) ** 2)
    dry = np.clip(deserts * 1.1 + belt * smooth(.55, .95, inland) * .9 + plateaus * .15 + (broad - .5) * .3, 0, 1)
    dry = np.where(lat > 52, dry * .2, dry)

    def lerp(a, b, t):
        return a + (np.array(b, float) - a) * np.clip(t, 0, 1)[..., None]

    # The green of each latitude, then drier towards savanna, steppe and sand
    col = np.zeros((h, w, 3)) + np.array([22, 52, 20], float)                 # rainforest
    col = lerp(col, (42, 66, 30), smooth(12, 26, lat))                       # temperate forest
    col = lerp(col, (34, 50, 32), smooth(45, 55, lat))                       # boreal forest
    col = lerp(col, (104, 98, 80), smooth(62, 70, lat))                      # tundra
    col = lerp(col, (104, 98, 80), tundra)
    savanna = np.where(lat < 30, 1.0, 0.0)
    col = lerp(col, (128, 118, 66), smooth(.25, .5, dry) * savanna)
    col = lerp(col, (138, 128, 94), smooth(.25, .5, dry) * (1 - savanna))
    sand = lerp(np.zeros((h, w, 3)) + np.array([212, 176, 122], float), (186, 116, 74),
                smooth(.55, .7, fbm3((x * 5, y * 5, z * 5), 3, 452)))
    sand = sand * (.82 + .3 * fbm3((x * 60, y * 60, z * 60), 3, 454)[..., None])
    stony = smooth(.55, .7, fbm3((x * 12, y * 12, z * 12), 4, 455))
    sand = lerp(sand, (150, 120, 92), stony * .6)
    col = col + (sand - col) * smooth(.5, .85, dry)[..., None]
    col = col * (.84 + .3 * detail[..., None]) * (.92 + .16 * broad[..., None])
    # The ranges: rock, ridged, with snow on their tops (more of it the farther from the equator)
    ridge = ridged3((x * 30, y * 30, z * 30), 4, 420)
    rock = np.array([100, 90, 78], float) * (.85 + .3 * ridge[..., None])
    col = col + (rock - col) * (smooth(.2, .8, ranges) * .55)[..., None]
    snow = smooth(.7, .9, ridge * ranges * .9 + smooth(30, 60, lat) * .3 * ranges)
    col = col + (np.array([236, 240, 245], float) - col) * snow[..., None]
    # Relief catching the light from the north west on the ranges and plateaus
    rel = ridge * (ranges + plateaus * .5)
    gx = np.roll(rel, -1, 1) - np.roll(rel, 1, 1)
    gy = np.vstack([rel[1:], rel[-1:]]) - np.vstack([rel[:1], rel[:-1]])
    col = col * np.clip(1 + (-gx * .9 - gy * .6) * 2.2, .82, 1.15)[..., None]
    # Ice sheets and glaciers, lakes
    col = col + (np.array([238, 242, 248], float) * (.94 + .06 * detail[..., None]) - col) * smooth(.2, .6, ice)[..., None]
    col = col + (np.array([22, 42, 70], float) - col) * smooth(.3, .7, lakes)[..., None]

    # The seas: deep navy, turquoise over the shelves near the coasts, sea ice at the poles
    shelf = blur_wrap(land, 2) * smooth(.45, .7, fbm3((x * 7, y * 7, z * 7), 3, 453))
    sea = np.zeros((h, w, 3)) + np.array([8, 22, 56], float)
    sea = lerp(sea, (14, 38, 80), smooth(.35, .7, broad))
    sea = lerp(sea, (26, 78, 112), smooth(.1, .55, shelf) * .8)
    sea = sea * (.94 + .12 * detail[..., None])
    pack = smooth(70, 78, lat) * (latitude > 0) + smooth(62, 70, lat) * (latitude < 0)
    pack = pack * smooth(.35, .6, broad + .25)
    sea = lerp(sea, (214, 226, 236), pack)
    a = smooth(.35, .65, land)[..., None]
    day = np.clip(col * a + sea * (1 - a), 0, 255).astype(np.uint8)

    # Night: the cities (Natural Earth's, each by its size) and the towns round them along the coasts and plains
    with open(os.path.join(DATA, "cities.json"), encoding="utf-8") as f:
        cities = json.load(f)
    point = np.zeros((h, w))
    for la, lo, pop in cities:
        cx = int((1 - (lo + 180) / 360) * w) % w                 # flipped as the maps are
        cy = int(np.clip((90 - la) / 180 * h, 0, h - 1))
        point[cy, cx] += max(pop, 20000) ** .5
    spread = blur_wrap(point, 8)
    spread = spread / (spread.max() + 1e-9)
    near = blur_wrap(point, 2)
    near = near / (near.max() + 1e-9)
    sparks = fbm3((x * 160, y * 160, z * 160), 2, 480)
    towns = np.clip((sparks - .62) * 5, 0, 1) * smooth(.004, .08, spread) * land * (1 - dry * .7)
    lights = np.clip(towns * .9 + smooth(.0, .25, near) * 1.4 + smooth(.02, .3, spread) * .25 * land, 0, 1)
    night = np.zeros((h, w, 4), np.uint8)
    warmth = .6 + .4 * fbm3((x * 30, y * 30, z * 30), 2, 495)
    night[..., 0] = 255
    night[..., 1] = (150 + 70 * warmth).astype(np.uint8)
    night[..., 2] = (70 + 80 * warmth).astype(np.uint8)
    night[..., 3] = (lights * 255).astype(np.uint8)
    night[night[..., 3] == 0] = 0                       # where it is dark, nothing (and a far smaller file)

    # Clouds: storm tracks and a band at the equator, wound into cyclones
    cx, cy, cz = x.copy(), y.copy(), z.copy()
    rng = np.random.default_rng(500)
    for k in range(7):
        la = rng.uniform(.15, .6) * rng.choice([-1, 1])
        lo = rng.uniform(0, 2 * np.pi)
        c = np.array([math.cos(la) * math.cos(lo), math.sin(la), math.cos(la) * math.sin(lo)])
        d = np.sqrt((cx - c[0]) ** 2 + (cy - c[1]) ** 2 + (cz - c[2]) ** 2)
        ang = (1.4 if la > 0 else -1.4) * np.clip(1 - d / .32, 0, 1) ** 1.5
        # Turn the point round the cyclone's axis by ang (Rodrigues)
        dot = cx * c[0] + cy * c[1] + cz * c[2]
        crx, cry, crz = c[1] * cz - c[2] * cy, c[2] * cx - c[0] * cz, c[0] * cy - c[1] * cx
        ca, sa = np.cos(ang), np.sin(ang)
        cx, cy, cz = (cx * ca + crx * sa + c[0] * dot * (1 - ca), cy * ca + cry * sa + c[1] * dot * (1 - ca),
                      cz * ca + crz * sa + c[2] * dot * (1 - ca))
    cw = [fbm3((cx * 2, cy * 2, cz * 2), 3, 510 + k) - .5 for k in range(3)]
    cq = (cx * 1.0 + .35 * cw[0], cy * 2.6 + .35 * cw[1], cz * 1.0 + .35 * cw[2])     # stretched east-west
    dens = fbm3(cq, 8, 520, 2.4)
    lat01 = np.abs(y)
    band = .06 * np.exp(-(y / .08) ** 2) + .12 * np.exp(-((lat01 - .72) / .15) ** 2) - .1 * np.exp(-((lat01 - .4) / .12) ** 2)
    a = smooth(.43, .68, dens + band)
    a = a * (.75 + .25 * fbm3((x * 40, y * 40, z * 40), 2, 530))
    clouds = np.zeros((h, w, 4), np.uint8)
    clouds[..., :3] = 248
    clouds[..., 3] = (np.clip(a, 0, 1) * 240).astype(np.uint8)
    return Image.fromarray(day, "RGB"), Image.fromarray(night, "RGBA"), Image.fromarray(clouds, "RGBA")


# ================================================================================================ our sky

def tile_noise(n, octaves, seed, base):
    """Fractal noise on an n x n tile that repeats both ways."""
    out, amp, total = np.zeros((n, n)), 1.0, 0.0
    for o in range(octaves):
        cells = base * 2 ** o
        rng = np.random.default_rng(seed + o)
        grid = rng.random((cells, cells))
        t = np.arange(n) * cells / n
        i0 = t.astype(int)
        f = t - i0
        f = f * f * (3 - 2 * f)
        i1 = (i0 + 1) % cells
        a = grid[i0][:, i0] * (1 - f)[None, :] + grid[i0][:, i1] * f[None, :]
        b = grid[i1][:, i0] * (1 - f)[None, :] + grid[i1][:, i1] * f[None, :]
        out += amp * (a * (1 - f)[:, None] + b * f[:, None])
        total += amp
        amp *= .5
    return out / total


def storm_textures():
    """The storm over our sky: its density (white, alpha), and the rims of its clouds where light catches them."""
    n = 512
    d = tile_noise(n, 7, 600, 4)
    warp = tile_noise(n, 3, 610, 2)
    d = np.roll(d, (warp * 40).astype(int)[0, 0], 0) * .7 + d * .3
    a = smooth(.42, .72, d)
    body = np.zeros((n, n, 4), np.uint8)
    body[..., :3] = 255
    body[..., 3] = (a * 235).astype(np.uint8)
    gx = np.roll(a, -2, 1) - np.roll(a, 2, 1)
    gy = np.roll(a, -2, 0) - np.roll(a, 2, 0)
    rim = np.clip(np.sqrt(gx * gx + gy * gy) * 3.2, 0, 1) * smooth(.05, .5, a) * (1 - smooth(.7, 1, a))
    rim = np.clip(rim + rim * (tile_noise(n, 3, 620, 8) - .5), 0, 1)
    edge = np.zeros((n, n, 4), np.uint8)
    edge[..., :3] = 255
    edge[..., 3] = (rim * 255).astype(np.uint8)
    return Image.fromarray(body, "RGBA"), Image.fromarray(edge, "RGBA")


def radial(n, f):
    y, x = np.mgrid[0:n, 0:n]
    d = np.hypot(x - n / 2 + .5, y - n / 2 + .5) / (n / 2)
    a = np.clip(f(d), 0, 1)
    img = np.zeros((n, n, 4), np.uint8)
    img[..., :3] = 255
    img[..., 3] = (a * 255).astype(np.uint8)
    return Image.fromarray(img, "RGBA")


def halo():
    """The other world's air seen round its edge: a bright thin ring at 0.625 of the half size, a soft glow beyond."""
    return radial(256, lambda d: np.exp(-((d - .625) / .045) ** 2) + np.clip(1 - (d - .625) / .37, 0, 1) ** 2 * (d > .625) * .6)


def flare():
    """A lens flare's disc: soft, a little brighter at its rim."""
    return radial(128, lambda d: (1 - smooth(.8, 1, d)) * (.35 + .65 * smooth(.5, .95, d)))


def glow():
    return radial(128, lambda d: np.clip(1 - d, 0, 1) ** 2.2)


def shock():
    """The shock wave's ring."""
    return radial(256, lambda d: np.exp(-((d - .9) / .05) ** 2) + .35 * np.exp(-((d - .8) / .12) ** 2))


# ================================================================================================ the film's extra art

def lava_map(w, h):
    """The other world's crust splitting as it comes: long rifts running across it like plates breaking apart, with
    finer cracks branching off them (white-hot in their hearts, orange to red at their edges), on alpha."""
    x, y, z = sphere(w, h)
    warp = [fbm3((x * 2.2, y * 2.2, z * 2.2), 3, 905 + k) - .5 for k in range(3)]
    q = (x * 2.4 + warp[0] * 1.2, y * 2.4 + warp[1] * 1.2, z * 2.4 + warp[2] * 1.2)
    n1 = noise3(q[0], q[1], q[2], 900)
    plates = 1 - np.abs(2 * n1 - 1)                       # one octave: long, continuous lines
    n2 = noise3(q[0] * 2.7 + 9, q[1] * 2.7 - 4, q[2] * 2.7 + 2, 901)
    branches = 1 - np.abs(2 * n2 - 1)
    jag = fbm3((x * 40, y * 40, z * 40), 2, 902)
    rift = smooth(.955, .99, plates + (jag - .5) * .03)
    small = smooth(.975, .995, branches + (jag - .5) * .02) * smooth(.8, .95, plates)
    core = np.clip(rift + small * .8, 0, 1)
    glow = np.clip(blur_wrap(core, 4) * 2.2, 0, 1)
    a = np.clip(core + glow * .6, 0, 1)
    img = np.zeros((h, w, 4), np.uint8)
    img[..., 0] = 255
    img[..., 1] = (70 + 170 * core).astype(np.uint8)
    img[..., 2] = (15 + 140 * core ** 2).astype(np.uint8)
    img[..., 3] = (a * 255).astype(np.uint8)
    img[img[..., 3] == 0] = 0
    return Image.fromarray(img, "RGBA")


def fire_map(w, h):
    """Its cities burning: great fires round its cities (the same as its lights), smoke-red at their edges, on alpha."""
    x, y, z = sphere(w, h)
    with open(os.path.join(DATA, "cities.json"), encoding="utf-8") as f:
        cities = json.load(f)
    point = np.zeros((h, w))
    for la, lo, pop in cities:
        cx = int((1 - (lo + 180) / 360) * w) % w
        cy = int(np.clip((90 - la) / 180 * h, 0, h - 1))
        point[cy, cx] += max(pop, 20000) ** .45
    spread = blur_wrap(point, 4)
    spread = spread / (spread.max() + 1e-9)
    flicker = fbm3((x * 60, y * 60, z * 60), 3, 920)
    burn = np.clip(smooth(.01, .2, spread) * (.4 + .9 * flicker), 0, 1) * _mask("land", w, h)
    img = np.zeros((h, w, 4), np.uint8)
    img[..., 0] = 255
    img[..., 1] = (60 + 140 * burn).astype(np.uint8)
    img[..., 2] = (10 + 50 * burn).astype(np.uint8)
    img[..., 3] = (burn * 255).astype(np.uint8)
    img[img[..., 3] == 0] = 0
    return Image.fromarray(img, "RGBA")


def other_sky():
    """The other universe's sky, seen through the tears in ours: a deep nebula (violet, magenta, teal) and its stars."""
    n = 512
    a = tile_noise(n, 7, 930, 3)
    b = tile_noise(n, 6, 931, 5)
    c = tile_noise(n, 5, 932, 2)
    img = np.zeros((n, n, 3))
    img += np.array([10, 4, 26])
    img += np.array([120, 30, 160]) * smooth(.45, .85, a)[..., None]
    img += np.array([220, 60, 140]) * smooth(.6, .9, b)[..., None] * .7
    img += np.array([30, 170, 190]) * smooth(.55, .85, c)[..., None] * .6
    rng = np.random.default_rng(933)
    for _ in range(900):
        sx, sy = rng.integers(0, n, 2)
        v = rng.uniform(.3, 1) ** 3
        img[sy, sx] += 255 * v
        if v > .5:
            for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                img[(sy + dy) % n, (sx + dx) % n] += 120 * v
    return Image.fromarray(np.clip(img, 0, 255).astype(np.uint8), "RGB").convert("RGBA")


def streamer():
    """Air and water torn off the other world: long wisps (U across, V along, repeating along V)."""
    w, h = 128, 512
    d = np.zeros((h, w))
    rng = np.random.default_rng(940)
    for k in range(5):
        cells_x, cells_y = 4 * 2 ** k, 2 * 2 ** k
        grid = rng.random((cells_y, cells_x + 1))
        grid[:, -1] = grid[:, 0]
        ty = np.arange(h) * cells_y / h
        tx = np.arange(w) * cells_x / w
        iy, ix = ty.astype(int), tx.astype(int)
        fy, fx = ty - iy, tx - ix
        fy, fx = fy * fy * (3 - 2 * fy), fx * fx * (3 - 2 * fx)
        iy1 = (iy + 1) % cells_y
        a1 = grid[iy][:, ix] * (1 - fx) + grid[iy][:, ix + 1] * fx
        b1 = grid[iy1][:, ix] * (1 - fx) + grid[iy1][:, ix + 1] * fx
        d += (a1 * (1 - fy)[:, None] + b1 * fy[:, None]) * .5 ** k
    d /= d.max()
    across = np.abs(np.linspace(-1, 1, w))[None, :]
    a = smooth(.45, .8, d) * (1 - smooth(.55, 1, across))
    img = np.zeros((h, w, 4), np.uint8)
    img[..., :3] = 255
    img[..., 3] = (a * 255).astype(np.uint8)
    return Image.fromarray(img, "RGBA")


def glass_crack():
    """The screen breaking at the impact: cracks running out from a point, rings round it (white lines, dark edges)."""
    w, h = 1024, 576
    img = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    from PIL import ImageDraw
    d = ImageDraw.Draw(img)
    rng = np.random.default_rng(950)
    cx, cy = w * .58, h * .44
    for k in range(26):
        ang = k / 26 * 2 * np.pi + rng.uniform(-.1, .1)
        x, y = cx, cy
        pts = [(x, y)]
        length = rng.uniform(.5, 1.2) * w
        steps = 18
        for s in range(steps):
            ang += rng.uniform(-.18, .18)
            step = length / steps
            x += np.cos(ang) * step
            y += np.sin(ang) * step
            pts.append((x, y))
            if rng.random() < .12:
                bx, by, ba = x, y, ang + rng.choice([-1, 1]) * rng.uniform(.4, .9)
                bpts = [(bx, by)]
                for t in range(6):
                    ba += rng.uniform(-.2, .2)
                    bx += np.cos(ba) * step * .6
                    by += np.sin(ba) * step * .6
                    bpts.append((bx, by))
                d.line(bpts, fill=(10, 10, 14, 150), width=4)
                d.line(bpts, fill=(255, 255, 255, 230), width=1)
        d.line(pts, fill=(10, 10, 14, 170), width=5)
        d.line(pts, fill=(255, 255, 255, 245), width=2)
    for r in (40, 95, 170, 260):
        ring = []
        for k in range(73):
            a2 = k / 72 * 2 * np.pi
            rr = r * (1 + rng.uniform(-.12, .12))
            ring.append((cx + np.cos(a2) * rr, cy + np.sin(a2) * rr * .8))
        d.line(ring, fill=(10, 10, 14, 120), width=4)
        d.line(ring, fill=(255, 255, 255, 200), width=1)
    return img


# ================================================================================================ the third cut's art

def meteor_glow():
    """A meteor's fire, for light added as it is (the game's additive glows ignore alpha): its colour fades with it."""
    n = 128
    y, x = np.mgrid[0:n, 0:n]
    d = np.hypot(x - n / 2 + .5, y - n / 2 + .5) / (n / 2)
    a = np.clip(1 - d, 0, 1) ** 1.5
    img = np.zeros((n, n, 4), np.uint8)
    img[..., 0] = img[..., 1] = img[..., 2] = (a * 255).astype(np.uint8)
    img[..., 3] = (a * 255).astype(np.uint8)
    return Image.fromarray(img, "RGBA")


def bolt_strip():
    """A bolt's light across its width (bright in the middle, nothing at the edges), for light added as it is."""
    w, h = 64, 8
    u = np.linspace(-1, 1, w)[None, :].repeat(h, 0)
    a = np.exp(-(u / .22) ** 2) * .85 + np.exp(-(u / .6) ** 2) * .3
    a = np.clip(a, 0, 1)
    img = np.zeros((h, w, 4), np.uint8)
    img[..., 0] = img[..., 1] = img[..., 2] = (a * 255).astype(np.uint8)
    img[..., 3] = (a * 255).astype(np.uint8)
    return Image.fromarray(img, "RGBA")


def _along_noise(w, h, seed, cells_x, cells_y, octaves):
    """Noise that repeats along V (and across U), stretched along V."""
    d = np.zeros((h, w))
    rng = np.random.default_rng(seed)
    total = 0
    for k in range(octaves):
        cx, cy = cells_x * 2 ** k, cells_y * 2 ** k
        grid = rng.random((cy, cx))
        ty = np.arange(h) * cy / h
        tx = np.arange(w) * cx / w
        iy, ix = ty.astype(int), tx.astype(int)
        fy, fx = ty - iy, tx - ix
        fy, fx = fy * fy * (3 - 2 * fy), fx * fx * (3 - 2 * fx)
        iy1, ix1 = (iy + 1) % cy, (ix + 1) % cx
        a1 = grid[iy][:, ix] * (1 - fx) + grid[iy][:, ix1] * fx
        b1 = grid[iy1][:, ix] * (1 - fx) + grid[iy1][:, ix1] * fx
        d += (a1 * (1 - fy)[:, None] + b1 * fy[:, None]) * .5 ** k
        total += .5 ** k
    return d / total


def flame_trail():
    """A meteor's flames streaming behind it (U across, V along, repeating along V): tongues of fire, hottest inside."""
    w, h = 64, 256
    across = np.abs(np.linspace(-1, 1, w))[None, :]
    n = _along_noise(w, h, 1100, 4, 3, 4)
    width = .45 + .5 * n
    a = np.clip(1 - across / width, 0, 1) ** 1.4 * smooth(.25, .6, n + .2)
    img = np.zeros((h, w, 4), np.uint8)
    img[..., :3] = 255
    img[..., 3] = (np.clip(a, 0, 1) * 255).astype(np.uint8)
    return Image.fromarray(img, "RGBA")


def smoke_trail():
    """A meteor's smoke left in the sky (U across, V along, repeating along V): soft billows, thin at the edges."""
    w, h = 128, 256
    across = np.abs(np.linspace(-1, 1, w))[None, :]
    n = _along_noise(w, h, 1110, 6, 4, 5)
    a = (1 - smooth(.35, 1, across + (n - .5) * .5)) * smooth(.2, .7, n + .15)
    shade = .75 + .25 * _along_noise(w, h, 1111, 8, 6, 3)
    img = np.zeros((h, w, 4), np.uint8)
    img[..., 0] = img[..., 1] = img[..., 2] = (shade * 255).astype(np.uint8)
    img[..., 3] = (np.clip(a, 0, 1) * 235).astype(np.uint8)
    return Image.fromarray(img, "RGBA")


def ash_flakes():
    """Four flakes of ash in a 2 x 2 sheet: torn, curled grey scraps, darker at their burnt edges."""
    from PIL import ImageDraw
    n = 32
    sheet = Image.new("RGBA", (n * 2, n * 2), (0, 0, 0, 0))
    rng = np.random.default_rng(1120)
    for k in range(4):
        flake = Image.new("RGBA", (n * 4, n * 4), (0, 0, 0, 0))
        d = ImageDraw.Draw(flake)
        pts = []
        sides = rng.integers(6, 10)
        for i in range(sides):
            ang = i / sides * 2 * np.pi + rng.uniform(-.25, .25)
            r = n * 4 * .5 * rng.uniform(.45, .95)
            pts.append((n * 2 + np.cos(ang) * r, n * 2 + np.sin(ang) * r * rng.uniform(.5, 1)))
        tone = int(rng.uniform(150, 210))
        d.polygon(pts, fill=(tone, tone, tone - 6, 255))
        inner = [(n * 2 + (x - n * 2) * .62, n * 2 + (y - n * 2) * .62) for x, y in pts]
        d.polygon(inner, fill=(tone + 25, tone + 25, tone + 20, 255))
        flake = flake.resize((n, n), Image.LANCZOS)
        sheet.paste(flake, ((k % 2) * n, (k // 2) * n))
    return sheet


def world_detail():
    """The other world's ground up close, laid over its map as it fills the sky: relief in shadow (black, on alpha),
    repeating both ways."""
    n = 512
    r = tile_noise(n, 6, 1130, 8)
    ridge = 1 - np.abs(2 * tile_noise(n, 5, 1131, 4) - 1)
    hgt = r * .6 + ridge ** 3 * .6
    gx = np.roll(hgt, -1, 1) - np.roll(hgt, 1, 1)
    gy = np.roll(hgt, -1, 0) - np.roll(hgt, 1, 0)
    shade = np.clip(.5 + (gx * .7 + gy * .7) * 9, 0, 1)
    a = np.clip((1 - shade) * .9 + (1 - hgt) * .25, 0, 1)
    img = np.zeros((n, n, 4), np.uint8)
    img[..., 3] = (a * 255).astype(np.uint8)
    return Image.fromarray(img, "RGBA")


# ================================================================================================ the film grade

def _u(name, values):
    return {"name": name, "type": "float" if name != "ProjMat" else "matrix4x4", "count": len(values), "values": values}


GRADE_UNIFORMS = [("Amount", 0.0), ("Time", 0.0), ("Contrast", 1.0), ("Saturation", 1.0), ("Teal", 0.0), ("Warm", 0.0),
                  ("TintR", 1.0), ("TintG", 1.0), ("TintB", 1.0), ("Glow", 0.0), ("Aberration", 0.0), ("Vignette", 0.0),
                  ("Grain", 0.0), ("Exposure", 1.0), ("Flash", 0.0), ("Blur", 0.0)]

GRADE_POST = {"targets": ["swap"], "passes": [
    {"name": "incursion:incursion_grade", "intarget": "minecraft:main", "outtarget": "swap"},
    {"name": "blit", "intarget": "swap", "outtarget": "minecraft:main"}]}

GRADE_PROGRAM = {
    "blend": {"func": "add", "srcrgb": "one", "dstrgb": "zero"},
    "vertex": "sobel",
    "fragment": "incursion:incursion_grade",
    "attributes": ["Position"],
    "samplers": [{"name": "DiffuseSampler"}],
    "uniforms": [_u("ProjMat", [1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0]),
                 _u("InSize", [1.0, 1.0]), _u("OutSize", [1.0, 1.0])] + [_u(n, [v]) for n, v in GRADE_UNIFORMS],
}

GRADE_FRAGMENT = """#version 150

// The incursion's film grade (incursion): while another world comes down the sky, the picture is graded like a
// film. A filmic curve (deeper blacks lifted a hair, highlights rolled off), the colour washed out, cold teal in the
// shadows and warm light in the highlights, everything leaning towards the incursion's own colour (Tint); the bright
// parts bloom; at the edges the colours split (chromatic fringes, stronger when the ground shakes); a vignette; a fine
// moving grain; Flash burns the picture to white at the impact; Blur (waking up after it) softens it all. Amount
// mixes it with the picture as it was.
// Written by tools/incursion_assets.py.

uniform sampler2D DiffuseSampler;

in vec2 texCoord;
in vec2 oneTexel;

uniform float Amount;
uniform float Time;
uniform float Contrast;
uniform float Saturation;
uniform float Teal;
uniform float Warm;
uniform float TintR;
uniform float TintG;
uniform float TintB;
uniform float Glow;
uniform float Aberration;
uniform float Vignette;
uniform float Grain;
uniform float Exposure;
uniform float Flash;
uniform float Blur;

out vec4 fragColor;

const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);

float hash(vec2 p) {
    return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453);
}

vec3 filmic(vec3 x) {
    // A filmic curve (after the usual "ACES fitted" shape): soft toe, long shoulder
    x *= 0.8;
    vec3 a = x * (x * 2.51 + 0.03);
    vec3 b = x * (x * 2.43 + 0.59) + 0.14;
    return clamp(a / b, 0.0, 1.0);
}

void main() {
    vec2 centred = texCoord - 0.5;
    float r2 = dot(centred * vec2(1.4, 1.0), centred * vec2(1.4, 1.0));
    // Chromatic fringes: red pulled out, blue pulled in, more towards the edges
    vec2 shift = centred * Aberration * (0.004 + 0.012 * r2);
    vec3 base = texture(DiffuseSampler, texCoord).rgb;
    vec3 c = vec3(texture(DiffuseSampler, texCoord + shift).r, base.g, texture(DiffuseSampler, texCoord - shift).b);
    // Bloom: the bright parts round about, gathered on a ring of taps
    vec3 bloom = vec3(0.0);
    vec3 soft = vec3(0.0);
    float spread = 1.0 + Blur * 2.5;
    for (int i = 0; i < 12; i++) {
        float a = float(i) * 0.5236;
        for (int k = 1; k <= 2; k++) {
            vec2 o = vec2(cos(a), sin(a)) * oneTexel * (6.0 * float(k)) * spread;
            vec3 s = texture(DiffuseSampler, texCoord + o).rgb;
            bloom += max(s - 0.62, 0.0);
            soft += s;
        }
    }
    // Waking up: the picture blurred, coming back sharp
    c = mix(c, (soft + c * 2.0) / 26.0, clamp(Blur, 0.0, 1.0));
    c += bloom / 24.0 * Glow * 2.2;
    c *= Exposure;
    // The grade: washed colour, cold shadows, warm highlights, leaning to the tint
    float l = dot(c, LUMA);
    c = mix(vec3(l), c, Saturation);
    vec3 teal = vec3(0.62, 0.92, 1.05);
    vec3 warm = vec3(1.12, 0.92, 0.72);
    vec3 tint = vec3(TintR, TintG, TintB);
    c *= mix(vec3(1.0), teal, Teal * (1.0 - smoothstep(0.05, 0.55, l)));
    c *= mix(vec3(1.0), warm * tint, Warm * smoothstep(0.25, 0.95, l));
    c = filmic(c * 1.25);
    c = (c - 0.5) * Contrast + 0.5;
    // Vignette, grain
    c *= 1.0 - Vignette * smoothstep(0.12, 0.62, r2);
    float n = hash(texCoord * vec2(1931.0, 1213.0) + fract(Time * 7.31) * 113.0) - 0.5;
    c += n * Grain * (0.6 + 0.4 * (1.0 - l));
    // The impact: burnt to white
    c = mix(c, vec3(1.0, 0.98, 0.94), clamp(Flash, 0.0, 1.0));
    fragColor = vec4(mix(base, clamp(c, 0.0, 1.0), clamp(Amount, 0.0, 1.0)), 1.0);
}
"""


# ================================================================================================ sound

RATE = 44100


def tt(sec):
    return np.arange(int(sec * RATE)) / RATE


def _shape(x, gain):
    """Keep the spectrum's magnitudes times gain(freqs), by FFT, whole signal at once."""
    n = len(x)
    f = np.fft.rfftfreq(n, 1 / RATE)
    return np.fft.irfft(np.fft.rfft(x) * gain(f), n)


def lowpass(x, fc, order=2):
    return _shape(x, lambda f: 1 / np.sqrt(1 + (f / fc) ** (2 * order)))


def highpass(x, fc, order=2):
    return _shape(x, lambda f: 1 / np.sqrt(1 + (fc / np.maximum(f, 1e-3)) ** (2 * order)))


def bandpass(x, lo, hi, order=2):
    return highpass(lowpass(x, hi, order), lo, order)


def noise(sec, seed):
    return np.random.default_rng(seed).standard_normal(int(sec * RATE))


def brown(sec, seed):
    w = noise(sec, seed)
    b = np.cumsum(w)
    b -= lowpass(b, 8, 1)          # keeps it from wandering off
    return b / (np.abs(b).max() + 1e-9)


def convolve(a, b):
    n = len(a) + len(b) - 1
    m = 1 << (n - 1).bit_length()
    return np.fft.irfft(np.fft.rfft(a, m) * np.fft.rfft(b, m), m)[:n]


def reverb(x, sec, seed, wet=.45, bright=4000):
    """A big space (a valley, the sky): exponentially fading noise, darker as it fades; returns stereo."""
    out = []
    for ch in range(2):
        ir = noise(sec, seed + ch) * np.exp(-tt(sec) * 6.9 / sec)
        ir = lowpass(ir, bright, 1) * .7 + lowpass(ir, bright / 6, 1) * .3
        ir[:int(.012 * RATE)] *= np.linspace(0, 1, int(.012 * RATE))
        ir /= np.sqrt(np.sum(ir * ir)) + 1e-9
        y = convolve(x, ir)[:len(x) + len(ir) - 1]
        dry = np.concatenate([x, np.zeros(len(y) - len(x))])
        out.append(dry * (1 - wet) + y * wet * 2.2)
    return np.stack(out, 1)


def env(n, attack, release, curve=1.0):
    e = np.ones(n)
    a, r = int(attack * RATE), int(release * RATE)
    if a:
        e[:a] = np.linspace(0, 1, a) ** curve
    if r:
        e[-r:] *= np.linspace(1, 0, r) ** curve
    return e


def stereo(m, width=.0, seed=0):
    """Mono to stereo, a little decorrelated (a short delay on one side)."""
    d = int((.0007 + .0013 * width) * RATE)
    left = m
    right = np.concatenate([np.zeros(d), m[:-d]]) if d else m
    return np.stack([left, right], 1)


def finish(s, peak=.89):
    s = np.tanh(s / (np.abs(s).max() + 1e-9) * 1.3) / math.tanh(1.3)
    return s / (np.abs(s).max() + 1e-9) * peak


def saw(freq, t, harmonics=40, fc=None):
    """A band-limited saw by its harmonics; fc (an array over time, or a number): a soft lowpass on them."""
    out = np.zeros_like(t)
    for k in range(1, harmonics + 1):
        f = freq * k
        if f > RATE / 2.2:
            break
        amp = 1.0 / k
        if fc is not None:
            amp = amp / np.sqrt(1 + (f / fc) ** 4)
        out += amp * np.sin(2 * np.pi * f * t + k * 1.3)
    return out


def drone():
    """24 s, looped: the two worlds grinding: a sub, a rumble, a groaning of rock, a dark chord that swells."""
    sec, fade = 24.0, 2.0
    t = tt(sec + fade)
    period = sec
    sub = (np.sin(2 * np.pi * 27.5 * t) * (.8 + .2 * np.sin(2 * np.pi * t / 12)) + .7 * np.sin(2 * np.pi * 41.2 * t + 1)
           * (.75 + .25 * np.sin(2 * np.pi * t / 8 + 2)) + .35 * np.sin(2 * np.pi * 27.9 * t))
    rumble = lowpass(brown(sec + fade, 701), 110, 2) * 2.2 * (.75 + .25 * np.sin(2 * np.pi * t / period * 2))
    groan_f = 96 + 10 * np.sin(2 * np.pi * t / period) + 4 * np.sin(2 * np.pi * t / 6)
    groan = np.sin(2 * np.pi * np.cumsum(groan_f) / RATE) * bandpass(noise(sec + fade, 702), 60, 300) * .9
    groan *= .5 + .5 * np.sin(2 * np.pi * t / 6 + .5) ** 2
    swell = .4 + .6 * np.sin(np.pi * (t % 12) / 12) ** 2      # never quite dies away
    chord = sum(saw(f, t, 30, 420.0) for f in (55.0 * 1.0021, 65.41, 77.78 * .998, 82.41)) * .22 * swell
    m = sub * .9 + rumble * .8 + groan * .35 + chord
    s = np.stack([m + .15 * lowpass(noise(sec + fade, 703), 400, 1) * swell,
                  m + .15 * lowpass(noise(sec + fade, 704), 400, 1) * swell], 1)
    # Seamless: what runs on past the end is faded in over the start (at the loop point it carries on from the end)
    n, f = int(sec * RATE), int(fade * RATE)
    w = np.linspace(0, 1, f)[:, None]
    out = s[:n].copy()
    out[:f] = s[:f] * w + s[n:n + f] * (1 - w)
    s = out
    return finish(s, .8)


def braam():
    """6 s: the deep brass hit of a film trailer: stacked saws opening their filter and closing, a sub drop under them."""
    sec = 6.0
    t = tt(sec)
    fc = 160 + 2200 * np.exp(-t / .45) * (1 - np.exp(-t / .03)) + 300 * np.exp(-t / 2.5)
    notes = (36.71, 55.0, 73.42, 110.0 * 1.003, 82.41)
    brass = sum(saw(f, t, 60, fc) * (1.0 if f < 80 else .6) for f in notes)
    brass = np.tanh(brass * 1.6)
    sub = np.sin(2 * np.pi * (50 * t - 6 * t * t)) * np.exp(-t / 1.8)
    m = (brass * env(len(t), .03, 2.5, 1.5) + sub * 1.3) * np.exp(-t / 3.5)
    return finish(reverb(m, 3.5, 710, .35, 2500))


def quake():
    """5 s: the ground heaving: a thump, a long rumble, stones cracking in it."""
    sec = 5.0
    t = tt(sec)
    thump = np.sin(2 * np.pi * (40 * t - 4 * t * t)) * np.exp(-t / .35)
    rumble = lowpass(brown(sec, 720), 140, 2) * 3 * env(len(t), .15, 2.5) * (1 + .5 * np.sin(2 * np.pi * 3.1 * t))
    rng = np.random.default_rng(721)
    cracks = np.zeros(len(t))
    for _ in range(70):
        i = int(rng.uniform(.05, 3.5) * RATE)
        n = int(.02 * RATE)
        cracks[i:i + n] += rng.standard_normal(n) * np.exp(-np.arange(n) / (n / 5)) * rng.uniform(.2, 1)
    cracks = bandpass(cracks, 400, 3500) * .5
    return finish(reverb(thump * 1.4 + rumble + cracks, 2.5, 722, .3, 1800))


def crack():
    """3.5 s: the sky cracking like ice, high and sharp, then a long roll of thunder."""
    sec = 3.5
    t = tt(sec)
    rng = np.random.default_rng(730)
    shatter = np.zeros(len(t))
    tm = 0.0
    while tm < .7:
        i = int(tm * RATE)
        n = int(rng.uniform(.004, .02) * RATE)
        shatter[i:i + n] += rng.standard_normal(n) * np.exp(-np.arange(n) / (n / 4)) * rng.uniform(.4, 1)
        tm += rng.uniform(.004, .05) * (1 + tm * 3)
    shatter = bandpass(shatter, 1800, 9000) + .4 * bandpass(shatter, 600, 1800)
    roll = lowpass(noise(sec, 731), 380, 2) * env(len(t), .25, 2.2) * (1 + .7 * lowpass(noise(sec, 732), 6, 1) * 30)
    return finish(reverb(shatter * 1.2 + roll * 1.4, 3.0, 733, .45, 5000))


def thunder():
    """5 s: thunder rolling far off over a wide sky."""
    sec = 5.0
    t = tt(sec)
    crackle = bandpass(noise(sec, 740), 200, 2500) * np.exp(-t / .25) * 1.2
    roll = lowpass(noise(sec, 741), 260, 2) * env(len(t), .3, 3.5) * (1 + 25 * lowpass(noise(sec, 742), 4, 1))
    return finish(reverb(crackle + roll * 1.6, 3.5, 743, .55, 1500))


def rush():
    """2.6 s: the rush before the impact, rising and rising (a roar of wind sweeping up, a tone climbing), cut dead."""
    sec = 2.6
    t = tt(sec)
    p = t / sec
    bands = [(80, 200), (200, 500), (500, 1200), (1200, 3000), (3000, 8000)]
    base = noise(sec, 750)
    roar = np.zeros(len(t))
    for i, (lo, hi) in enumerate(bands):
        centre = i / (len(bands) - 1)
        roar += bandpass(base, lo, hi) * np.exp(-((p - centre * .9) / .28) ** 2) * (1 + i * .3)
    f = 55 * 2 ** (p * 3.2)
    tone = np.sin(2 * np.pi * np.cumsum(f) / RATE) + .5 * np.sin(2 * np.pi * np.cumsum(f * 1.5) / RATE)
    m = (roar * 1.3 + tone * .55) * (p ** 1.6) * env(len(t), 0, .015)
    return finish(stereo(m, 1))


def impact():
    """10 s: the impact: a crack of the whole sky, a sub that drops through the floor, a wall of noise, a long tail."""
    sec = 10.0
    t = tt(sec)
    snap = noise(sec, 760) * np.exp(-t / .012)
    drop = np.sin(2 * np.pi * np.cumsum(90 * np.exp(-t / .7) + 22) / RATE) * np.exp(-t / 2.6) * 2.2
    wall = lowpass(noise(sec, 761), 1400, 2) * np.exp(-t / .9) * 1.5
    debris = lowpass(brown(sec, 762), 200, 2) * env(len(t), .4, 4) * 2.4
    m = np.tanh((snap * 2 + drop + wall + debris) * 1.5)
    return finish(reverb(m, 6.0, 763, .5, 2200), .95)


def ring():
    """7 s: the ringing in the ears after (a high whine, the world muffled under it)."""
    sec = 7.0
    t = tt(sec)
    whine = np.sin(2 * np.pi * np.cumsum(3850 + 12 * np.sin(2 * np.pi * 4.3 * t)) / RATE) * env(len(t), .25, 0) * np.exp(-t / 2.8) * .25
    muffled = lowpass(brown(sec, 770), 180, 2) * np.exp(-t / 2.2) * .9
    return finish(stereo(whine + muffled, .3), .7)


def mono(s):
    return s if s.ndim == 1 else s.mean(axis=1)


def heartbeat():
    """8 s: one's own heart, loud and slowing (the last seconds before the impact)."""
    sec = 8.0
    t = tt(sec)
    m = np.zeros(len(t))
    beat, at = .62, .15
    while at < sec - .5:
        for off, amp in ((0, 1.0), (.17, .7)):
            i = int((at + off) * RATE)
            n = int(.22 * RATE)
            k = np.arange(n) / RATE
            thump = np.sin(2 * np.pi * (52 - 60 * k) * k) * np.exp(-k / .06) * amp
            m[i:i + n] += thump[:len(m[i:i + n])]
        at += beat
        beat *= 1.07
    m = lowpass(m, 160, 2) * 2.5 + lowpass(brown(sec, 960), 60, 2) * .15
    return finish(stereo(m, .2), .9)


def wind():
    """20 s, looped: the wind over the ashes (low, hollow, gusting)."""
    sec, fade = 20.0, 2.0
    t = tt(sec + fade)
    base = noise(sec + fade, 970)
    gust = .55 + .45 * np.sin(2 * np.pi * t / 10) ** 2 * (.7 + .3 * np.sin(2 * np.pi * t / 4 + 1))
    howl = bandpass(base, 180, 420) * gust * 1.4 + lowpass(base, 160, 2) * .9 + bandpass(base, 600, 1400) * gust * .25
    s = np.stack([howl, bandpass(noise(sec + fade, 971), 180, 420) * gust * 1.4 + lowpass(noise(sec + fade, 972), 160, 2) * .9], 1)
    n, f = int(sec * RATE), int(fade * RATE)
    w = np.linspace(0, 1, f)[:, None]
    out = s[:n].copy()
    out[:f] = s[:f] * w + s[n:n + f] * (1 - w)
    return finish(out, .6)


def meteor_fall():
    """5 s, mono (it is heard where it is): a burning rock tearing down the air, its roar rising, its whistle falling."""
    sec = 5.0
    t = tt(sec)
    p = t / sec
    base = noise(sec, 980)
    roar = (lowpass(base, 350, 2) * (1 - p) + lowpass(base, 2200, 2) * p) * (.3 + p ** 1.5) * 1.6
    f = 1400 * (1 - .7 * p)
    whistle = np.sin(2 * np.pi * np.cumsum(f) / RATE) * .25 * (1 - p) ** .5
    crackle = bandpass(noise(sec, 981), 1500, 5000) * (lowpass(noise(sec, 982), 20, 1) > .4) * .5
    return finish(mono(np.stack([roar + whistle + crackle] * 2, 1)) * env(len(t), .3, .05), .9)


def meteor_impact():
    """6 s, mono: a meteor striking (a crack, a deep boom, rock falling back)."""
    sec = 6.0
    t = tt(sec)
    snap = noise(sec, 990) * np.exp(-t / .01)
    boom = np.sin(2 * np.pi * np.cumsum(70 * np.exp(-t / .5) + 28) / RATE) * np.exp(-t / 1.4) * 2
    body = lowpass(noise(sec, 991), 900, 2) * np.exp(-t / .5) * 1.4
    debris = bandpass(noise(sec, 992), 300, 2500) * env(len(t), .2, 3) * (lowpass(noise(sec, 993), 8, 1) > .2) * .6
    return finish(np.tanh((snap * 2 + boom + body + debris) * 1.4), .95)


def glass():
    """2 s: the screen breaking (glass shattering, high and sharp, a few shards after)."""
    sec = 2.0
    t = tt(sec)
    rng = np.random.default_rng(1000)
    m = noise(sec, 1001) * np.exp(-t / .03) * .8
    for _ in range(60):
        i = int(rng.uniform(0, 1.2) * RATE)
        n = int(rng.uniform(.003, .015) * RATE)
        m[i:i + n] += rng.standard_normal(n) * np.exp(-np.arange(n) / (n / 4)) * rng.uniform(.2, .8)
    m = highpass(m, 1500, 2) + .3 * bandpass(m, 3000, 9000)
    return finish(reverb(m, 1.2, 1002, .3, 8000), .85)


def type_key():
    """0.25 s: one key of a typewriter struck (the end's words being written in the white)."""
    sec = .25
    t = tt(sec)
    click = highpass(noise(sec, 1140), 2500, 2) * np.exp(-t / .004) * .9
    thunk = np.sin(2 * np.pi * 180 * t) * np.exp(-t / .02) * .5 + lowpass(noise(sec, 1141), 600, 2) * np.exp(-t / .012) * .6
    rattle = bandpass(noise(sec, 1142), 1800, 5000) * np.exp(-((t - .03) / .01) ** 2) * .25
    return finish(reverb(click + thunk + rattle, .3, 1143, .12, 6000), .7)


SOUNDS = {"drone": drone, "braam": braam, "quake": quake, "crack": crack, "thunder": thunder, "rush": rush,
          "impact": impact, "ring": ring, "heartbeat": heartbeat, "wind": wind, "meteor_fall": meteor_fall,
          "meteor_impact": meteor_impact, "glass": glass, "type": type_key}


def write_ogg(s, rel):
    out = os.path.join(g.ROOT, rel)
    os.makedirs(os.path.dirname(out), exist_ok=True)
    pcm = (np.clip(s, -1, 1) * 32767).astype(np.int16)
    if pcm.ndim == 1:
        pcm = pcm[:, None]
    with tempfile.TemporaryDirectory() as tmp:
        src = os.path.join(tmp, "in.wav")
        with wave.open(src, "wb") as w:
            w.setnchannels(pcm.shape[1] if pcm.ndim == 2 else 1)
            w.setsampwidth(2)
            w.setframerate(RATE)
            w.writeframes(pcm.tobytes())
        subprocess.run(["ffmpeg", "-hide_banner", "-loglevel", "error", "-y", "-i", src, "-c:a", "libvorbis", "-q:a", "5",
                        "-map_metadata", "-1", "-fflags", "+bitexact", "-flags:a", "+bitexact", out], check=True)
    print("wrote", os.path.relpath(out))


def write_sounds():
    for name, fn in SOUNDS.items():
        write_ogg(fn(), "sounds/incursion/%s.ogg" % name)
    path = os.path.join(g.ROOT, "sounds.json")
    events = {}
    if os.path.exists(path):
        with open(path, encoding="utf-8") as f:
            events = json.load(f)
    for name in SOUNDS:
        events[name] = {"subtitle": "subtitles.incursion." + name,
                        "sounds": [{"name": "incursion:incursion/" + name}]}
    g.write_json("sounds.json", events)


def _write_text(rel, text):
    path = os.path.join(g.ROOT, rel)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        f.write(text)
    print("wrote", os.path.relpath(path))


def main():
    day, night, clouds = world_maps(2048, 1024)
    g.save(day, TEX + "world_day.png")
    g.save(night, TEX + "world_night.png")
    g.save(clouds, TEX + "world_clouds.png")
    g.save(day.resize((512, 256), Image.LANCZOS), TEX + "world_day_far.png")
    g.save(night.resize((512, 256), Image.LANCZOS), TEX + "world_night_far.png")
    g.save(clouds.resize((512, 256), Image.LANCZOS), TEX + "world_clouds_far.png")
    body, rim = storm_textures()
    g.save(body, TEX + "storm.png")
    g.save(rim, TEX + "storm_rim.png")
    g.save(halo(), TEX + "halo.png")
    g.save(flare(), TEX + "flare.png")
    g.save(glow(), TEX + "glow.png")
    g.save(shock(), TEX + "shock.png")
    g.save(lava_map(1024, 512), TEX + "world_lava.png")
    g.save(fire_map(1024, 512), TEX + "world_fires.png")
    g.save(other_sky(), TEX + "other_sky.png")
    g.save(streamer(), TEX + "streamer.png")
    g.save(glass_crack(), TEX + "glass_crack.png")
    g.save(meteor_glow(), TEX + "meteor_glow.png")
    g.save(bolt_strip(), TEX + "bolt.png")
    g.save(flame_trail(), TEX + "flame_trail.png")
    g.save(smoke_trail(), TEX + "smoke_trail.png")
    g.save(ash_flakes(), TEX + "ash.png")
    g.save(world_detail(), TEX + "world_detail.png")
    g.write_json("shaders/post/incursion_grade.json", GRADE_POST)
    g.write_json("shaders/program/incursion_grade.json", GRADE_PROGRAM)
    _write_text("shaders/program/incursion_grade.fsh", GRADE_FRAGMENT)
    write_sounds()


if __name__ == "__main__":
    main()
