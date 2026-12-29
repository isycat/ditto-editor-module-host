# Host 0.52.0

It brings compose-lib 1.0.22.

## The licences of what a program holds (EDITOR-224)

- `ProgramAbout(licences = { listOf(Licence(name, text), …) })`: About then has the link "Third-party licences" by itself, under the
  program's own `links`, to a dialog with the names at the left and the chosen one's text at the right. The texts are asked for each time
  it is pressed, and may be read from files there. A read that fails is told in the window.
- A program takes out its own dialog, and its own link to it in `links`.
- Without the host's About: `Licences(licences, onClose)` of compose-lib.
