# Local application icons

The public repository does not include the customized character icons. Add the
following files before creating desktop or Android release packages:

- `icon.png` — 1024 × 1024 PNG, used by Android and as the icon source.
- `icon.icns` — macOS application icon.
- `icon.ico` — Windows application icon.

These three filenames are ignored by Git so locally generated character art is
not uploaded accidentally.
