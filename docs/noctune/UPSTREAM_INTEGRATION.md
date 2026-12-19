# Upstream integration notes

Noctune is based on Spotifeur. Keep upstream source changes traceable and preserve required copyright and license notices.

## v0.1 approach

The initial integration adds an isolated package at `fr.noctune.design`. It deliberately does not rename the upstream namespace or application ID. A package/application ID migration must be done as a coordinated change after checking manifests, deep links, OAuth redirects, provider integrations, tests, and release configuration.

## Upstream preservation

- Keep existing playback, authentication, downloads, and provider behavior intact.
- Prefer small, reviewable commits.
- Avoid replacing upstream files wholesale when a focused change is sufficient.
- Re-check upstream changes before rebasing or merging.

## Proprietary runtime

The upstream build can require a locally supplied Spotify APKM/runtime. Do not commit these binaries or redistribute them. Keep local artifacts and credentials out of Git.
