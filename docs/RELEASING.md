# Releasing Phosphor

## Install channels

| Build | Application ID | Use |
| --- | --- | --- |
| Debug | dev.sush.phosphor.debug | Local development and CI artifacts |
| Beta | dev.sush.phosphor.beta | Build with ./gradlew -PphosphorBeta=true assembleRelease |
| Stable | dev.sush.phosphor | Signed production downloads |

Each channel has its own app data. Export a Saved backup with photos before leaving an old build. Keep the ZIP private. Older debug APKs used the stable ID and may have different signatures. If Android rejects an update, first verify the backup by restoring it into the separate debug or beta app. Only then uninstall the old app, install stable, restore and reapply. Uninstalling clears private photos and settings. If an older build lacks export, keep it installed until a build signed by its original key can export the data.

## Production setup

Use a protected GitHub environment named **production** restricted to main. Set PHOSPHOR_KEYSTORE_BASE64, PHOSPHOR_KEYSTORE_PASSWORD, PHOSPHOR_KEY_ALIAS and PHOSPHOR_KEY_PASSWORD as environment secrets. Pin PHOSPHOR_CERT_SHA256 as a variable containing the expected certificate digest in lowercase hex without separators. Preserve an offline backup of the signing key. Check the pin independently with apksigner verify --print-certs on a trusted build.

Local signing takes PHOSPHOR_KEYSTORE (an absolute file path) and the same three password and alias settings via environment or user Gradle properties. Never add credentials to project files. With no keystore the release APK is unsigned.

## Before publishing

1. Put user-facing notes under Unreleased in CHANGELOG.md. Group entries under Added, Changed and Fixed. Verify the debug and unsigned release builds, device tests and visual artifacts.
2. Run node tools/check-upgrade.mjs previous.apk candidate.apk on the two signed files to check the channel, version code and signing certificate. On a disposable device install the previous stable APK. Save a photo look and enable rotation. Install the signed candidate with adb install -r. Verify the app ID, higher version code, retained look, active service, rotation and restored backup. Test cancellation before accepting a picker change. A certificate mismatch blocks the upgrade.
3. From Actions run **Android** on main and select patch, minor or major. The job increments version.properties, generates notes, checks the release size, signs and verifies the certificate before creating a metadata-only commit and tag. The push fails if main moved. Only the release assets contain the APK and its SHA-256 file.
4. Download both files and run sha256sum -c phosphor-VERSION.apk.sha256. Check the certificate again. If publication stops after tagging, rerun the failed job in the same workflow run. A different run cannot claim that tag.

## Debug APKs from main

Main builds provide a revision-stamped artifact in Actions. For a local snapshot use sh tools/build-debug-apk.sh. Generated APKs stay ignored. Historical APKs in releases predate production signing.
