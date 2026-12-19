# Noctune

Noctune is a community-maintained Spotifeur-derived Android music player project.

## v0.1 foundation

- Preserve the upstream playback and account implementation.
- Introduce a separate Noctune design package.
- Establish a Material 3 theme and lightweight glass surface primitive.
- Keep visual effects GPU-conscious; avoid applying expensive blur to large scrolling areas.

The design package is currently a foundation and is not yet wired into the app's root UI. The existing upstream app identity and package remain unchanged in this milestone so authentication, deep links, and integrations are not broken prematurely.

## Design direction

- Elegant translucent Liquid Glass surfaces layered on Material 3.
- Smooth, restrained motion with minimal unnecessary recomposition.
- Album-art-derived accent colors are planned; v0.1 currently uses Android system Dynamic Color as a temporary theme source.

## Build note

The upstream project has a locally supplied Spotify native runtime requirement for standard builds. Do not commit Spotify APK/APKM files, extracted binaries, credentials, or other proprietary artifacts. Follow the upstream build instructions and provide required artifacts locally.
