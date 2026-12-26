<p align="center"><img src="docs/icon.svg" width="112" alt="UP app icon"></p>
<h1 align="center">UP</h1>
<p align="center">for PhotoPrism<br><a href="README.de.md">Deutsch</a></p>

UP copies the photos and videos on your Android phone to your own PhotoPrism server. There is no cloud service in between.

**UP is an unofficial community app. It is not affiliated with or endorsed by PhotoPrism UG.**

**[Download the latest version](https://github.com/VossiVersuchtsMal/up-photo-sync/releases/latest)**

<p align="center">
  <img src="docs/upload.png" width="220" alt="Upload page, everything is on the server">
  <img src="docs/problem-dark.png" width="220" alt="Upload page in dark mode, one folder has a problem">
  <img src="docs/settings.png" width="220" alt="Settings with server and automatic upload">
</p>

> New here? Try it with a small folder first, and keep your own backup of your photos.

## Features

- **One direction only:** from the phone to the server. UP deletes nothing, neither on the phone nor on the server.
- **You decide what is uploaded:** choose the target folder on the server and the folders on the phone. Nothing starts before you confirm.
- **Automatic upload** at once for new photos, every 1 to 24 hours or daily at a fixed time, optionally only on Wi-Fi or while charging
- **Originals stay unchanged**, including GPS position and date taken
- **No overwriting:** another photo with the same name gets a suffix
- **Overview** of every synchronised folder, with the reason if something went wrong
- **Server status** at a glance, with a hint if the phone is not on Wi-Fi
- **Four colour profiles**, each in light and dark; the app icon follows
- **English and German**

## Requirements

- Android 10 or newer
- A [PhotoPrism](https://www.photoprism.app) server that the phone can reach, with WebDAV enabled and not in read-only mode
- An account that may use WebDAV. An app password is recommended: in PhotoPrism under Settings › Account › Apps and Devices. With two-factor sign-in it is required.

## Installation

1. On your phone, open the [latest version](https://github.com/VossiVersuchtsMal/up-photo-sync/releases/latest) and download the `.apk` file.
2. Open the file. Android asks once whether your browser may install apps; allow it.
3. Enter the address of your server, sign in, and choose the target folder and the folders on your phone.

Install updates the same way, over the existing app. UP tells you when one is available.

## Good to know

- PhotoPrism adds new files after a pause, normally about five minutes.
- Many phones stop apps in the background to save power. If automatic uploads do not start, exclude UP from battery optimisation; the Info page has a button for that.
- For a server with a self-signed certificate, UP shows its fingerprint and uses it only after you confirm it. If the certificate changes, uploads pause until you confirm the new one.
- With an `http` address, password and photos are sent unencrypted. Use that only at home, otherwise `https` or a VPN.

## Privacy

No ads, no tracking. Photos and sign-in data only go to the server you enter. The password is stored encrypted on the phone. Once a day UP asks GitHub for a new version; you can switch that off on the Info page.

## Building from source

```bash
git clone https://github.com/VossiVersuchtsMal/up-photo-sync.git
cd up-photo-sync
./gradlew assembleDebug
```

You need JDK 17 or 21 and the Android SDK.

## Problems and ideas

Please [open an issue](https://github.com/VossiVersuchtsMal/up-photo-sync/issues). The [changelog](CHANGELOG.md) shows what has changed.

## License

UP is free software under the [GNU General Public License v3.0](LICENSE). PhotoPrism® is a registered trademark of PhotoPrism UG.
