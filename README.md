# ProMontage 4K

Android tablet video-editor prototype, designed for landscape use.

## Current prototype
- Import one or multiple video files using Android's document picker.
- Basic clip strip and first-clip playback.
- Landscape tablet workspace.

## Planned next milestones
- Multi-track timeline with drag/reorder and clip trimming/splitting.
- Audio tracks, waveform display, beat markers and synchronization.
- Transitions, titles and effects.
- Export presets for 1080p, 2K and 4K, subject to device codec support.

This is an early prototype, not a finished Movavi-equivalent editor. It does not yet implement timeline editing, beat sync, or video export. No Movavi proprietary code or assets are used.

## Build
GitHub Actions runs on push and can also be started manually from the Actions tab. The debug APK is published as the `ProMontage4K-debug` workflow artifact.
