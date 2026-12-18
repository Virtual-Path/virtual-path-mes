# Visual identity

Brand kit for Virtual Path MES. The emblem is a flat isometric unit — a regular hexagon split into
three rhombic faces — paired with a custom geometric `MES` wordmark built on the same lattice. Every
asset is rendered through the Sigilgen MCP `render_scene` tool as an editable `.scene.json` document.
Every SVG is flat vector geometry and every PNG is a 1024 px preview.

## The mark

Manufacturing execution is the moment a plan becomes a physical unit. The emblem states that in three
flat planes: a path-blue top face for the execution path, a paper or ink left face carrying the
application's ground tone, and a warm grey right face that gives the block its volume. No gradients,
no contours and no shadows — only three clean rhombi on a strict 30°/60° isometric grid, with enough
margin around the block to breathe at every size from a 16 px favicon to the poster.

The wordmark is drawn as filled geometry rather than a stock typeface. `M` repeats the 64-unit stroke
and 96-unit shoulders of the emblem, `E` is three full-width bars with generous counters, and `S` is
two offset elliptical bowls with flat horizontal terminal cuts. The letters sit on a 300-unit cap
height with measured optical gaps. Beside the tile, the factory label is a small tracked
`VIRTUAL PATH` line with a single blue square node above the dominant `MES`; on the poster the same
node and label sit under the wordmark, above the mono capability line.

The composition follows the Virtual Path family: ink `#0A0B0D`, paper `#F2F0E9` and path blue
`#0A84FF`, a faint diamond drafting grid, registration crosses and Plex Mono corner labels.

## Files

| File | Use |
| --- | --- |
| `logo-dark.svg` / `logo-dark.png` | Primary poster on dark surfaces: ink field, paper wordmark and blue cube top |
| `logo.svg` / `logo.png` | Inverted light-surface poster: paper field, ink wordmark and pale cube faces |
| `icon.svg` / `icon.png` | Rounded-square app tile: ink tile with the flat isometric unit |
| `mark.svg` / `mark.png` | Standalone emblem for dark surfaces (paper left face, slate right face) |
| `mark-light.svg` / `mark-light.png` | Standalone emblem for light surfaces (ink left face, pale right face) |
| `wordmark.svg` / `wordmark.png` | Horizontal lockup on light surfaces: icon tile, `VIRTUAL PATH`, blue node and `MES` |
| `wordmark-dark.svg` / `wordmark-dark.png` | Horizontal lockup on dark surfaces: paper type over the same tile |
| `favicon.ico` | Multi-size browser fallback rebuilt from `icon.png` at 16, 24, 32, 48, 64, 128 and 256 px |
| `*.scene.json` | Editable Sigilgen scene document for each asset (open in the studio or pass to `render_scene`) |

The frontend serves `mes-frontend/public/favicon.svg`, `favicon.ico` and `logo.png` (the rounded app
tile) from this kit. The WPF simulator carries the same tile as `mes-device-simulator-wpf/Assets/`
`AppIcon.png` / `AppIcon.ico` in its window header, taskbar icon and window title. The READMEs use
the square poster logo (`logo.png` / `logo-dark.png`) as the theme-aware hero image.

## Colours

| Role | Hex | Where |
| --- | --- | --- |
| Ink | `#0A0B0D` | Dark field, light-theme type, app tile, light-theme cube face |
| Paper | `#F2F0E9` | Light field, dark-theme type, dark-theme cube face |
| Path blue | `#0A84FF` | Cube top face, descriptor nodes, accent squares |
| Pale stone | `#CFC9BC` | Light-theme cube right face |
| Slate | `#4E535C` | Dark-theme cube right face and tile cube shadow face |
| Annotation | `#8D9198` / `#9A9EA6` | Registration crosses and corner labels on the light / dark logo |

## Typography

`MES` is custom geometry compiled as filled polygon paths, so no font file is needed for the mark.
The supporting lockup labels are outlines compiled from the generator's brain: Archivo Expanded
Black for the wordmark family name, Inter SemiBold for the descriptor and IBM Plex Mono for the
technical labels. Nothing here relies on a system font.

## Regenerating

The scenes are plain JSON. Change a fill, layout or title in any `*.scene.json` and call `render_scene`
through the Sigilgen MCP server with an `outputDir`; it rewrites the matching `.svg`, `.scene.json`
and `.png` in place. Rebuild `favicon.ico` from `icon.png` whenever the tile changes.
