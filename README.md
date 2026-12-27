<div align="center">

# 📌 Snipper

**Snip any part of your screen and keep it floating on top of everything.**

A screen-pinning tool for Android in the spirit of the classic jailbreak tweaks: grab a code, a recipe, a map or a chat, and keep it in view while you use any other app.

[![Release](https://img.shields.io/github/v/release/Aem2512/Snipper?label=download&color=34C759)](https://github.com/Aem2512/Snipper/releases/latest)
![Android 12+](https://img.shields.io/badge/Android-12%2B-0A84FF)
![Made for ColorOS](https://img.shields.io/badge/style-ColorOS%2017-8E5CF7)

</div>

<p align="center">
  <img src="docs/screenshots/crop.jpg" width="260" alt="Selecting an area to snip">
  &nbsp;
  <img src="docs/screenshots/snips.jpg" width="260" alt="Snips floating over the keyboard">
  &nbsp;
  <img src="docs/screenshots/menu.jpg" width="260" alt="A snip's long-press menu">
</p>

## What it does

1. **Start a snip** from the Quick Settings tile, a 2-finger swipe, the volume keys, the side key, an edge handle and more.
2. **Select an area.** The screen freezes and darkens. Drag to select, drag the edges to adjust, drag anywhere else to move the area, or resize it with two fingers.
3. **Pin it.** Tap the pin button, or double-tap. The snip comes into focus over everything and stays there while you use other apps.

Copy a verification code from one app and type it into another, keep a recipe on screen while you cook, or compare two pages side by side.

## Features

**Snips**
- Drag to move (flick it and it glides), pinch to resize, double-tap to go back to the snipped size
- While dragging, drop the snip on Trash, QR or Save (saves and closes, with six animations) at the bottom of the screen
- Stacks: hold a snip over another to stack them. Tap for the next one, or slide along the dots under the stack to go to any
- Long-press for the menu: copy, save (keeps the snip), share, original size, opacity and click-through
- Click-through mode lets touches pass to the app underneath
- Keep the snip on the red ✕ for a moment to close every snip at once
- Snips survive reboots, and you can pin them again from History

**Feel**
- A 3D Touch-style hold: the snip sinks, swells, then the menu blooms out of it
- ColorOS glass buttons with a real blur of what's behind them
- Optional rounded corners, a soft shadow, and an Enable Animations switch

**Crop screen**
- Two selection styles, camera-style guidelines and snapping to screen edges
- Optionally reopens with your last area selected
- Long-press or Back to dismiss

**QR codes**
- Every snip is checked for a QR code, on the phone
- Optionally opens links in your browser right away and removes the snip

**And more**
- Screenshot delay, copy to clipboard after each snip, and the choice to keep or replace old snips
- History of past snips with a limit and a delete button
- Live Activity (Android 16 and later): your recent snips in the status bar; tap to swipe through them, bring one back, or pick several and stack them
- In-app updates from GitHub releases, verified against Snipper's signing key
- Settings backup, import and reset, and a global Enabled switch

## Screenshots

<p align="center">
  <img src="docs/screenshots/settings.jpg" width="260" alt="Settings">
  &nbsp;
  <img src="docs/screenshots/settings-2.jpg" width="260" alt="More settings">
  &nbsp;
  <img src="docs/screenshots/close-all.jpg" width="260" alt="Close All confirmation">
</p>

## Install

1. Download the latest `Snipper-x.y.z.apk` from [Releases](https://github.com/Aem2512/Snipper/releases/latest) and install it.
2. Open Snipper. The **Setup Guide** walks you through the rest:
   - **Allow restricted settings.** Android requires this for apps from outside the Play Store: App Info › ⋮ › Allow restricted settings.
   - **Turn on Snipper's accessibility service.** It takes the screenshot only when you start a snip, and draws snips on top of everything.
   - **Battery: Unrestricted**, plus the background steps for your phone's brand (ColorOS, OxygenOS, realme UI, Samsung One UI, Pixel, Xiaomi, vivo, HONOR and Huawei).
   - **Pick a shortcut.**

Later updates install from **Settings › Updates**.

## Shortcuts

| Phone | How to start a snip |
|---|---|
| Every Android 12+ phone | Quick Settings tile · accessibility button · 2-finger swipe up · hold both volume keys · long-press the Snipper icon › Snip |
| Samsung | Side key › Double press › Open app › **Snip** |
| Pixel | Quick Tap (back tap) › Open app › **Snip** |
| Any phone | Optional edge handle, or any automation app that can open **Snip** |

## Privacy

- Snipper takes a screenshot only when you start a snip. It never reads what's on your screen.
- Snips, History and QR reading stay on your phone.
- The only internet use is checking GitHub for Snipper updates, which you can turn off.

## Building

Snipper is native Kotlin and Jetpack Compose. The settings screens use [COUI17](https://github.com/TIANLI0/COUI17), a community ColorOS 17 component library, and QR reading uses [ZXing](https://github.com/zxing/zxing).

GitHub Actions builds the app as a module of a pinned COUI17 checkout, then signs and publishes it in a separate job that is the only one with access to the key. See [`.github/workflows/build.yml`](.github/workflows/build.yml). Release notes come from [`CHANGELOG.md`](CHANGELOG.md).

## License

Snipper is free software under the [GNU General Public License v3.0](LICENSE). You can use, study, change and share it. If you share a modified version, it must stay open source under the same license.

Snipper was called Keeper before version 0.4.0.
