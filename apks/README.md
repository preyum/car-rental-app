# Debug APK downloads

The [APK version history](../README.md#apk-versions) lists the available builds and their Android requirements. The files here are debug builds for testing on Android devices.

## Publish a standalone update

The app reads [updates.json](updates.json) and the corresponding APK only from the `apks/` directory on GitHub's `main` branch. Each package has its own entry. The Android client checks the version code, package ID, version name, SHA-256 digest and installed signing certificate before opening the installer. A missing entry means that edition has no release on main.

1. Increase both version values in [app/build.gradle.kts](../app/build.gradle.kts). Build and test with the original signing key. A new debug keystore cannot update existing installations. Keep the key outside Git.
2. Copy the signed APK into this folder as `trip-log-vX.Y-debug.apk`, using the actual numeric version name. Keep previous versions intact.
3. From the project root run the [manifest tool](prepare_update.py) with the Android build-tools directory. It checks the package and public certificate fingerprint against the existing standalone release, selects the highest numeric version code and excludes preview filenames.

```sh
python3 apks/prepare_update.py "$ANDROID_HOME/build-tools/35.0.0" --write
python3 apks/prepare_update.py "$ANDROID_HOME/build-tools/35.0.0"
```

4. Add the new link to the root APK table and publish the APK, manifest and README together on main. Verify the raw download and checksum. Listing a preview in the README alone never enables it as an update.
