**English** | [简体中文](README.zh-CN.md)

# Visual identity

Brand kit for Virtual Path MES. The emblem is a 180°-symmetric cut-corner plate — a square with
its top-left and bottom-right corners removed at 45° — carrying three nested chevrons: a layered
delta whose outer chevron is path blue and whose inner two invert against the plate. The `MES`
wordmark is built from the same 45° vocabulary with horizontal, vertical and diagonal edges only;
its `M` carries a path-blue V core that repeats the emblem's chevron. Every asset is rendered through
the Sigilgen MCP `render_scene` tool as an editable `.scene.json` document. Every SVG is flat vector
geometry and every PNG is a 1024 px preview.

## The mark

Manufacturing execution turns plans into physical steps, and routing is the path those steps follow
through the plant. The emblem states that as a stack of three nested chevrons rising along a single
vertical axis — plan, execute, trace — with the outer chevron set in path blue as the active route
and the inner two reversed out of the plate. The plate's two opposite 45° cuts give the badge a
directional, technical silhouette (top-left to bottom-right) rather than a generic seal, and mirror
the diagonal of the chevrons. On dark surfaces the plate inverts to paper with ink inner chevrons and
the same blue outer chevron. Everything is symmetric, grid-aligned and centred on measured ink.

The wordmark is drawn as filled geometry rather than set in a stock typeface. `M` is a 340 × 300
constructed letter with 64-unit stems, 96-unit shoulders, 45°-cut outer shoulders and a path-blue V
core that echoes the emblem; `E` is three equal 64-unit bars and a 64-unit stem with a 45° cut on the
top-left corner and the lower arm tip; `S` is an angular two-bowl letter on the same grid with
matching 45° chamfers at its outer corners. All three letters share the 300-unit cap line, the same
baseline and one stroke weight. Nothing relies on a system font.

The lockup pairs the plate tile with a tracked `VIRTUAL PATH` descriptor and a single blue square
node above the dominant `MES`. The posters carry the Virtual Path family's method-sheet language:
ink `#0A0B0D`, paper `#F2F0E9` and path blue `#0A84FF`, a faint 45° diamond drafting grid,
registration crosses, Plex Mono corner labels and a blue-node capability footer.

## Files

| File | Use |
| --- | --- |
| `logo-dark.svg` / `logo-dark.png` | Primary poster on dark surfaces: ink field, paper plate and wordmark, blue outer chevron and M core |
| `logo.svg` / `logo.png` | Inverted light-surface poster: paper field, ink plate and wordmark, same blue accents |
| `icon.svg` / `icon.png` | Cut-corner badge icon: ink plate with blue outer chevron and paper inner chevrons |
| `mark.svg` / `mark.png` | Standalone chevron delta for dark surfaces (blue outer, paper inner) |
| `mark-light.svg` / `mark-light.png` | Standalone chevron delta for light surfaces (blue outer, ink inner) |
| `wordmark.svg` / `wordmark.png` | Horizontal lockup on light surfaces: ink plate, `VIRTUAL PATH`, blue node and `MES` |
| `wordmark-dark.svg` / `wordmark-dark.png` | Horizontal lockup on dark surfaces: paper plate, paper type, blue node and `MES` |
| `favicon.ico` | Multi-size browser icon rebuilt from `icon.png` at 16, 24, 32, 48, 64, 128 and 256 px |
| `social-preview.png` | 1280 × 640 GitHub Social Preview card: wordmark, positioning line, stack chips and live 3D twin screenshot |
| `*.scene.json` | Editable Sigilgen scene document for each asset (open in the studio or pass to `render_scene`) |

The frontend serves `mes-frontend/public/favicon.svg`, `favicon.ico` and `logo.png` (the cut-corner
badge) from this kit, plus tight-cropped `brand-wordmark.svg` and `brand-wordmark-dark.svg`
(744 × 232 viewBox) for the login panel and README. The WPF simulator carries the badge as
`mes-device-simulator-wpf/Assets/AppIcon.png` / `AppIcon.ico` in its window header and taskbar icon.

## Colours

| Role | Hex | Where |
| --- | --- | --- |
| Ink | `#0A0B0D` | Dark field, light-theme plate and wordmark, dark-theme inner chevrons and glyphs |
| Paper | `#F2F0E9` | Light field, dark-theme plate and wordmark, light-theme inner chevrons and glyphs |
| Path blue | `#0A84FF` | Outer chevron, `M` V core, descriptor nodes and accent squares |
| Annotation | `#8D9198` / `#9A9EA6` | Registration crosses and corner labels on the light / dark logo |

## Typography

`MES` and the chevron emblem are custom geometry compiled as filled polygons, so no font file is
needed for the mark. The supporting lockup and poster labels are outlines compiled from Sigilgen's
brain: Archivo Expanded Black for the family name, Inter SemiBold for the `VIRTUAL PATH` descriptor
and IBM Plex Mono for the corner and capability lines.

## Regenerating

The scenes are plain JSON. Change a fill, layout or title in any `*.scene.json` and call `render_scene`
through the Sigilgen MCP server with an `outputDir`; it rewrites the matching `.svg`, `.scene.json`
and `.png` in place. Rebuild `favicon.ico` from `icon.png` whenever the badge changes, and re-crop the
two `brand-wordmark*.svg` copies from `wordmark*.svg` (ink box `140 396 744 232`).
