#!/usr/bin/env python3
"""Solve a Meowdoku (1-star Star Battle) puzzle from a screenshot.

    pip install opencv-python numpy
    python meowdoku_solver.py screenshot.png
    python meowdoku_solver.py screenshot.png --size 8 --crop 40,500,1000,1000
    python meowdoku_solver.py screenshot.png --cats 0,3 5,1
    python meowdoku_solver.py            # runs the hardcoded fallback below

All coordinates are (row, col), counted from 0 at the top left.
"""
import argparse
import sys
from pathlib import Path

import cv2
import numpy as np


# ---------------------------------------------------------------- solver

def solve(regions, cats=(), limit=2):
    """Return up to `limit` solutions, each a sorted list of (row, col).

    Backtracking with MRV over all 3N units (rows, columns, regions) and
    forward checking, using integers as bitmasks of cells.
    """
    n = len(regions)
    if any(len(row) != n for row in regions):
        raise ValueError("region grid must be square")
    ids = sorted({v for row in regions for v in row})
    if len(ids) != n:
        raise ValueError(f"expected {n} regions, found {len(ids)}")

    cells = [(r, c) for r in range(n) for c in range(n)]

    def mask(pred):
        return sum(1 << i for i, (r, c) in enumerate(cells) if pred(r, c))

    units = ([mask(lambda r, c: r == k) for k in range(n)]
             + [mask(lambda r, c: c == k) for k in range(n)]
             + [mask(lambda r, c: regions[r][c] == k) for k in ids])

    # Every cell that a cat at (r, c) rules out, including (r, c) itself.
    blocked = [mask(lambda y, x: y == r or x == c
                    or regions[y][x] == regions[r][c]
                    or (abs(y - r) <= 1 and abs(x - c) <= 1))
               for r, c in cells]

    open_cells = (1 << n * n) - 1
    placed = []
    for r, c in set(map(tuple, cats)):
        if not (0 <= r < n and 0 <= c < n):
            raise ValueError(f"cat {(r, c)} is outside the board")
        i = r * n + c
        if not open_cells >> i & 1:
            raise ValueError(f"locked cat {(r, c)} conflicts with another")
        open_cells &= ~blocked[i]
        units = [u for u in units if not u >> i & 1]
        placed.append(i)

    solutions = []

    def search(open_cells, units):
        if not units:
            solutions.append(sorted(cells[i] for i in placed))
            return
        # MRV: the unit with the fewest legal cells.
        options = min((u & open_cells for u in units),
                      key=lambda m: bin(m).count("1"))
        while options and len(solutions) < limit:
            low = options & -options
            options ^= low
            i = low.bit_length() - 1
            placed.append(i)
            search(open_cells & ~blocked[i],
                   [u for u in units if not u >> i & 1])
            placed.pop()

    search(open_cells, units)
    return solutions


# ---------------------------------------------------------------- parsing

def find_tile_grid(img):
    """Locate the board from its coloured square tiles. Return (box, n)."""
    width = img.shape[1]
    chroma = img.max(axis=2).astype(int) - img.min(axis=2)
    count, labels, stats, centres = cv2.connectedComponentsWithStats(
        (chroma > 35).astype(np.uint8), connectivity=4)
    tiles = []
    for i in range(1, count):
        x, y, w, h = stats[i, :4]
        if not (0.045 * width < w < 0.27 * width and 0.88 < w / h < 1.14):
            continue
        # The tile's outer ring must be solid; its centre may hold an icon.
        t = np.linspace(0.2, 0.8, 20)
        lo, hi = np.full(20, 0.1), np.full(20, 0.9)
        u = np.concatenate([t, t, lo, hi])
        v = np.concatenate([lo, hi, t, t])
        ring = labels[(y + v * h).astype(int), (x + u * w).astype(int)]
        if (ring == i).mean() > 0.8:
            tiles.append((x + w / 2, y + h / 2, (w + h) / 2))

    group = max(([u for u in tiles if abs(u[2] - t[2]) < 0.1 * t[2]]
                 for t in tiles), key=len, default=[])
    if len(group) < 8:
        return None
    size = np.median([t[2] for t in group])

    def axis(k):
        values = np.sort([t[k] for t in group])
        splits = np.where(np.diff(values) > 0.5 * size)[0] + 1
        lines = [np.median(part) for part in np.split(values, splits)]
        steps = [d for d in np.diff(lines) if d < 1.6 * size]
        if not steps:
            return None
        n = int(round((lines[-1] - lines[0]) / np.median(steps))) + 1
        return lines[0], (lines[-1] - lines[0]) / (n - 1), n

    xs, ys = axis(0), axis(1)
    if not xs or not ys or xs[2] != ys[2] or not 4 <= xs[2] <= 14:
        return None
    n = xs[2]
    box = (int(round(xs[0] - xs[1] / 2)), int(round(ys[0] - ys[1] / 2)),
           int(round(xs[1] * n)), int(round(ys[1] * n)))
    return box, n


def find_grid(img):
    """Return (x, y, w, h) of the largest filled, roughly square block."""
    h, w = img.shape[:2]
    lab = cv2.cvtColor(img, cv2.COLOR_BGR2LAB).astype(np.float32)
    edge = max(2, w // 100)
    background = np.median(
        np.concatenate([lab[:, :edge], lab[:, -edge:]], axis=1), axis=1)
    # Compare row by row, which copes with vertical background gradients.
    dist = np.linalg.norm(lab - background[:, None, :], axis=2)

    for threshold in (18, 12, 8):
        fg = (dist > threshold).astype(np.uint8) * 255
        k = max(3, w // 60) | 1
        fg = cv2.morphologyEx(fg, cv2.MORPH_CLOSE, np.ones((k, k), np.uint8))
        contours, _ = cv2.findContours(fg, cv2.RETR_LIST,
                                       cv2.CHAIN_APPROX_SIMPLE)
        boxes = []
        for contour in contours:
            x, y, bw, bh = cv2.boundingRect(contour)
            if (bw > 0.5 * min(w, h) and 0.93 < bw / bh < 1.07
                    and cv2.contourArea(contour) > 0.85 * bw * bh):
                boxes.append((x, y, bw, bh))
        if boxes:
            return max(boxes, key=lambda b: b[2] * b[3])
    raise ValueError("could not find the grid; pass --crop x,y,w,h")


def find_size(board, smallest=4, largest=14):
    """Pick N by checking where the cell boundaries line up."""
    side = 840
    b = cv2.resize(board, (side, side)).astype(np.int16)
    # Share of each column / row that has a sharp colour step.
    px = (np.abs(np.diff(b, axis=1)).max(axis=2) > 10).mean(axis=0)
    py = (np.abs(np.diff(b, axis=0)).max(axis=2) > 10).mean(axis=1)

    scores = {}
    for n in range(smallest, largest + 1):
        step = side / n
        tol = max(3, int(step * 0.08))
        peaks = []
        for k in range(1, n):
            at = int(round(k * step))
            peaks += [px[at - tol:at + tol].max(), py[at - tol:at + tol].max()]
        scores[n] = float(np.percentile(peaks, 15))

    best = max(scores.values())
    if best < 0.05:
        raise ValueError("could not determine the grid size; pass --size N")
    # Divisors of the true N also score well, so take the largest good one.
    return max(n for n, s in scores.items() if s >= 0.6 * best)


def cell_boxes(box, n):
    x, y, w, h = box
    for r in range(n):
        for c in range(n):
            yield (r, c,
                   int(round(x + c * w / n)), int(round(y + r * h / n)),
                   int(round(x + (c + 1) * w / n)),
                   int(round(y + (r + 1) * h / n)))


def cluster(colors, k):
    """Merge the closest colour groups (complete linkage) until k remain."""
    d = np.linalg.norm(colors[:, None] - colors[None, :], axis=2)
    np.fill_diagonal(d, np.inf)
    groups = {i: [i] for i in range(len(colors))}
    while len(groups) > k:
        i, j = divmod(int(np.argmin(d)), len(colors))
        groups[i] += groups.pop(j)
        merged = np.maximum(d[i], d[j])
        d[i, :] = d[:, i] = merged
        d[i, i] = np.inf
        d[j, :] = d[:, j] = np.inf
    labels = np.zeros(len(colors), dtype=int)
    # Number regions in reading order.
    for new, members in enumerate(sorted(groups.values(), key=min)):
        labels[members] = new
    return labels


def is_connected(regions, region_id):
    todo = {(r, c) for r, row in enumerate(regions)
            for c, v in enumerate(row) if v == region_id}
    stack = [todo.pop()]
    while stack:
        r, c = stack.pop()
        for nb in ((r + 1, c), (r - 1, c), (r, c + 1), (r, c - 1)):
            if nb in todo:
                todo.remove(nb)
                stack.append(nb)
    return not todo


def parse_screenshot(img, size=None, crop=None, cat_threshold=0.30):
    """Return (regions, locked_cats, grid_box)."""
    found = None if crop else find_tile_grid(img)
    if found and (size is None or size == found[1]):
        box, n = found
    else:
        box = crop or find_grid(img)
        x, y, w, h = box
        n = size or find_size(img[y:y + h, x:x + w])
    lab = cv2.cvtColor(img, cv2.COLOR_BGR2LAB).astype(np.float32)

    colors, centres = [], []
    for _, _, x0, y0, x1, y1 in cell_boxes(box, n):
        cell = lab[y0:y1, x0:x1]
        ch, cw = cell.shape[:2]
        yy, xx = np.mgrid[0:ch, 0:cw]
        # Distance to the nearest cell edge, as a fraction of the cell.
        depth = np.minimum(np.minimum(yy / ch, 1 - yy / ch),
                           np.minimum(xx / cw, 1 - xx / cw))
        colors.append(np.median(cell[(depth > 0.08) & (depth < 0.18)], axis=0))
        centres.append(cell[depth > 0.25])
    colors = np.array(colors)

    labels = cluster(colors, n)
    regions = labels.reshape(n, n).tolist()
    broken = [i for i in range(n) if not is_connected(regions, i)]
    if broken:
        print(f"Warning: regions {broken} are not connected; colours or grid "
              "size may be misread.", file=sys.stderr)

    # A cat icon covers much of the centre. A thin X mark does not.
    cats = []
    for i, centre in enumerate(centres):
        icon = np.linalg.norm(centre - colors[i], axis=1) > 20
        white = ((centre[:, 0] > 217)
                 & (np.linalg.norm(centre[:, 1:] - 128, axis=1) < 15))
        if icon.mean() > cat_threshold and (icon & ~white).mean() > 0.15:
            cats.append(divmod(i, n))
    return regions, cats, box


# ---------------------------------------------------------------- output

def print_regions(regions):
    for row in regions:
        print(" ".join(f"{v!s:>2}" for v in row))


def print_solution(n, solution):
    cats = set(solution)
    for r in range(n):
        print(" ".join("C" if (r, c) in cats else "." for c in range(n)))


def save_annotated(img, box, n, solution, locked, path):
    out = img.copy()
    for r, c, x0, y0, x1, y1 in cell_boxes(box, n):
        if (r, c) not in solution:
            continue
        centre = ((x0 + x1) // 2, (y0 + y1) // 2)
        size = x1 - x0
        thick = max(2, size // 16)
        # Green = already on the board, red = you need to place it.
        color = (0, 150, 0) if (r, c) in locked else (0, 0, 220)
        for col, t in (((255, 255, 255), thick * 2), (color, thick)):
            cv2.circle(out, centre, int(size * 0.34), col, t, cv2.LINE_AA)
        scale = size / 55
        (tw, th), _ = cv2.getTextSize("C", cv2.FONT_HERSHEY_SIMPLEX,
                                      scale, thick)
        origin = (centre[0] - tw // 2, centre[1] + th // 2)
        for col, t in (((255, 255, 255), thick * 2), (color, thick)):
            cv2.putText(out, "C", origin, cv2.FONT_HERSHEY_SIMPLEX,
                        scale, col, t, cv2.LINE_AA)
    if not cv2.imwrite(str(path), out):
        raise OSError(f"could not write {path}")


def report(regions, cats):
    """Solve, print, and return the first solution (or None)."""
    solutions = solve(regions, cats)
    if not solutions:
        print("No solution. Check the region grid and locked cats above.")
        return None
    if len(solutions) > 1:
        print("Warning: more than one solution, so the input is probably "
              "wrong. Showing the first.")
    else:
        print("Unique solution:")
    print_solution(len(regions), solutions[0])
    return solutions[0]


def solve_from_grid(regions, cats=()):
    """Fallback: solve a hand-typed region grid, no image needed."""
    return report(regions, cats)


# ---------------------------------------------------------------- main

FALLBACK_REGIONS = [
    [0, 0, 0, 1, 1],
    [2, 0, 1, 1, 1],
    [2, 2, 2, 3, 3],
    [2, 4, 4, 3, 3],
    [4, 4, 4, 4, 3],
]
FALLBACK_CATS = [(0, 0)]


def pair_or_quad(count):
    def parse(text):
        values = tuple(int(v) for v in text.split(","))
        if len(values) != count:
            raise argparse.ArgumentTypeError(f"need {count} numbers: {text}")
        return values
    return parse


def main():
    ap = argparse.ArgumentParser(description="Meowdoku solver")
    ap.add_argument("image", nargs="?", help="screenshot to solve")
    ap.add_argument("--size", type=int, help="override grid size N")
    ap.add_argument("--crop", type=pair_or_quad(4), help="grid box x,y,w,h")
    ap.add_argument("--cats", type=pair_or_quad(2), nargs="*",
                    help="override locked cats, e.g. 0,3 5,1 (empty = none)")
    ap.add_argument("-o", "--output", help="annotated image path")
    args = ap.parse_args()

    if not args.image:
        print("No image given; using the hardcoded fallback grid.")
        cats = FALLBACK_CATS if args.cats is None else args.cats
        solve_from_grid(FALLBACK_REGIONS, cats)
        return

    img = cv2.imread(args.image)
    if img is None:
        sys.exit(f"Cannot read image: {args.image}")
    try:
        regions, cats, box = parse_screenshot(img, args.size, args.crop)
        if args.cats is not None:
            cats = args.cats
        n = len(regions)
        print(f"Grid {n}x{n} at x,y,w,h = {box}")
        print("Regions:")
        print_regions(regions)
        print(f"Locked cats: {cats or 'none'}")
        solution = report(regions, cats)
    except ValueError as err:
        sys.exit(f"Error: {err}\nTry --size / --crop / --cats, or edit "
                 "FALLBACK_REGIONS and run without an image.")
    if solution is None:
        sys.exit(1)

    src = Path(args.image)
    out = args.output or src.with_name(src.stem + "_solved.png")
    save_annotated(img, box, n, set(solution), set(map(tuple, cats)), out)
    print(f"Saved {out}")


if __name__ == "__main__":
    main()
