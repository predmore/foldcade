"""One drawing, two finishes. A mark is a list of parts on the 64-unit grid. The same parts render
as a lit object for the home grid and the hero, and as a flat one-ink symbol for menus, the
collection picker, and the glyph pressed into a collection's face. See docs/iconography.md.

The object recipe: one light from above, a soft-touch body in the mark's colour, recesses cut
into it, dark rubber controls standing on it, screens that glow, and a soft shadow underneath.
It uses gradients, clips, and alpha only, so it ships as an Android vector drawable.

The symbol is every part's outline in one ink, filled even-odd: a recess or a control on a body
becomes a hole, and anything inside a hole is solid again. Parts on separate symbol layers
stack instead of cutting each other.
"""
import math
from art import *
from palette import *

OBJECT_SCALE = 0.88   # objects keep inside the tile's live area, leaving room for the light behind them
SYMBOL_INK = INK

def tone(c, t):
    """Lighter toward white for t > 0, darker toward black for t < 0."""
    c = c.lstrip("#"); rgb = [int(c[i:i + 2], 16) for i in (0, 2, 4)]
    if t >= 0: return "#%02X%02X%02X" % tuple(round(v + (255 - v) * t) for v in rgb)
    return "#%02X%02X%02X" % tuple(round(v * (1 + t)) for v in rgb)

def mix(a, b, t):
    a, b = a.lstrip("#"), b.lstrip("#")
    ca = [int(a[i:i + 2], 16) for i in (0, 2, 4)]; cb = [int(b[i:i + 2], 16) for i in (0, 2, 4)]
    return "#%02X%02X%02X" % tuple(round(x + (y - x) * t) for x, y in zip(ca, cb))

# ---- shapes
def capsule(x1, y1, x2, y2, w):
    """A bar from one point to another, [w] wide, with round ends."""
    dx, dy = x2 - x1, y2 - y1; n = math.hypot(dx, dy); r = w / 2
    ox, oy = -dy / n * r, dx / n * r
    return (f"M{f(x1 + ox)},{f(y1 + oy)} L{f(x2 + ox)},{f(y2 + oy)} A{f(r)},{f(r)} 0 0 0 {f(x2 - ox)},{f(y2 - oy)} "
            f"L{f(x1 - ox)},{f(y1 - oy)} A{f(r)},{f(r)} 0 0 0 {f(x1 + ox)},{f(y1 + oy)} Z")

def plus(cx, cy, arm, w):
    """A d-pad: a cross [arm] from the centre, [w] wide, softly rounded."""
    a, h, r = arm, w / 2, w * 0.28
    return (f"M{f(cx - h)},{f(cy - a + r)} Q{f(cx - h)},{f(cy - a)} {f(cx - h + r)},{f(cy - a)} H{f(cx + h - r)} "
            f"Q{f(cx + h)},{f(cy - a)} {f(cx + h)},{f(cy - a + r)} V{f(cy - h)} H{f(cx + a - r)} "
            f"Q{f(cx + a)},{f(cy - h)} {f(cx + a)},{f(cy - h + r)} V{f(cy + h - r)} Q{f(cx + a)},{f(cy + h)} {f(cx + a - r)},{f(cy + h)} "
            f"H{f(cx + h)} V{f(cy + a - r)} Q{f(cx + h)},{f(cy + a)} {f(cx + h - r)},{f(cy + a)} H{f(cx - h + r)} "
            f"Q{f(cx - h)},{f(cy + a)} {f(cx - h)},{f(cy + a - r)} V{f(cy + h)} H{f(cx - a + r)} "
            f"Q{f(cx - a)},{f(cy + h)} {f(cx - a)},{f(cy + h - r)} V{f(cy - h + r)} Q{f(cx - a)},{f(cy - h)} {f(cx - a + r)},{f(cy - h)} "
            f"H{f(cx - h)} Z")

def arc_band(cx, cy, r, w, a0, a1):
    """A curved button: the band [w] wide along a circle of radius [r], from angle [a0] to [a1]
    degrees (clockwise from east), with round ends."""
    ro, ri, h = r + w / 2, r - w / 2, w / 2
    pt = lambda rad, a: (cx + rad * math.cos(math.radians(a)), cy + rad * math.sin(math.radians(a)))
    large = 1 if (a1 - a0) % 360 > 180 else 0
    (x0, y0), (x1, y1), (x2, y2), (x3, y3) = pt(ro, a0), pt(ro, a1), pt(ri, a1), pt(ri, a0)
    return (f"M{f(x0)},{f(y0)} A{f(ro)},{f(ro)} 0 {large} 1 {f(x1)},{f(y1)} A{f(h)},{f(h)} 0 0 1 {f(x2)},{f(y2)} "
            f"A{f(ri)},{f(ri)} 0 {large} 0 {f(x3)},{f(y3)} A{f(h)},{f(h)} 0 0 1 {f(x0)},{f(y0)} Z")

def diamond(cx, cy, off, r):
    """Four round buttons in a diamond, as one path per button."""
    return [circle(cx + dx, cy + dy, r) for dx, dy in ((0, -off), (off, 0), (0, off), (-off, 0))]

def sector(cx, cy, ro, ri, a0, a1):
    """A ring's slice from angle [a0] to [a1] degrees (clockwise from east), with straight ends."""
    pt = lambda r, a: (cx + r * math.cos(math.radians(a)), cy + r * math.sin(math.radians(a)))
    large = 1 if (a1 - a0) % 360 > 180 else 0
    (x0, y0), (x1, y1), (x2, y2), (x3, y3) = pt(ro, a0), pt(ro, a1), pt(ri, a1), pt(ri, a0)
    return (f"M{f(x0)},{f(y0)} A{f(ro)},{f(ro)} 0 {large} 1 {f(x1)},{f(y1)} L{f(x2)},{f(y2)} "
            f"A{f(ri)},{f(ri)} 0 {large} 0 {f(x3)},{f(y3)} Z")

def gear(cx, cy, ro, ri, teeth, top=0.34, root=0.5):
    """A cog: [teeth] flat-topped teeth from radius [ri] out to [ro]. [top] and [root] are the share of
    each tooth's pitch its flat top and its widest point take."""
    pts = []
    for i in range(teeth):
        a = 2 * math.pi * i / teeth - math.pi / 2; step = 2 * math.pi / teeth
        for da, r in ((-root / 2, ri), (-top / 2, ro), (top / 2, ro), (root / 2, ri)):
            pts.append((cx + r * math.cos(a + da * step), cy + r * math.sin(a + da * step)))
    return poly(pts)

def rpoly(pts, r):
    """A polygon with its corners rounded by [r] (one radius, or one per corner)."""
    n = len(pts); rs = r if isinstance(r, (list, tuple)) else [r] * n; out = []
    for i in range(n):
        (x0, y0), (x1, y1), (x2, y2) = pts[i - 1], pts[i], pts[(i + 1) % n]
        la, lb = math.hypot(x0 - x1, y0 - y1), math.hypot(x2 - x1, y2 - y1)
        ta, tb = min(rs[i] / la, 0.5), min(rs[i] / lb, 0.5)
        a = (x1 + (x0 - x1) * ta, y1 + (y0 - y1) * ta); b = (x1 + (x2 - x1) * tb, y1 + (y2 - y1) * tb)
        out.append(f"{'M' if i == 0 else 'L'}{f(a[0])},{f(a[1])} Q{f(x1)},{f(y1)} {f(b[0])},{f(b[1])}")
    return " ".join(out) + " Z"

def pixels(rows, x, y, cell):
    """Pixel art as one outline per connected shape, holes included: rows of 'X' and '.' from the top.
    Shared edges between cells cancel, so the lit rim follows only the outside."""
    on = {(c, r) for r, row in enumerate(rows) for c, ch in enumerate(row) if ch == "X"}
    edges = {}
    for c, r in on:
        for a, b in (((c, r), (c + 1, r)), ((c + 1, r), (c + 1, r + 1)), ((c + 1, r + 1), (c, r + 1)), ((c, r + 1), (c, r))):
            if (b, a) in edges: del edges[(b, a)]
            else: edges[(a, b)] = True
    nxt = {}
    for a, b in edges: nxt.setdefault(a, []).append(b)
    d = []
    while nxt:
        start = next(iter(nxt)); p = start; loop = []
        while True:
            loop.append(p); q = nxt[p].pop()
            if not nxt[p]: del nxt[p]
            p = q
            if p == start: break
        # Drop the points in the middle of a straight run.
        pts = [loop[i] for i in range(len(loop))
               if (loop[i - 1][0] - loop[i][0], loop[i - 1][1] - loop[i][1]) != (loop[i][0] - loop[(i + 1) % len(loop)][0], loop[i][1] - loop[(i + 1) % len(loop)][1])]
        d.append(poly([(x + px * cell, y + py * cell) for px, py in pts]))
    return "".join(d)

def points(d):
    """Every on-curve and control point of a path, after H and V are spelled out."""
    t = re.findall(r"[MLCQAZ]|-?\d*\.?\d+(?:e-?\d+)?", xf(d)); out = []; i = 0; cmd = None
    while i < len(t):
        if t[i].isalpha():
            cmd = t[i]; i += 1
            if cmd == "Z": continue
        n = {"M": 2, "L": 2, "C": 6, "Q": 4, "A": 7}[cmd]
        v = [float(x) for x in t[i:i + n]]; i += n
        out += _arc(out[-1], *v) if cmd == "A" else list(zip(v[0::2], v[1::2]))
    return out

def _arc(start, rx, ry, rot_, large, sweep, x, y, steps=16):
    """Points along an SVG arc, from its endpoint form (SVG spec, appendix F.6)."""
    x1, y1 = start; phi = math.radians(rot_); c, s_ = math.cos(phi), math.sin(phi)
    dx, dy = (x1 - x) / 2, (y1 - y) / 2
    xp, yp = c * dx + s_ * dy, -s_ * dx + c * dy
    lam = (xp / rx) ** 2 + (yp / ry) ** 2
    if lam > 1: rx, ry = rx * math.sqrt(lam), ry * math.sqrt(lam)
    num = rx * rx * ry * ry - rx * rx * yp * yp - ry * ry * xp * xp
    k = math.sqrt(max(0.0, num / (rx * rx * yp * yp + ry * ry * xp * xp))) * (-1 if large == sweep else 1)
    cxp, cyp = k * rx * yp / ry, -k * ry * xp / rx
    cx, cy = c * cxp - s_ * cyp + (x1 + x) / 2, s_ * cxp + c * cyp + (y1 + y) / 2
    ang = lambda ux, uy: math.atan2(uy, ux)
    t0 = ang((xp - cxp) / rx, (yp - cyp) / ry)
    dt = ang((-xp - cxp) / rx, (-yp - cyp) / ry) - t0
    if sweep and dt < 0: dt += 2 * math.pi
    if not sweep and dt > 0: dt -= 2 * math.pi
    pts = []
    for i in range(1, steps + 1):
        t = t0 + dt * i / steps
        ex, ey = rx * math.cos(t), ry * math.sin(t)
        pts.append((c * ex - s_ * ey + cx, s_ * ex + c * ey + cy))
    return pts

def bounds(d):
    """The top and bottom of a path, for lighting a part from one to the other."""
    ys = [y for _, y in points(d)]
    return (min(ys), max(ys))

# ---- parts
class Part:
    """kind: body, recess, screen, control, shadow, paint (object-only layers), or line (a symbol-only stroke).
    sym: the symbol layer it belongs to, or None to leave it out of the symbol. obj: False to leave it
    out of the object. round: a symbol fill's corner rounding, as a stroke in its own ink."""
    def __init__(s, kind, d, color=None, sym=0, obj=True, gloss=0.3, y=None, round=0.0):
        s.kind, s.d, s.color, s.sym, s.obj, s.gloss, s.round = kind, d, color, sym, obj, gloss, round
        s.y = y or (bounds(d) if isinstance(d, str) else (0, 64))

def body(d, color, gloss=0.3, sym=0, obj=True): return Part("body", d, color, sym, obj, gloss)
def recess(d, base, sym=0, obj=True): return Part("recess", d, base, sym, obj)
def screen(d, color=GLASS, sym=None, obj=True): return Part("screen", d, color, sym, obj)
def control(d, color=RUBBER, sym=0, obj=True): return Part("control", d, color, sym, obj)
def shadow(cx, cy, rx, ry, a=0.55): return Part("shadow", (cx, cy, rx, ry, a), sym=None, y=(cy - ry, cy + ry))
def paint(*layers): return Part("paint", list(layers), sym=None)
def outline(d, sym=0, round=0.0): return Part("body", d, None, sym, obj=False, round=round)
def line(d, w, sym=1): return Part("line", d, None, sym, obj=False, round=w)

def _lin(y0, y1, stops):
    return Lin(0, y0, 0, y1 if y1 > y0 else y0 + 0.01, stops)

def object_layers(parts, scale=OBJECT_SCALE):
    out = []
    for p in parts:
        if not p.obj: continue
        y0, y1 = p.y
        if p.kind == "shadow":
            cx, cy, rx, ry, a = p.d
            out.append(L(circle(cx, cy, rx), fill=Rad(cx, cy, rx, [(0, BLACK, a), (0.6, BLACK, a * 0.45), (1, BLACK, 0)]),
                         scale=(1, ry / rx, cx, cy)))
        elif p.kind == "paint":
            out += p.d
        elif p.kind == "body":
            c, h = p.color, y1 - y0
            out += [L(p.d, fill=_lin(y0, y1, [(0, tone(c, 0.28), 1), (0.45, c, 1), (1, tone(c, -0.38), 1)]))]
            if p.gloss: out.append(L(p.d, fill=_lin(y0, y0 + h * 0.5, [(0, "#FFFFFF", p.gloss), (1, "#FFFFFF", 0)])))
            out.append(L(p.d, stroke=_lin(y0, y0 + h * 0.6, [(0, "#FFFFFF", 0.65), (1, "#FFFFFF", 0)]), sw=0.9))
        elif p.kind == "recess":
            out += [L(p.d, fill=_lin(y0, y1, [(0, WELL, 1), (1, tone(p.color, -0.72), 1)])),
                    L(p.d, stroke=_lin(y0, y1, [(0, "#FFFFFF", 0), (0.7, "#FFFFFF", 0), (1, "#FFFFFF", 0.35)]), sw=0.8)]
        elif p.kind == "screen":
            h = y1 - y0
            sheen = f"M0,{f(y0)} H64 V{f(y0 + h * 0.18)} L0,{f(y0 + h * 0.62)} Z"
            out += [L(p.d, fill=_lin(y0, y1, [(0, tone(p.color, 0.45), 1), (1, p.color, 1)])),
                    G([L(sheen, fill="#FFFFFF", alpha=0.22)], clip=p.d)]
        elif p.kind == "control":
            out += [L(xf(p.d, dy=1.1), fill=BLACK, alpha=0.38),
                    L(p.d, fill=_lin(y0, y1, [(0, tone(p.color, 0.35), 1), (1, tone(p.color, -0.25), 1)]))]
    return [G(out, scale=(scale, scale), pivot=(32, 32))] if scale != 1 else out

def symbol_layers(parts, color=SYMBOL_INK):
    """Each symbol layer is one even-odd fill, so a part inside another cuts it, plus any lines on it."""
    out = []
    for layer in sorted({p.sym for p in parts if p.sym is not None and p.kind != "shadow"}):
        mine = [p for p in parts if p.sym == layer]
        fills = [p for p in mine if p.kind not in ("line", "shadow", "paint")]
        if fills:
            r = max(p.round for p in fills)
            out.append(L("".join(p.d for p in fills), fill=color, evenodd=True,
                         stroke=color if r else None, sw=r))
        for p in mine:
            if p.kind == "line": out.append(L(p.d, stroke=color, sw=p.round))
    return out

# ---- the overlap check (docs/iconography.md: parts on one symbol layer must nest or stay apart)
def _rings(d, steps=8):
    """A path as closed polygons, one per subpath, with curves and arcs sampled."""
    t = re.findall(r"[MLCQAZ]|-?\d*\.?\d+(?:e-?\d+)?", xf(d)); rings = []; ring = []; i = 0; cmd = None
    while i < len(t):
        if t[i].isalpha():
            cmd = t[i]; i += 1
            if cmd == "Z":
                if ring: rings.append(ring); ring = []
                continue
        n = {"M": 2, "L": 2, "C": 6, "Q": 4, "A": 7}[cmd]
        v = [float(x) for x in t[i:i + n]]; i += n
        if cmd == "M":
            if ring: rings.append(ring)
            ring = [(v[0], v[1])]; cmd = "L"
        elif cmd == "L": ring.append((v[0], v[1]))
        elif cmd == "A": ring += _arc(ring[-1], *v)
        else:
            p0, ctrl = ring[-1], list(zip(v[0::2], v[1::2]))
            for k in range(1, steps + 1):
                s = k / steps; pts = [p0] + ctrl
                while len(pts) > 1:
                    pts = [(a[0] + (b[0] - a[0]) * s, a[1] + (b[1] - a[1]) * s) for a, b in zip(pts, pts[1:])]
                ring.append(pts[0])
    if ring: rings.append(ring)
    return rings

def _inside(rings, x, y):
    hit = False
    for r in rings:
        for (x1, y1), (x2, y2) in zip(r, r[1:] + r[:1]):
            if (y1 > y) != (y2 > y) and x < x1 + (y - y1) * (x2 - x1) / (y2 - y1): hit = not hit
    return hit

def symbol_overlaps(parts, step=0.5, slack=3):
    """Pairs of parts on one symbol layer that partly overlap. The layer is one even-odd fill, so a part
    fully inside another is a cut (intended), but a partial overlap punches a hole neither part meant."""
    out = []
    for layer in sorted({p.sym for p in parts if p.sym is not None}):
        mine = [p for p in parts if p.sym == layer and p.kind not in ("line", "shadow", "paint") and isinstance(p.d, str)]
        grid = [(x * step, y * step) for x in range(int(64 / step) + 1) for y in range(int(64 / step) + 1)]
        cover = []
        for p in mine:
            rings = _rings(p.d); xs = [x for r in rings for x, _ in r]; ys = [y for r in rings for _, y in r]
            box = (min(xs), min(ys), max(xs), max(ys))
            cover.append({(x, y) for x, y in grid if box[0] <= x <= box[2] and box[1] <= y <= box[3] and _inside(rings, x, y)})
        for i in range(len(mine)):
            for j in range(i + 1, len(mine)):
                a, b = cover[i], cover[j]; both = len(a & b)
                if both > slack and len(a - b) > slack and len(b - a) > slack:
                    out.append((layer, i, j, both))
    return out
