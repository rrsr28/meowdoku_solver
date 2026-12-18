# Meowdoku Solver

Solves Meowdoku (a one-star Star Battle puzzle) from a screenshot. There are two ways to use it:

- **Streamlit web app:** upload a screenshot and get the solved board back.
- **Android overlay:** a floating button over the game that draws the cats on the board for you.

## The puzzle

The board is an N × N grid split into N coloured regions. Place N cats so that:

1. every row has exactly one cat,
2. every column has exactly one cat,
3. every colour region has exactly one cat,
4. no two cats touch, including diagonally.

Some levels start with cats already on the board.

## Repository layout

```
app.py                      Streamlit interface
meowdoku_solver.py          Screenshot parsing, solver and command line tool (Python)
requirements.txt            Python dependencies for the Streamlit app
android/                    Android overlay app (Kotlin), see android/README.md
.github/workflows/          Builds the Android APK on GitHub
```

The Streamlit app only uses the files at the top level. The `android/` folder does not affect it.

## What I built

- **Screenshot reading:** finds the board from its coloured tiles, works out N, groups the cells by colour and detects cats already placed.
- **A solver** using backtracking with the MRV heuristic, which also checks that the answer is unique.
- **A Streamlit app** to upload a screenshot, correct the detected cats if needed, and download the solved image.
- **A command line tool** that does the same and also accepts a hand-typed region grid.
- **An Android overlay** that captures the screen on demand, solves the board on the phone and draws the markers over the game. The solver and reader are ported to Kotlin.

## Run the web app

```bash
pip install -r requirements.txt
streamlit run app.py
```

To host it, deploy this repository on Streamlit Community Cloud with `app.py` as the main file.

From the command line:

```bash
python meowdoku_solver.py screenshot.png
python meowdoku_solver.py screenshot.png --cats 0,3 5,1   # set placed cats (row,col from 0)
python meowdoku_solver.py screenshot.png --size 9 --crop 20,537,679,678
python meowdoku_solver.py                                 # built-in example grid
```

## Android overlay

Install the APK built by the **Build Android APK** workflow (Actions tab, artifact `meowdoku-overlay-apk`), open the app, tap Start, then open the game and tap the purple cat button. Full steps are in [android/README.md](android/README.md).

Privacy: the app has no internet permission, and screen frames are processed in memory and not saved. The screen is captured only while the overlay runs and only when the button is tapped.

## Testing and limits

- The Python parser and solver passed 96 generated screenshots (5×5 to 12×12). The solver matched brute force on the generated boards up to 8×8.
- The Python version solved a real 9×9 screenshot (level 14).
- The Kotlin reader and solver were compiled and run on the same real screenshot and gave the same solution. They also read 40 generated boards (5×5 to 12×12) correctly.
- The Android overlay itself (capture, button, markers) works on the phone it was installed on. Other devices and Android versions are untested.
- Detection of already-placed cats has only been tested with drawn stand-ins, not real in-game icons.
- It expects a clear, unobstructed board. Themes with very similar region colours may be misread.

---

# Algorithm and data structures

This part describes the underlying problem on its own terms.

## Problem statement

**Input:** an N × N grid, a labelling that assigns each cell to one of N regions, and an optional set of pre-selected cells.

**Output:** a set of N cells such that each row, column and region contains exactly one, and no two selected cells are adjacent in any of the 8 directions.

This is the one-star variant of *Star Battle*.

## Model: constraint satisfaction

- There are **3N units**: N rows, N columns, N regions. Each needs exactly one selected cell.
- Two cells **conflict** if they share a row, column or region, or are adjacent.
- Selecting a cell removes every conflicting cell from consideration.

In graph terms, make each cell a vertex and join conflicting cells. A solution is an **independent set of size N** in that graph.

## Technique: backtracking with MRV and forward checking

- **Backtracking:** depth-first search over partial selections, undoing a choice when it leads to a dead end.
- **MRV (Minimum Remaining Values):** always branch on the unfilled unit with the fewest available cells. Forced moves (one option) are taken first, and impossible states (zero options) are detected at once.
- **Forward checking:** after each selection, remove all conflicting cells immediately.
- **Uniqueness check:** stop after the second solution. One result proves the answer is unique.

Because rows, columns and regions are all treated as units, MRV can use whichever constraint is tightest.

### Pseudocode

```
SEARCH(open, units, chosen):
    if units is empty:
        record chosen
        return
    u = the unit in units minimising |u ∩ open|        # MRV
    for each cell x in u ∩ open:
        if two solutions are recorded: return
        SEARCH(open − conflicts[x],                    # forward checking
               units not containing x,
               chosen + {x})
```

If `u ∩ open` is empty, the loop does nothing and the search backtracks.

Pre-selected cells are applied before the search starts. If two of them conflict, the input is rejected.

## Data structure: bitmasks

Each set of cells is one integer with N² bits, where cell (r, c) is bit `r·N + c`.

| Operation | Expression |
|---|---|
| Available cells in a unit | `unit & open` |
| Remove conflicting cells | `open & ~conflicts[x]` |
| Is a unit satisfied by x? | `unit >> x & 1` |
| Take the lowest option | `m & -m` |

`conflicts[x]` is computed once for every cell. Backtracking needs no explicit undo, because each recursive call receives new values and the caller's stay unchanged.

## Complexity

Let `w` be the machine word size. An N²-bit set operation costs O(N²/w).

### Time

| Step | Cost |
|---|---|
| Build the 3N unit masks | O(N³) cell tests |
| Build the N² conflict masks | O(N⁴) cell tests |
| One search node (scan and filter up to 3N units) | O(N³/w) |
| Search, worst case | **O(N! · N³/w)** |

**Why N!:** with d cells chosen, N − d rows are unfilled and each can only use the N − d unused columns. MRV picks the smallest unit, so a node at depth d has at most N − d children. The product over all depths is at most N!.

The bound is very loose. The adjacency and region rules prune most of the tree.

### Space

| Item | Cost |
|---|---|
| Conflict table | O(N⁴/w) |
| Recursion stack (depth ≤ N) | O(N³/w + N²) |

### Measured effect of MRV

Search nodes visited until the search finished, with forward checking in both columns:

| Board | Fixed row order | MRV over all units |
|---|---|---|
| Real 9×9 puzzle | 2192 | 22 |
| 8×8, median of 30 generated puzzles | 457.5 | 13 |

## Why not other approaches

| Approach | Note |
|---|---|
| Brute force over column permutations | O(N! · N), with no pruning |
| Dynamic programming, row by row with bitmasks | Must remember used columns, used regions and the last column: about O(4^N · N²) time. A better worst-case bound, but more memory and no benefit at these sizes |
| Dancing Links (Algorithm X) | Rows, columns and regions fit exact cover well. Adjacency needs extra "at most one" constraints |
| SAT or ILP solver | Works, but adds a heavy dependency for a tiny search |

## Algorithms used to read the grid from an image

Let P be the number of pixels, T the number of candidate tiles and M = N² the number of cells.

| Step | Algorithm | Time |
|---|---|---|
| Find tiles | Colour threshold, then connected-component labelling (4-connectivity) | O(P) |
| Keep the board's tiles | Largest group of similar-sized squares | O(T²) |
| Find rows and columns | Sort tile centres and split at large gaps | O(T log T) |
| Sample cell colours | Median of a ring near each cell's edge, in Lab colour space | O(P log P) at most |
| Group cells into N regions | Agglomerative clustering, complete linkage | O(M³) = O(N⁶) |
| Sanity check | Depth-first search that each region is connected | O(N³) |

The clustering is the least efficient step on paper, but M is only 81 for a 9×9 board. A priority queue or the nearest-neighbour chain algorithm would reduce it if larger grids were ever needed.

If tile detection fails, a fallback looks for one large square outline and infers N from where colour edges line up.

## Concepts covered

Backtracking, depth-first search, constraint satisfaction, heuristics (MRV), pruning (forward checking), bit manipulation, graph independent sets, connected components, hierarchical clustering.
