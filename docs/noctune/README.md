# Noctune

Noctune is a community-maintained Spotifeur-derived Android music player project.

## v0.1 foundation

- Preserve the upstream playback and account implementation.
- Introduce a separate Noctune design package.
- Establish a Material 3 theme and lightweight glass surface primitive.
- Keep visual effects GPU-conscious; avoid applying expensive blur to large scrolling areas.

`NoctuneTheme` is wired into `MainActivity`. It wraps the upstream `SpotifeurTheme` (font, status bar, system dynamic colour, album-art colours) and adds translucent surface containers, larger corners and the standard Material motion scheme. Glass opacity is tuned in `NoctuneGlassAlpha`; pass `glass = false` to turn the effect off. The result has not been compiled yet: check the GitHub Actions build. The existing upstream app identity and package remain unchanged in this milestone so authentication, deep links, and integrations are not broken prematurely.

## Design direction

- Elegant translucent Liquid Glass surfaces layered on Material 3.
- Smooth, restrained motion with minimal unnecessary recomposition.
- Accent colours come from upstream: album-art screens keep their own album-derived scheme, everything else follows the system Dynamic Color.

## Build note

The upstream project has a locally supplied Spotify native runtime requirement for standard builds. Do not commit Spotify APK/APKM files, extracted binaries, credentials, or other proprietary artifacts. Follow the upstream build instructions and provide required artifacts locally.

## Third-party

- The liquid glass of the navigation bar and the mini player is the AGSL shader in `app/src/main/java/liquidglass/LiquidGlass.kt` (Android 13 and later, plain translucent panel below).
