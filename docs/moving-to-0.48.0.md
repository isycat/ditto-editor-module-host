# Host 0.48.0

## Chips on a page (compose-lib 1.0.13)

A page's filter chips are Material 3's (EDITOR-ALIGN-26): 32 high, 12 px corners, round while on, with the check in the icon's
place. A page puts them in compose-lib's `DittoPage { … }`, 8 px apart; everything else in it is at the standard size, 40 high, and
chips beside a field are centred on it. A dialog's own chips stay 40, and those in compact views and narrow windows are as before.

## Texts say "type", never "kind"

The host's own messages do (EDITOR-ALIGN-26): "no type of file Notes opens takes it". A program's own texts are its own to change:
`NamedThing.kind`, names of its file types, labels of its settings.
