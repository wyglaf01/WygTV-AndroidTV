# WygTV Steampunk APK — GitHub cloud build

1. Extract this ZIP, then upload **the contents of WygTv_v2_0_HomeScreen** to the root of your GitHub repository, preserving `.github/workflows/build-apk.yml` and `app/`.
2. On GitHub open **Actions → Build WygTV Steampunk APK → Run workflow** (or push to `main`).
3. Open the successful run, under **Artifacts** download `WygTV-v2-Steampunk-debug-APK`.
4. Unzip the artifact to get `app-debug.apk`. Transfer it to an Android TV device and install it with a file manager or `adb install -r app-debug.apk`.

This is a **debug-signed** APK for testing. An iPad cannot install Android APKs. If compilation fails, open the failed Gradle step and copy its log for troubleshooting.

Local build: Install Android SDK platform 35, JDK 17 and Gradle 8.9, then run `gradle assembleDebug` in the project root.

## Building on your own Windows PC (no GitHub Actions)

Needs Android Studio (it brings the Android SDK and Java) with Android 15 (API 35) installed in its SDK Manager.

```powershell
git clone https://github.com/wyglaf01/WygTV-AndroidTV
cd WygTV-AndroidTV
powershell -ExecutionPolicy Bypass -File tools\build-beta-windows.ps1
```

The beta APK lands in `dist\wygtv-beta-1.0.<n>.apk`. Add `-Install` to put it on BlueStacks (turn on ADB in BlueStacks
Settings → Advanced), `-Release` for the regular app. Set `WYGTV_KEYSTORE` / `WYGTV_KEY_PASSWORD` to the WygTV keystore
first so the APK updates the installed copy; without them it uses the PC's debug key.
