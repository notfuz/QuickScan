<div align="center">

<img src="docs/icon.png" width="128" height="128" alt="QuickScan">

# QuickScan

**A fast, private document scanner for Android.**

No ads, no accounts, no subscriptions. Scan, read, convert and sign documents entirely on your phone.

[![Latest Release](https://img.shields.io/github/v/release/notfuz/QuickScan?style=for-the-badge&color=5B4BE1&label=LATEST%20RELEASE)](../../releases/latest)
[![Build Status](https://img.shields.io/github/actions/workflow/status/notfuz/QuickScan/build.yml?style=for-the-badge&label=BUILD)](../../actions/workflows/build.yml)
[![GitHub Downloads](https://img.shields.io/github/downloads/notfuz/QuickScan/total?style=for-the-badge&color=2ea44f&label=DOWNLOADS)](../../releases)
[![GitHub Stars](https://img.shields.io/github/stars/notfuz/QuickScan?style=for-the-badge&color=yellow)](../../stargazers)

<br>

*An independent, open scanner app built for speed and privacy.*

**Platforms:** Android now, with [Windows, Linux and Mac](https://github.com/notfuz/QuickScan-Desktop) apps available. An iPhone and iPad version is planned.


</div>

---

## Features

QuickScan covers the everyday scanning jobs without selling your attention or your data.

| Feature | Description |
|:---|:---|
| **Capture modes** | Single, Batch, ID Cards, Extract Text, To Word, Sign, Timestamp and Scan Code. The last mode you used is remembered. |
| **Edge detection** | Finds the page automatically, corrects camera angle and lets you drag the corners before saving. |
| **Filters** | Original, Enhance, Grey and Black and White. |
| **Text recognition** | On-device OCR. View, edit and copy the text of any scan (Latin alphabet). |
| **Library** | Recents, folders, search by name or text, and multi-select to share, move or delete. |
| **Page tools** | Reorder, remove and add pages, and merge scans together. |
| **Signatures** | Draw once, then place and resize it on any page. |
| **Export** | PDF, JPG, PNG, plain text and Word (.docx) through the share menu. |
| **Import** | Bring in images and PDFs from your gallery or files. |
| **Themes** | Choose Night (dark, with a monospace look) or Classic (light or dark) the first time you open the app. Change it any time in Settings. The app icon changes to match. |
| **Update notices** | Tells you when a new version is out and links to the download. Never downloads or installs anything by itself. |
| **Computer transfer** | Pair with QuickScan for Desktop and send files both ways over your Wi-Fi, encrypted and tied to your computer. |

---

## Capture Modes

| Mode | What it does |
|:---|:---|
| **Single** | One page, straight to review. |
| **Batch** | Keep shooting pages, then review them together. |
| **ID Cards** | Photograph the front and back; both are placed on one A4 page. |
| **Extract Text** | Scan, then open the recognised text ready to copy. |
| **To Word** | Scan and export as a Word document. |
| **Sign** | Scan, then place your signature. |
| **Timestamp** | Stamps the date and time onto each page. |
| **Scan Code** | Reads QR codes and barcodes, with copy and open-link actions. |

Single and Batch can also be chosen inside Extract Text, To Word, Sign and Timestamp.

---

## Camera Settings

Open the menu at the top right of the camera screen.

| Setting | Description |
|:---|:---|
| **Torch** | Off, On, Auto or Stay on. |
| **Quality** | From Max down to 2M. Lower settings produce smaller files. |
| **Auto capture** | Takes the photo for you when the page is steady. Off by default. |
| **Grid** | Shows a thirds grid to help you line up the page. |
| **Sound** | Plays the shutter sound. |
| **Spirit level** | Shows when your phone is flat above the page. |

---

## Installation

1. Open the [latest release](../../releases/latest) on your phone.
2. Download the `.apk` file and open it.
3. If Android asks, allow installs from your browser.

Requires Android 7.0 or newer on an ARM device.

**Updating.** QuickScan checks GitHub Releases now and then and shows a banner when a newer version exists. Download the new APK and install it over the old one. Your scans are kept.

**iPhone and iPad.** An Apple version is planned. There is no date yet.

---

## Tips for Good Scans

- Place the page on a contrasting surface.
- Use even light and avoid shadows.
- Shoot from as close to straight above as you can.

---

## Privacy

Everything happens on your device. Scans and recognised text are stored in the app's private storage and are never uploaded to any server. The only network use is the optional Computer feature, which talks directly to QuickScan for Desktop on your own Wi-Fi. Connections are encrypted, and your phone remembers the computer's fingerprint and refuses to talk to anything else. Older Desktop versions that do not support encryption still work for now, and the app marks them as not encrypted. The update notice contacts GitHub to look for a newer version and sends nothing about you. QuickScan has no ads, no analytics and no account system.

Uninstalling the app can delete your scans, so export anything important first.

---

## Building

Requires JDK 17, the Android SDK (API 35) and Gradle 8.11.1.

```
gradle assembleDebug
```

You can also open the project in Android Studio and press Run.

---

## Releasing

Releases are built by GitHub Actions.

1. Add the repository secrets `KEYSTORE_BASE64` and `KEYSTORE_PASSWORD` once.
2. Push a version tag such as `v1.8.2`.

The signed APK is published under Releases as `QuickScan-Android.apk`, so the download link on the website never changes. Never commit the keystore or its password.

---

## Built With

| Library | Used for |
|:---|:---|
| [Jetpack Compose](https://developer.android.com/jetpack/compose) | Interface |
| [CameraX](https://developer.android.com/media/camera/camerax) | Camera |
| [OpenCV](https://opencv.org) | Edge detection, straightening and filters |
| [ML Kit](https://developers.google.com/ml-kit) | Text recognition and code scanning |

---

## Disclaimer

QuickScan is an independent project and is **not affiliated with, endorsed by, or maintained by any other scanner app or company**. Android is a trademark of Google LLC.

---

<div align="center">

**QuickScan**

*Scan fast. Keep it private.*

<br>

[**Download Latest Release**](https://github.com/notfuz/QuickScan/releases) · [**Report an Issue**](https://github.com/notfuz/QuickScan/issues) · [**QuickScan Desktop**](https://github.com/notfuz/QuickScan-Desktop)

<sub>Developed and maintained by <a href="https://github.com/notfuz">notfuz</a></sub>

</div>
