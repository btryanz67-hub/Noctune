# Noctune — Official Development Roadmap

This is the official six-version plan for Noctune. Keep the milestone order and scope stable; any additions should be discussed before changing the roadmap.

## v0.1 — Project Foundation
- [ ] Fork Spotifeur.
- [ ] Change the application identity.
- [ ] Prepare the Noctune package name.
- [ ] Preserve authentication and playback.
- [ ] Build the first APK.

## v0.2 — Liquid Glass UI
- [ ] Redesign Home.
- [ ] Redesign Now Playing.
- [ ] Implement bottom navigation.
- [ ] Add glass cards.
- [ ] Add transition animations.

## v0.3 — Karaoke Lyrics
- [ ] Word-by-word highlighting.
- [ ] LRC and timestamp support.
- [ ] Automatic scrolling.
- [ ] Synchronize lyrics with the song position.
- [ ] Fall back to ordinary lyrics when per-word timestamps are unavailable.

## v0.4 — Audio Visualizer
- [ ] Spectrum visualization.
- [ ] Waveform visualization.
- [ ] Circular visualization.
- [ ] Sensitivity and FPS settings.

## v0.5 — Widgets & Animation
- [ ] Home-screen widget.
- [ ] Play/pause and next controls.
- [ ] Album-art widget.
- [ ] Mini-player animations.
- [ ] Transitions between pages.

## v1.0 — Stable Release
- [ ] Test all music sources.
- [ ] Fix bugs.
- [ ] Optimize RAM and battery usage.
- [ ] Audit permissions and security.
- [ ] Publish release APK and source code.

## Technology baseline
| Area | Technology |
|---|---|
| Language | Kotlin |
| UI | Jetpack Compose |
| Design | Material 3 |
| Animation | Compose Animation |
| Playback | AndroidX Media3 + upstream Spotifeur implementation |
| Database | Room |
| Build | Gradle + GitHub Actions |

## Scope and implementation notes
- Preserve the upstream authentication and playback behavior while establishing the Noctune identity.
- Use word-level karaoke highlighting only when per-word timing data is available; otherwise use the planned ordinary-lyrics fallback.
- Visualizer sensitivity and FPS must be configurable.
- Prioritize smooth animation while keeping RAM, battery, and device performance in mind.
- Preserve upstream license notices and do not commit proprietary Spotify runtime artifacts or credentials.
