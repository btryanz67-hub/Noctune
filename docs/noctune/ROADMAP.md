# Noctune roadmap

## v0.1 — Foundation
- [x] Add Noctune design tokens.
- [x] Add Material 3 theme foundation with Android Dynamic Color fallback.
- [x] Add lightweight glass surface primitive.
- [ ] Wire the theme into the app entry point after reviewing upstream navigation and theme setup.
- [ ] Run a debug build and resolve integration issues.

## v0.2 — Interface redesign
- Redesign navigation, library, search, and player surfaces.
- Introduce album-art color extraction and animated accent transitions.
- Keep accessibility contrast and reduced-motion behavior in mind.

## v0.3 — Lyrics
- Add synchronized karaoke highlighting when word-level timestamps are available.
- Fall back to line-level highlighting when only line timestamps exist.

## v0.4 — Visualizer
- Add an optional, lifecycle-aware audio visualizer.
- Keep rendering off when the player screen is not visible.

## v0.5 — Widgets and motion
- Add home-screen widgets and player motion.
- Respect system animation settings and battery/performance constraints.

## v1.0 — Stable
- Complete regression testing, license notices, privacy review, and release builds.
