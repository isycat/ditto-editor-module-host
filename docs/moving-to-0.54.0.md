# Host 0.54.0

It takes compose-lib 1.0.33. Up to 1.0.31 a one-line `Field` with `symbols`, too narrow for its text, could end the program: that is mended in it.

## The keyboard after F6

- F6 and Shift F6 show the ring on what they bring the keyboard to, as Tab does, also after a press of the pointer. The view itself has no
  ring. A program changes nothing for it.

## A gesture of one's own (`UndoStack`)

- `openGesture` is the gesture going on, null for none. Keep it after `beginGesture()`, and end or take back that one alone with
  `endGesture(own)` or `cancelGesture(own)`: they change nothing and give false where another has begun since. Without an argument both work
  as before. For a part with an undo of its own in a program that shares the stack, as a text editor.
