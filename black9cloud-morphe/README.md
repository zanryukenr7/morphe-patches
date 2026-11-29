# BLACK 9 CLOUD — Morphe Patch Bundle

Universal Android privacy, space reduction, storage isolation, an intro screen and optional
per-app password protection, as a [Morphe](https://morphe.software) patch bundle (`.mpp`).

Built with the official
[Morphe patches template](https://github.com/MorpheApp/morphe-patches-template) harness and the
current Morphe patcher API (`patch { }` DSL), so it builds with `./gradlew :patches:buildAndroid`.

## Patches

Every patch of this bundle is universal, that is not tied to one app. Morphe refuses to load a
bundle in which a universal patch is enabled by default, so **all patches here are opt-in**:
in expert mode, tick the patches you want for the app you are patching.

### 🔒 Privacy (opt-in)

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

### ✂️ Space reduction (opt-in)

| Patch | What it does | Options |
|---|---|---|
| Strip Unused Languages | Removes the string resources of every language but one | keepLanguage (default `en`) |
| Strip Unused Architectures | Removes the native libraries of every ABI but one | keepArch (default `arm64-v8a`) |
| Strip Unused Screen Densities | Removes the drawables and mipmaps of every density but one | keepDensity (default `xxhdpi`) |
| Compress Resources | Losslessly strips the metadata chunks of every PNG | |

### 📁 Storage isolation (opt-in)

| Patch | What it does |
|---|---|
| Strip External Storage Permissions | Removes the external storage and media permissions, and `requestLegacyExternalStorage` |
| Block MediaStore _data Leakage | Rewrites the `_data` column name, so raw filesystem paths cannot be read |
| Block Bulk MediaStore Scans | Neutralizes the methods that scan the whole media library |

### 🐉 Branding (opt-in)

| Patch | What it does | Options |
|---|---|---|
| BLACK 9 CLOUD Intro Screen | Shows the emblem when the app starts | introEnabled, introDurationMs, introShowTagline, introBgColor |

### ⚙️ More patches (opt-in)

| Patch | What it does | Options |
|---|---|---|
| Universal Proxy | Routes the traffic through an HTTP, HTTPS or SOCKS5 proxy | proxyEnabled, proxyType, proxyHost, proxyPort, failClosed |
| Strip Debug Symbols (Beta) | Removes debug symbol files that ship with the native libraries | stripDebugSymbols |
| Embedded Encrypted Storage (Beta) | Password screen before the app starts, transparent AES-256-GCM encryption of the app's preferences and internal files, encrypted `.b9c` backups with the app password or a separate one | cryptoEnabled, encryptPreferences, encryptAppFiles, launcherGate, addSettingsShortcut, addLauncherIcon, cryptoAutoLock, cryptoAutoLockMinutes, cryptoMaxWrongAttempts |

A username and password for the proxy are never stored in the app: they are entered at runtime.

## The encrypted storage patch

With the patch enabled, the app asks for a password before any of its activities runs: the
icon of the app opens a gate that shows the password screen, and starts the real launcher
activity once the password is accepted. The key is derived from the password with
PBKDF2-HMAC-SHA256, 600000 iterations, and is held in memory only while the app is unlocked.
There is no backdoor: a lost password means lost data.

### Transparent encryption

The patch rewrites the bytecode of the app, so that these calls of the app go through the
extension without a change in the app's code:

| Call of the app | Stored as |
|---|---|
| `Context.getSharedPreferences(name, mode)` / `Activity.getPreferences(mode)` | Every value AES-256-GCM encrypted, marked with `b9c1` and its type, in the same preferences file |
| `Context.openFileOutput(name, mode)` | The file as `B9CF` + 12 byte IV + AES-256-GCM ciphertext; appending keeps a file encrypted |
| `Context.openFileInput(name)` | Decrypted on the fly; a file without the marker (written before the patch) is read as it is |

Only calls on a `Context` (or an `Activity` for `getPreferences`) with exactly those parameters
are rewritten, so unrelated methods with the same name are left alone. Encrypted values and
files carry a marker, and unmarked ones are read as they are, which is what keeps apps working
that had data before the patch.

While the app is locked (before the password is entered, e.g. in a service or a provider),
encrypted values are never overwritten: a write to an encrypted value is dropped, an encrypted
file cannot be written, and new values are stored as they are. Activities of the app that were
created while it was locked are recreated when the password is accepted.

### Backup and restore

Long-press the icon of the app and choose **BLACK 9 CLOUD** (or use the optional home screen
icon) for a screen with:

* **Export encrypted backup (.b9c)**: a `B9C2` container (PBKDF2-HMAC-SHA256, 600000 iterations,
  AES-256-GCM) over a ZIP with the preferences and files of the app *decrypted*, and the rest
  of the data directory as it is. The backup password can be the password of the app or a
  separate one.
* **Restore from a .b9c backup**: the preferences are replaced through the encrypted preferences,
  files are rewritten encrypted, so nothing stays in plain text in the app. Because the archive
  holds the data decrypted, a backup can be restored after a reinstall or with a new app password.
* **Lock this app now**.

### Manual API

The extension `app.black9cloud.extension.B9CCrypto` also offers:

| API | What it does |
|---|---|
| `isUnlocked()` | Whether the password was entered in this process |
| `encryptedPreferences(context, name)` | A `SharedPreferences` whose values are stored AES-256-GCM encrypted |
| `openEncryptedOutputStream(file)` / `openEncryptedInputStream(file)` | File streams that encrypt and decrypt their content |
| `B9CBackup.exportTo(context, out, password)` / `restoreFrom(context, in, password)` | The `.b9c` archive, as used by the settings screen |

### What is not encrypted

* **SQLite databases** the app opens itself. A Morphe extension is a DEX file, so a native
  database library such as SQLCipher cannot be merged into a patched app.
* Files the app writes with `File`/`FileOutputStream` on `getFilesDir()`, on external storage
  or in the cache, and files it shares with other apps (FileProvider) – only the two `Context`
  file calls above are intercepted. If an app reads a file it wrote with `openFileOutput` through
  a `File` path or shares it, turn *Encrypt App Files* off for that app.
* On a modern, unrooted device no other app can read the private directory of an app anyway:
  the encryption protects the data against root, ADB and backup extraction.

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
        └── B9CCrypto.java  B9CCryptoActivity.java  B9CLauncherActivity.java
            B9CSettingsActivity.java  B9CBackup.java  B9CProps.java
```

## License

Open source. Patches are provided as-is. Use at your own risk.
