# Host 0.69.0

It takes compose-lib 1.0.70.

## Feedback works in a page, and is in every program's menu

`runBrowserEditor`, `BrowserEditor` and `BrowserScreen` have the feedback card now, as the desktops do. It opens with F8 there, as
F12 opens the browser's own tools. It is sent to dittoSPACE from the page and opens in a new tab, where the person looks it over
and submits it. A page keeps nothing, so its card has one button, "Submit feedback". The report says that it comes from the web, with
the browser, its system and its graphics (WebGPU and whose, or none), and the version `EditorProgram.about` names.

Every program's menu has "Report bug / feedback…" (`FEEDBACK`), with the key where the program binds nothing to it. An order of the
program's own (`menuOrder`) places it by `HostMenu.feedback`; one that leaves it out gets it before About, else after the keyboard
shortcuts. A program whose own menu has an entry of that name keeps that one alone. An entry of a program's own under another name,
as "Report a bug…", goes, or takes the new name.

What a program does:

- **A 3D view, or anything else the graphics card draws in a canvas of the program's own**: `PagePictures.canvas({ canvas }) { drawn -> … }`
  (`toolkit.ui`, in the page alone) as the view comes, and the call it returns as the view goes. The first block names the canvas as it is now,
  or none, so one made anew after the graphics card was lost is taken in. The second draws the last
  frame once more and calls `drawn()` right after, before the browser has its turn: in the same call, or in the frame the program
  next draws in. Without it the view's place in the picture is empty, as a browser empties such a canvas once it is shown.
- **A command of its own for feedback**: its default key is `feedbackKey` (`toolkit.ui`), F12 on a desktop and F8 in a page, and in a
  page too it runs `LocalBugReporter.current?.start()`.
- **A page that sets `BugFiling.source` itself** gives it the program's version. Set to nothing, the host fills it in.

`BugSubmitter.send` is what the card calls now, and `submit` by default; `pressed` comes first, as the person submits.
`SubmittedFeedback.opened` is false where the browser let no tab open: the notice then has "Open".

## A page recommends the program's desktop app

On the first visit a page recommends the program's native app, as a notice: "No thx, boomer 💅" is never asked again, "maybe later" is in a
week, and "yes!" opens the newest release in a new tab ([updates.md](updates.md#in-a-browser)).

What a program does: it gives its `EditorProgram` the same `updates` in the page as on a desktop. One whose page has them already does
nothing, and one that gives none there shows no such notice.

## In every panel

- X/Y/Z, W/H and W/H/D stand in the column of the other rows' values. In a narrow panel all names give way together.
- A number with soft limits stops at them while it is dragged; typing still goes past them. Outside of them, below as above, a yellow line
  stands under the whole field.
- `RangeRow` is a number a person named, with a least and a most of its own under it: `Limits.of(min, max)` makes its limits.

## Fixed

- Linux and macOS: a program opens again by itself after an update's "Now" where it ended faster than what starts it looked. Before,
  the new version was in place, but now and then had to be opened by hand.
- Web: what the page tells screen readers of lies over its control at every interface size, not only at 100%.
