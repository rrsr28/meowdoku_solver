import hashlib

import cv2
import numpy as np
import streamlit as st

import meowdoku_solver as m

st.set_page_config(page_title="Meowdoku Solver", page_icon="🐱")
st.title("Meowdoku Solver")

upload = st.file_uploader("Upload a screenshot of your level",
                          type=["png", "jpg", "jpeg", "webp"])
if upload is None:
    st.stop()

data = upload.getvalue()
img = cv2.imdecode(np.frombuffer(data, np.uint8), cv2.IMREAD_COLOR)
if img is None:
    st.error("That file could not be opened. Use a PNG or JPEG screenshot.")
    st.stop()

try:
    regions, detected, box = m.parse_screenshot(img)
except ValueError:
    st.error("No puzzle grid found. Upload the full screenshot with no popup "
             "covering the board.")
    st.stop()

n = len(regions)
cats = st.multiselect(
    "Cats already on the board (correct this if detection is wrong)",
    options=[(r, c) for r in range(n) for c in range(n)],
    default=detected,
    format_func=lambda p: f"Row {p[0] + 1}, column {p[1] + 1}",
    key=hashlib.md5(data).hexdigest(),  # reset for each new screenshot
)

try:
    solutions = m.solve(regions, cats)
except ValueError as err:
    st.error(f"Cannot solve: {err}.")
    st.stop()

if not solutions:
    st.error("No solution. Check the cats listed above.")
    st.stop()
if len(solutions) > 1:
    st.warning("More than one answer fits, so something was misread. "
               "Showing the first.")
else:
    st.success(f"{n}×{n} solved. This is the only answer.")

out = img.copy()
locked, solution = set(cats), set(solutions[0])
for r, c, x0, y0, x1, y1 in m.cell_boxes(box, n):
    if (r, c) in solution:
        centre = ((x0 + x1) // 2, (y0 + y1) // 2)
        radius = int((x1 - x0) * 0.3)
        ring = (0, 150, 0) if (r, c) in locked else (255, 255, 255)
        cv2.circle(out, centre, radius, (64, 36, 46), -1, cv2.LINE_AA)
        cv2.circle(out, centre, radius, ring, max(2, radius // 5), cv2.LINE_AA)

# Show just the board on screen; the download keeps the whole screenshot.
x, y, w, h = box
st.image(out[max(0, y):y + h, max(0, x):x + w], channels="BGR")
st.caption("Green ring: already on the board. White ring: place a cat here.")
ok, png = cv2.imencode(".png", out)
if ok:
    st.download_button("Download solved image", png.tobytes(),
                       "meowdoku_solved.png", "image/png")
with st.expander("Grid view"):
    st.code("\n".join(" ".join("C" if (r, c) in solution else "."
                               for c in range(n)) for r in range(n)))
