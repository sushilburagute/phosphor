# Phosphor

A live wallpaper studio for Android. Choose from 21 animated designs, or give one of your photos a gentle drift. Each wallpaper supports custom palettes with one, two, or three colors.

| Browse the collection | Tune the wallpaper | Preview behind icons |
| :---: | :---: | :---: |
| [<img src="docs/store/screenshots/07-gallery-night.jpg" width="240" alt="Explore gallery with wallpaper tiles and collection filters">](docs/store/screenshots/07-gallery-night.jpg) | [<img src="docs/screenshots/editor.jpg" width="240" alt="Wallpaper editor with a live preview and appearance controls">](docs/screenshots/editor.jpg) | [<img src="docs/store/screenshots/09-editor-home-night.jpg" width="240" alt="Expanded wallpaper preview with sample home-screen icons">](docs/store/screenshots/09-editor-home-night.jpg) |

Open **Explore**, tap a design, then choose **Set live wallpaper**. Android’s picker lets you choose where to apply it. **Save look** keeps your palette, variation and tuning. Export a PNG or a four-second video from the editor. Under **Saved**, manage backups, QR codes and scheduled rotation.

## Run it

Connect an **Android 8.1+** device with live wallpaper support. Build with **JDK 17**, **Android SDK 36**, and **Build Tools 35.0.0**.

```sh
./gradlew installDebug
```

On Windows, use `.\gradlew.bat installDebug`. [Setup and troubleshooting](docs/GETTING_STARTED.md) · [Debug APKs from main](docs/RELEASING.md#debug-apks-from-main)

[User guide](docs/USER_GUIDE.md) · [Architecture](docs/ARCHITECTURE.md) · [Testing](docs/TESTING.md) · [All docs](docs/README.md) · [Contributing](CONTRIBUTING.md)

All designs work offline. Settings contacts GitHub to check for updates. Optional weather uses [Open-Meteo](https://open-meteo.com/) with a city you choose. Phosphor has no account, ads or analytics. Your imported photos stay in private app storage unless you export them.

Made by [sush.dev](https://sush.dev?utm_source=phosphor). [Code and original artwork (MIT)](LICENSE) · [Bricolage Grotesque (OFL)](app/src/main/assets/licenses/bricolage-grotesque-OFL.txt). Reference images in `ref-img/` and personal imports are outside the MIT grant.
