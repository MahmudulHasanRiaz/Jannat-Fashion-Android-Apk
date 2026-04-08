# Jannat Fashion Android Wrapper

This folder contains a standalone Android WebView app for `Jannat Fashion`.

Key configuration:

- App name: `Jannat Fashion`
- Start URL: `https://erp.jannatfashionlive.com`
- Package name: `com.jannatfashion.app`

If the live website uses a different domain or scheme, update `START_URL` in `app/build.gradle.kts`.

The app currently:

- opens the site in a WebView
- supports pull-to-refresh
- handles file uploads
- routes non-web links to external apps
- shows clearer network, HTTP, and SSL errors

`ALLOW_INSECURE_SSL` is `false` by default. Only switch it to `true` for private/internal testing if the server certificate is broken.

Build notes:

- Wrapper command: `.\gradlew.bat assembleDebug`
- Output APK: `dist/Jannat-Fashion-debug.apk`
- Local SDK path used on this machine: `C:\Users\zamma\AppData\Local\CodexAndroid\sdk`
