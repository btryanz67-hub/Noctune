# v0.1 build checklist

1. Confirm the repository's current Gradle wrapper and Android Gradle Plugin versions.
2. Confirm the local Spotify runtime prerequisites for the selected build variant; do not add proprietary artifacts to Git.
3. Run the upstream-supported debug build command in an environment with the required SDK and local artifacts.
4. Verify that the new design package compiles.
5. Wire `NoctuneTheme` into the actual app root in a separate, focused change.
6. Test playback, authentication, search, downloads, and navigation for regressions.
7. Record build output and fix errors before calling v0.1 build-ready.

The files added in this milestone are a design foundation only; a successful build has not yet been verified.
