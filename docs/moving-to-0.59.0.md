# Host 0.59.0

It takes compose-lib 1.0.55 and compose-kmp 1.13.0-31.

## Keys are drawn as keys

A shortcut in a menu and in a tooltip stands on rounded tiles, one a key, as in Quick search. A program changes nothing: its menus are a little wider
where they have keys. Other words at a row's end stay plain text. A tooltip whose text ends in its keys, "Reload (Ctrl+R)", has them drawn too; a key
alone needs two spaces before it, "Play  (Space)".

A sentence with keys in it takes `KeyedLabel(text, keys)` (toolkit-widgets) in place of `Label`.

## The view cube is the original one again

`ViewCube` is 120 wide, not 84, with long X, Y and Z axes, their letters and larger names. A program that keeps other things clear of the cube by a number
of its own takes `ViewCubeSize` for it, or panels and buttons lie over the cube.
