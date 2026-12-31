# Host 0.70.0

## A page recommends the program's desktop app

On the first visit a page recommends the program's native app, as a notice: "No thx, boomer 💅" is never asked again, "maybe later" is in a
week, and "yes!" opens the newest release in a new tab ([updates.md](updates.md#in-a-browser)).

What a program does: it gives its `EditorProgram` the same `updates` in the page as on a desktop. One whose page has them already does
nothing, and one that gives none there shows no such notice.
