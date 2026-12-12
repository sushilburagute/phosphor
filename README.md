# Phosphor

Choose from 21 animated wallpapers for Android, or add motion to your own photo. Shape the light, tune the motion and schedule saved looks throughout the day.

<p align="center"><img src="docs/screenshots/scenes.webp" width="720" alt="Animated preview of Phosphor wallpapers"></p>

| Browse the collection | Tune the wallpaper | Preview behind icons |
| :---: | :---: | :---: |
| [<img src="docs/store/screenshots/07-gallery-night.jpg" width="240" alt="Explore gallery with wallpaper tiles and collection filters">](docs/store/screenshots/07-gallery-night.jpg) | [<img src="docs/screenshots/editor.jpg" width="240" alt="Wallpaper editor with a live preview and appearance controls">](docs/screenshots/editor.jpg) | [<img src="docs/store/screenshots/09-editor-home-night.jpg" width="240" alt="Expanded wallpaper preview with sample home-screen icons">](docs/store/screenshots/09-editor-home-night.jpg) |

**Explore** a collection, swipe through full-screen previews and compare two designs. Choose **Edit**, adjust the palette and composition, then tap **Set live wallpaper**. Android asks where to apply it.

**Saved** keeps your named variations in folders. Rotate looks by time or weekday, share a QR code or back up a collection. Export a PNG or four-second video from the editor.

**[Phosphor Studio for desktop](studio-web/README.md)** previews five scenes in a local Canvas playground. Open [index.html](studio-web/index.html) from a downloaded copy to create a desktop wallpaper or send a palette and settings to Android.

## Run it

Connect an **Android 8.1+** device with live wallpaper support. Build with **JDK 17**, **Android SDK 36**, and **Build Tools 35.0.0**.

```sh
./gradlew installDebug
```

On Windows, use `.\gradlew.bat installDebug`. Debug installs separately from stable. [Setup and troubleshooting](docs/GETTING_STARTED.md) · [Release builds](docs/RELEASING.md)

[User guide](docs/USER_GUIDE.md) · [Architecture](docs/ARCHITECTURE.md) · [Testing](docs/TESTING.md) · [All docs](docs/README.md) · [Contributing](CONTRIBUTING.md)

All designs work offline. Settings contacts GitHub to check for updates. Optional weather uses [Open-Meteo](https://open-meteo.com/) with a city you choose. Phosphor has no account, ads or analytics. Your imported photos stay in private app storage unless you export or share them.

Made by [sush.dev](https://sush.dev?utm_source=phosphor). [Code and original artwork (MIT)](LICENSE) · [Bricolage Grotesque (OFL)](app/src/main/assets/licenses/bricolage-grotesque-OFL.txt). [Reference images](docs/REFERENCES.md) and personal imports are outside the MIT grant.
