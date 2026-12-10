# Redrawing only what changed (IDE-77)

## Why

One 260x260 GIF animating in a Markdown file, 10 s at rest, on the same CI runners:

| | Linux | Windows |
|---|---|---|
| Chromium | 1.2% of a core | 1.6% |
| dittoCODE (scene test) | 4% | 5% |

In the real window in the cloud (software OpenGL), dittoCODE used 22.4% of a core against Chromium's 2.5%. Java
threads took about 0.5 s of the 10 s. The rest was drawing the whole window again for each of the picture's frames:
`SceneWindow.render` clears the surface and draws the root layer every frame. Chromium redraws only the damaged
rectangle. The target is at or below Chromium's CPU on the same machine, Linux and Windows, measured on the real
window.

## Design

1. **Damage, from Compose's layers.** Before a frame draws, a pass over the layer tree finds what changed since the
   last frame: a layer re-recorded, a layer whose transform, alpha, clip or size changed, a layer added or removed.
   Each contributes the union of its old and new bounds on the window, in device pixels. Each layer keeps the bounds
   and transform it was last drawn with. This is how Android's renderer finds damage (HWUI's damage accumulator).
   A layer that cannot say where it draws (a shadow, a blur, a layer drawn outside its bounds) damages the whole
   window, so the result is never wrong, only sometimes slower.
2. **A retained picture.** The frame draws into a surface that keeps its pixels between frames: an offscreen texture
   on OpenGL and Metal, the canvas with `preserveDrawingBuffer` in a browser. Each frame clips to the damage and draws
   the root layer. Skia's recordings carry an R-tree (skiko's `RenderNode` records with one), so draws outside the
   clip are skipped, not replayed.
3. **Present.** The texture goes to the window as it does now. Where the system takes a damaged region
   (`EGL_KHR_swap_buffers_with_damage`, DXGI `Present1` dirty rectangles, X11 Present's update region), it gets
   the damage too.

The frame decides all of this in common code. Each platform's surface only keeps its pixels and presents.

## Measured first (12-09, step 1)

Before any Compose change, the saving with the damage known exactly (scratch branch `damage-measure`,
`DamageMeasureScratchTest`): a code editor's window at 1600x1000 (a file list, 60 lines of code, a caret, a status
bar), cloud container, Mesa's software OpenGL, process CPU over each scenario, two runs (second run shown; the first
within 0.7 points):

| Scenario | Whole window | Clipped to the damage, on the window's surface | Clipped, kept surface copied each frame |
|---|---|---|---|
| Caret blink (2 Hz) | 4.7% of a core, 23.5 ms a frame | 1.0%, 5.0 ms | 3.5%, 17.5 ms |
| Typing (10 keys/s, one line) | 22.3%, 22.5 ms | 7.3%, 7.3 ms | 18.4%, 18.5 ms |
| Scrolling (60 fps, the editor) | 81.8%, 15.0 ms | 81.9%, 14.8 ms | 124.3%, 22.5 ms |

So: clipping saves 3 to 4.5 times where the damage is small, nothing where it is the editor (scrolling, as expected),
and a kept surface copied to the window every frame (a snapshot and a draw) costs nearly what it saves. Step 2 therefore
keeps the window's own back buffer where the system says what it holds (`GLX_EXT_buffer_age`, `EGL_EXT_buffer_age`,
which Mesa has), drawing the union of the damage since that buffer was drawn, and draws the whole window where it does
not say; not an offscreen copy.

## Compose files carried

One Compose file changes, and one is added, both in `ui-graphics`; `ui` is untouched.

- `ui-graphics` `skikoMain/.../layer/SkiaGraphicsLayer.skiko.kt`: each layer keeps the device rectangle it was last
  drawn at (its bounds through the canvas' matrix in `draw`) and whether it was re-recorded or a drawing property
  (transform, alpha, clip, size) changed since; `draw` adds the old and new rectangles of a changed layer to the frame's
  damage, and a released layer its last one.
- A new file beside it holds the frame's damage, which the host reads and clears once a frame.

Every drawing is in some layer: the root node gives the root its own graphics layer
(`RootNodeOwner.skiko.kt`, `owner.root.draw(canvas, graphicsLayer = null)`: "the root node will provide the root
graphics layer"), and every `invalidate()` of an owner layer (`GraphicsLayerOwnerLayer.skiko.kt`) reaches the window
through a re-record of its `GraphicsLayer`. So the layers alone see every change; the picture-identity check (below)
is what proves it.

On the JVM and in the browser, `ui-graphics` is built from Compose's sources at the release in use, as compose-native
already builds it for Linux and Windows, and substituted for JetBrains' artifact; the rest of Compose stays JetBrains'.

## What step 1's implementation found (12-10)

Read in Compose 1.12.2 and skiko 0.150.2's sources (`RenderNode.cpp`) and checked on skiko 0.150.2:

- A child layer is not drawn by Kotlin each frame. The parent's recording holds the child's `RenderNode` as an
  `SkDrawable`, and Skia replays it natively. `GraphicsLayer.draw` runs only while the parent records. So the damage
  cannot be gathered in `draw`. It needs a pass over the layer tree before each frame. Each layer keeps its children
  and the matrix it was drawn with in its parent, and the pass applies each layer's own matrix (`RenderNode::updateMatrix`,
  the HWUI order).
- A layer drawn without a clip (most of Compose's) may draw anywhere, so its damage needs the bounds of what it drew.
  skiko measures them (an R-tree recording when the node has no clip), but keeps them inside the native node:
  `RenderNode` exposes no content bounds, and the recording ends as an `SkDrawable` whose bounds are the recording's
  cull. A picture recorded with an R-tree does give them (`Picture.cullRect` trimmed to what was drawn, checked), but a
  picture snapshots every child drawable, and Kotlin cannot record a layer's own draws a second time without running
  its drawing code twice.

So exact damage needs one small change in skiko: a `RenderNode` that reports the bounds its recording measured (the
R-tree's bound at `endRecording`). That change goes to JetBrains (skiko) with the Compose damage pass. Carrying our
own skiko meanwhile means building Skia's bindings for every system and the browser, which costs far more than it
saves. Using layout bounds instead would be wrong for content drawn outside its layer.

## Upstream

The damage pass belongs in Compose, so we propose it to JetBrains (compose-multiplatform-core) with its tests and the
numbers above, and carry it only until it is released. The frame asks for damage through one call. Where that call
returns nothing (Compose without the pass), it redraws the whole window as today. Dropping our copy of the three
files once JetBrains ships the pass therefore changes nothing else.

## Order

1. The damage pass and its unit tests (layers re-recorded, moved, removed; a layer without bounds damages all).
2. The retained surface and clipped drawing on the JVM (OpenGL, Metal), checked picture for picture against a full
   redraw on every frame of the tenets file and the host's picture tests.
3. The same on native and in the browser.
4. Measured against Chromium on the CI runners, Linux and Windows.
5. The proposal to JetBrains.
