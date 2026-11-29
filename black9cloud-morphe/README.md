# BLACK 9 CLOUD — Morphe Patch Bundle

Universal Android privacy, space reduction, storage isolation, an intro screen and optional
per-app password protection, as a [Morphe](https://morphe.software) patch bundle (`.mpp`).

Built with the official
[Morphe patches template](https://github.com/MorpheApp/morphe-patches-template) harness and the
current Morphe patcher API (`patch { }` DSL), so it builds with `./gradlew :patches:buildAndroid`.

## Patches

### 🔒 Privacy (default ON)

| Patch | What it does | Options |
|---|---|---|
| Strip Sensitive Permissions | Removes camera, microphone, location, contacts, SMS and calendar permissions from the manifest | keepCamera, keepMic, keepLocation, keepContacts |
| Remove Tracking SDKs | Replaces the method bodies of Adjust, AppsFlyer, Firebase Analytics, Branch, Segment, Mixpanel, Amplitude, Facebook App Events, ... with neutral returns | |
| Neutralize Device Identifiers | Returns neutral values from Android ID, IMEI, ad ID, serial number and MAC address getters | |
| Block Tracking Servers | Rewrites known tracking hostnames to `127.0.0.1`, so the requests fail | |
| Disable Crash Reports & Debug Logs | Neutralizes Crashlytics, Bugsnag, New Relic, Sentry and App Center methods | |
| Block In-App Self-Updaters | Neutralizes the methods that check for, download and install APK updates | |
| Disable Cloud Backup | Sets `allowBackup=false` and removes the backup agent | |
| Block Notification Pre-Cache | Neutralizes the methods that pre-download rich notification media | |
| WebView Privacy Hardening | Neutralizes WebSettings app cache, DOM storage and file access calls | |

### ✂️ Space reduction (default ON)

| Patch | What it does | Options |
|---|---|---|
| Strip Unused Languages | Removes the string resources of every language but one | keepLanguage (default `en`) |
| Strip Unused Architectures | Removes the native libraries of every ABI but one | keepArch (default `arm64-v8a`) |
| Strip Unused Screen Densities | Removes the drawables and mipmaps of every density but one | keepDensity (default `xxhdpi`) |
| Compress Resources | Losslessly strips the metadata chunks of every PNG | |

### 📁 Storage isolation (default ON)

| Patch | What it does |
|---|---|
| Strip External Storage Permissions | Removes the external storage and media permissions, and `requestLegacyExternalStorage` |
| Block MediaStore _data Leakage | Rewrites the `_data` column name, so raw filesystem paths cannot be read |
| Block Bulk MediaStore Scans | Neutralizes the methods that scan the whole media library |

### 🐉 Branding (default ON)

| Patch | What it does | Options |
|---|---|---|
| BLACK 9 CLOUD Intro Screen | Shows the emblem when the app starts | introEnabled, introDurationMs, introShowTagline, introBgColor |

### ⚙️ Opt-in patches (default OFF)

| Patch | What it does | Options |
|---|---|---|
| Universal Proxy | Routes the traffic through an HTTP, HTTPS or SOCKS5 proxy | proxyEnabled, proxyType, proxyHost, proxyPort, failClosed |
| Strip Debug Symbols (Beta) | Removes debug symbol files that ship with the native libraries | stripDebugSymbols |
| Embedded Encrypted Storage (Beta) | Password screen on app start, AES-256-GCM encrypted preferences, encrypted file streams and encrypted `.b9c` backups of the app data | cryptoEnabled, cryptoAutoLock, cryptoAutoLockMinutes, cryptoMaxWrongAttempts |

A username and password for the proxy are never stored in the app: they are entered at runtime.

## The encrypted storage patch

With the patch enabled, the app asks for a password on every cold start (and again after the
auto-lock time in the background). The key is derived from the password with
PBKDF2-HMAC-SHA256, 600000 iterations, and is held in memory only while the app is unlocked.
There is no backdoor: a lost password means lost data.

The extension `app.black9cloud.extension.B9CCrypto` offers the app:

| API | What it does |
|---|---|
| `isUnlocked()` | Whether the password was entered in this process |
| `encryptedPreferences(context, name)` | A `SharedPreferences` whose values are stored AES-256-GCM encrypted |
| `openEncryptedOutputStream(file)` / `openEncryptedInputStream(file)` | File streams that encrypt and decrypt their content |
| `B9CBackup.exportTo(context, out, password)` | Writes the data of the app as an encrypted `.b9c` archive (own backup password) |
| `B9CBackup.restoreFrom(context, in, password)` | Restores the data of the app from a `.b9c` archive |

**Not encrypted:** the SQLite databases of the app. A Morphe extension is a DEX file, so a native
database library such as SQLCipher cannot be merged into a patched app. Data that the app stores
in a database stays in plain text; only the preferences and files that go through the helpers
above are encrypted.

## Building the .mpp file

Requirements: JDK 21, the Android SDK, and access to the Morphe packages on GitHub Packages
(a PAT with the `read:packages` scope, see the
[patcher setup docs](https://github.com/MorpheApp/morphe-patcher/blob/main/docs/2_1_setup.md)).

```bash
# ~/.gradle/gradle.properties
gpr.user=YOUR_GITHUB_USERNAME
gpr.key=YOUR_TOKEN

# build
./gradlew :patches:buildAndroid

# output
patches/build/libs/patches-1.0.0.mpp
```

GitHub Actions builds the same file on every push to the repository and uploads it as the
`black9cloud-mpp` artifact (`.github/workflows/build_black9cloud_bundle.yml`).

## Installing in Morphe Manager

1. Copy the `.mpp` file to the phone.
2. Morphe Manager → Settings → Patch Sources → Add local file (or add the release URL).
3. Choose the app, enable the patches and set their options, then patch and install.

The patches are universal: they are offered for any app, so test the privacy and storage patches
per app, because an app that needs a removed permission or a neutralized method breaks.

## Structure

```
black9cloud-morphe/
├── settings.gradle.kts          # applies app.morphe.patches (the bundle harness)
├── gradle/libs.versions.toml    # patcher, smali and tool versions
├── patches/                     # the patches, compiled into the .mpp
│   ├── build.gradle.kts
│   └── src/main/kotlin/app/black9cloud/patches/
│       ├── privacy/             # 9 patches
│       ├── spacereduce/         # 5 patches
│       ├── storage/             # 3 patches
│       ├── proxy/  intro/  crypto/
│       └── util/                # shared helpers, constants, PNG chunk stripper
└── extensions/extension/        # runtime code, merged into the patched app as DEX
    └── src/main/java/app/black9cloud/extension/
        ├── B9CIntroActivity.java  IntroLauncher.java
        ├── ProxyConfig.java
        └── B9CCrypto.java  B9CCryptoActivity.java  B9CProps.java
```

## License

Open source. Patches are provided as-is. Use at your own risk.
