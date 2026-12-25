# Host 0.45.0

## New

- Files a person attaches to F12 feedback go to dittoSPACE with it (EDITOR-ALIGN-17). They are there as its page opens in
  the browser. A file over one of dittoSPACE's limits is not sent, and a notice names it and the limit; the rest still
  goes. Files are sent as they are: names of home directories are taken out of the report and of the program's own text
  files, not out of a person's.
- What a program attaches (`BugSource.attachments`) is sent whole. Until now a file over 128 KB was left out without a word.
- Feedback that could not be submitted or saved comes back in its card, with everything that was written.

## If your program has a `BugSubmitter` of its own

It works as before and sends no attached files. To send them, override the `submit` that is given `files` and say in its
answer which were not sent.
