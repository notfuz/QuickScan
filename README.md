# QuickScan

A fast, private document scanner for Android. No ads, no accounts, no subscriptions.

**[Download the latest APK](https://github.com/notfuz/QuickScan/releases/latest)**

## Features

- **Capture modes:** Single, Batch, ID Cards, Extract Text, To Word, Sign, Timestamp and Scan Code, with the last mode remembered
- **Camera settings:** quality, torch (On/Off/Auto/Stay on), auto capture, grid, sound and spirit level
- **Import:** scan photos already in your gallery
- **Edit before saving:** drag the crop corners, correct camera angle, rotate and remove pages
- **Filters:** Original, Enhance, Grey and B&W
- **Text recognition (OCR):** on your phone; view, edit and copy the text (Latin alphabet)
- **Library:** thumbnails, search by name or text, rename and delete
- **Page tools:** reorder, remove, add and merge pages in saved scans
- **Folders:** group and filter your documents
- **Signatures:** draw once, then place on any page
- **Viewer:** built-in PDF viewer with double-tap zoom
- **Export:** PDF, JPG, PNG, TXT or Word (.docx)
- Light and dark mode

## Install

1. Open the [latest release](https://github.com/notfuz/QuickScan/releases/latest) on your phone.
2. Download the `.apk` file and open it.
3. If Android asks, allow installs from your browser.

Requires Android 7.0 or newer on an ARM device.

## Tips for good scans

- Put the paper on a contrasting surface.
- Use even light and avoid shadows.
- Shoot from as close to straight above as you can.

## Your data

Scans are stored in the app's private storage. Uninstalling QuickScan can delete them, so export anything important first.

## Building

Needs JDK 17, the Android SDK (API 35) and Gradle 8.11.1.

```
gradle assembleDebug
```

You can also open the folder in Android Studio.

## Releasing

Releases are built by GitHub Actions.

1. Add the repository secrets `KEYSTORE_BASE64` and `KEYSTORE_PASSWORD` (once).
2. Push a version tag such as `v1.3.1`.

The signed APK appears under Releases. Never commit the keystore or its password.

## Built with

Kotlin, Jetpack Compose, CameraX, OpenCV and ML Kit Text Recognition.
