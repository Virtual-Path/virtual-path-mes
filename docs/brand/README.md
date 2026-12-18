# Visual identity

Brand kit for Virtual Path MES. The emblem is a machined octagonal plate — a square with its four
corners cut at 45° — carrying a constructed geometric `M` split along its vertical centre axis: the
left half in paper (or ink on the inverted plate), the right half in path blue. The `MES` wordmark is
built from the same vocabulary: horizontal, vertical and 45° edges only, one stroke weight and one
chamfer angle across all three letters. Every asset is rendered through the Sigilgen MCP `render_scene`
tool as an editable `.scene.json` document. Every SVG is flat vector geometry and every PNG is a
1024 px preview.

## The mark

Manufacturing execution is where a plan becomes a physical unit; routing is the path that gets it
there. The emblem states both in one rigid badge: an octagon plate with its corners machined at 45°,
a bold constructed `M` reversed out of it, and the right half of the `M` set in path blue so the
letter itself becomes the executed path while the left half carries the ground tone. On dark surfaces
the plate inverts to paper with an ink left half and the same blue right half. The geometry is
mirrored on the vertical axis and centred on measured ink, so the mark reads as one whole block from a
16 px favicon to a poster.

The wordmark is drawn as filled geometry rather than set in a stock typeface. `M` repeats the
emblem's proportions (340 × 300, 64-unit stems, 96-unit shoulders) with both outer shoulders cut at
45°; `E` is three equal 64-unit bars and a 64-unit stem with a 45° cut on the top-left corner and the
lower arm tip; `S` is an angular two-bowl letter built on the same grid with matching 45° chamfers at
its four outer corners. Every letter shares the 300-unit cap line, the same baseline and the same
weight, and the `M` is split down its centre at 170 units. Nothing relies on a system font.

The lockup pairs the octagon tile with a tracked `VIRTUAL PATH` descriptor and a single blue square
node above the dominant `MES`. The posters carry the Virtual Path family's method-sheet language:
ink `#0A0B0D`, paper `#F2F0E9` and path blue `#0A84FF`, a faint 45° diamond drafting grid,
registration crosses, Plex Mono corner labels and a blue-node capability footer.

## Files

| File | Use |
| --- | --- |
| `logo-dark.svg` / `logo-dark.png` | Primary poster on dark surfaces: ink field, paper plate and wordmark, blue right half |
| `logo.svg` / `logo.png` | Inverted light-surface poster: paper field, ink plate and wordmark, same blue right half |
| `icon.svg` / `icon.png` | Octagon badge icon: ink plate with paper left half and path-blue right half |
| `mark.svg` / `mark.png` | Standalone split `M` for dark surfaces (paper left, path blue right) |
| `mark-light.svg` / `mark-light.png` | Standalone split `M` for light surfaces (ink left, path blue right) |
| `wordmark.svg` / `wordmark.png` | Horizontal lockup on light surfaces: ink plate, `VIRTUAL PATH`, blue node and `MES` |
| `wordmark-dark.svg` / `wordmark-dark.png` | Horizontal lockup on dark surfaces: paper plate, paper type, blue node and `MES` |
| `favicon.ico` | Multi-size browser icon rebuilt from `icon.png` at 16, 24, 32, 48, 64, 128 and 256 px |
| `*.scene.json` | Editable Sigilgen scene document for each asset (open in the studio or pass to `render_scene`) |

The frontend serves `mes-frontend/public/favicon.svg`, `favicon.ico` and `logo.png` (the octagon
badge) from this kit, plus tight-cropped `brand-wordmark.svg` and `brand-wordmark-dark.svg`
(744 × 232 viewBox) for the login panel and README. The WPF simulator carries the badge as
`mes-device-simulator-wpf/Assets/AppIcon.png` / `AppIcon.ico` in its window header and taskbar icon.

## Colours

| Role | Hex | Where |
| --- | --- | --- |
| Ink | `#0A0B0D` | Dark field, light-theme plate and wordmark, dark-theme plate glyph |
| Paper | `#F2F0E9` | Light field, dark-theme plate and wordmark, light-theme plate glyph |
| Path blue | `#0A84FF` | Right half of every `M`, descriptor nodes, accent squares |
| Annotation | `#8D9198` / `#9A9EA6` | Registration crosses and corner labels on the light / dark logo |

## Typography

`MES` and the emblem are custom geometry compiled as filled polygons, so no font file is needed for
the mark. The supporting lockup and poster labels are outlines compiled from Sigilgen's brain:
Archivo Expanded Black for the family name, Inter SemiBold for the `VIRTUAL PATH` descriptor and
IBM Plex Mono for the corner and capability lines.

## Regenerating

The scenes are plain JSON. Change a fill, layout or title in any `*.scene.json` and call `render_scene`
through the Sigilgen MCP server with an `outputDir`; it rewrites the matching `.svg`, `.scene.json`
and `.png` in place. Rebuild `favicon.ico` from `icon.png` whenever the badge changes, and re-crop the
two `brand-wordmark*.svg` copies from `wordmark*.svg` (ink box `140 396 744 232`).
