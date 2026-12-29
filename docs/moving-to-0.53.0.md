# Host 0.53.0

## A project opened by a file in it (EDITOR-233)

- Where the document a type opens says another `file` than the one asked for, one that is there and that the program opens, as a project's
  directory opened by the file at its head, that `file` is noted among the recent ones. A document already open of it comes forward, and the
  one just read is closed. Asked for by the same file again, an open project comes forward with nothing read. A program that gave back its
  open document from `FileDocumentType.open` for this takes that out.
