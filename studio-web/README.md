# Phosphor Studio

Open [index.html](index.html) directly for an offline Canvas playground. No build step or account is needed. For installation, host this directory over HTTPS and use the browser’s install action on Windows or Add to Dock on supported versions of Safari on macOS. Open the hosted version online once to cache the files. Bump the cache version in [sw.js](sw.js) when changing the offline bundle.

Choose one of five scenes, edit its three colors, speed and composition, and save a desktop, laptop or phone PNG. The Canvas drawings approximate the Android scenes. Transfer settings through **Open on Android**, then import the saved QR image from Phosphor’s Saved screen. The code carries settings and palette values only. The Android app renders the wallpaper with its own engine.

Run `node --test studio-web/studio.test.cjs` from the repository root to check the offline bundle, drawing paths, QR generation and scene IDs.

[QR Code Generator](https://github.com/kazuhikoarase/qrcode-generator) by Kazuhiko Arase, version 1.4.4, is bundled under the [MIT license](QR-LICENSE.txt). [Bricolage Grotesque](bricolage-grotesque-OFL.txt) uses the SIL Open Font License.
