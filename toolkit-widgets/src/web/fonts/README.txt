Toolkit Interface: the web apps' interface font.

A Modified Version of Selawik 1.01 (Microsoft, SIL Open Font License 1.1, Selawik-LICENSE.txt), made to Segoe UI's
measures so that a page lays text out as the desktop apps do in Segoe UI. Changed from Selawik: the hhea ascent,
descent and line gap are set to Segoe UI's (2210, -514, 0; Selawik carries them already as its Windows metrics), the
DSIG table is dropped, and the font is renamed, as the licence asks of a modified version (Selawik is a Reserved Font
Name). The glyphs are Selawik's, unchanged. toolkit-widgets/tools/interface-fonts.py makes each weight from
Selawik's release:

  python3 interface-fonts.py selawk.ttf interface-regular.ttf "Toolkit Interface" Regular

The weights: selawkl (Light), selawksl (SemiLight), selawk (Regular), selawksb (SemiBold), selawkb (Bold).
