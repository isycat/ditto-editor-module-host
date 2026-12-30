# Host 0.62.0

It takes compose-lib 1.0.63 and compose-kmp 1.13.0-32. A program that uses none of what is new changes nothing.

## Questions that wait for work under way

`LocalQuestions.current?.held = true` while a drag, a pick, typing or a waiting tool is under way keeps the view's questions back: none shows and none has the
keyboard, and each keeps its place. Set it to false as the work ends; the one asked first then shows, and takes Enter and Escape at once. The view's notices
wait all the while.

`LocalQuestions.current?.standing` is the question that shows, with its `text` and `answers`, `accept()` for Enter's answer and `dismiss()` for Escape's, for a
program's own keymap or its tests. It is null while the questions are held, out of sight or under a dialog. An order or a list of a program's own can go.

## Buttons of one weight in a row

`ActionRow(actions, icons = false)` (compose-lib's ditto parts) shows two or more plain buttons by their words alone while they fit, and all of them as icons
where they don't, in place of a plain row. Without `icons` the row looks as before.

## A press on a constraint's sign

The main button pressed on a sign of `SketchMarks` stays with it, where the view under it could take it for a press on what is drawn there.
