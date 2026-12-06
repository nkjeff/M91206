# local media

A native Android photo and video organizer built with Kotlin and Jetpack Compose.

## Target

- Android 15 / API 35
- ARM64-v8a APK
- Minimum Android 10 / API 29
- Black background and white text
- GitHub Actions APK build

## Current functionality

- Reads image and video entries from Android MediaStore.
- Requests Android media access, including Android 14+ selected-photo access.
- Vertical home categories: All, Video, Image, Screen recording, Screenshot, Download, Deleted.
- 9:16 thumbnail grid with 5-column / 10-column pinch switching.
- Sort by DATE (newest first) or SIZE (largest first).
- Single-word OR / AND / NOT filter logic toggle.
- Detects common format and source tags from file extension and relative path.
- Supports user-defined tags, multi-tag filtering, multi-select, batch add/remove, and sharing.
- Soft delete, restore, and Android system-confirmed permanent deletion.
- Opens media through Android VIEW intents.

## Build

The GitHub Actions workflow builds the debug APK on pushes to main and on manual dispatch.

Download the artifact named \`local-media-arm64-v8a\` from the Actions run.

## Notes

- The app does not upload media or tag data. User-defined tags are stored locally in app preferences.
- Source detection is deliberately conservative. Unknown sources are left untagged.
- Android only exposes the media the user has granted access to. On Android 14 and later, the user may grant access to selected photos and videos only.
- Permanent deletion is requested through the Android MediaStore confirmation UI.
