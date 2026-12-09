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

## Compose files carried

The damage pass needs three Compose files changed. Nothing else in Compose changes, and skiko's C++ `RenderNode`
is unchanged.

- `ui-graphics` `skikoMain/.../layer/SkiaGraphicsLayer.skiko.kt`: each layer keeps its last drawn bounds and matrix,
  and a flag for a record or a property change since then.
- `ui` `skikoMain/.../node/GraphicsLayerOwnerLayer.skiko.kt`: `invalidate()` and property updates mark the layer.
- `ui` `skikoMain/.../scene/BaseComposeScene.skiko.kt` (and `RootNodeOwner.skiko.kt`): a call that returns the
  frame's damage before `draw(canvas)`.

On the JVM and in the browser, these are built from Compose's sources at the release in use, as compose-native
already builds Compose for Linux and Windows. Only these modules (`ui-graphics`, `ui`) are ours; the rest of Compose
stays JetBrains'.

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
