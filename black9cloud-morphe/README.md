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
| Secure Entry Screen Customization | The emblem, display name and optional tagline on the protected-entry screen, with its background color and keyboard timing | introEnabled, introDurationMs, introShowTagline, introBgColor |

### ⚙️ More patches (opt-in)

| Patch | What it does | Options |
|---|---|---|
| Universal Proxy | Routes the traffic through an HTTP, HTTPS or SOCKS5 proxy | proxyEnabled, proxyType, proxyHost, proxyPort, failClosed |
| Strip Debug Symbols (Beta) | Removes debug symbol files that ship with the native libraries | stripDebugSymbols |
| Embedded Encrypted Storage (Beta) | Password screen on top of the app (its icon and name stay untouched), transparent AES-256-GCM encryption of the app's preferences, its internal files and its Java file streams, encrypted `.b9c` backups, exports and shares, a dragon button for the menu | encryptPreferences, encryptAppFiles, encryptJavaStreams, rerouteExternalStorage, encryptMedia, overlayButton, addSettingsShortcut, cryptoAutoLock, cryptoAutoLockMinutes, cryptoMaxWrongAttempts |

A username and password for the proxy are never stored in the app: they are entered at runtime.

## The encrypted storage patch

Applying the patch is what turns the encryption on: there is no separate on/off option, and the
app asks for its password every time it starts. The password screen is a **view** the extension
draws on top of the activity of the app that is in front — no activity is started while the app
starts, which is what some launchers and devices refuse to show, and what made apps look like they
did not start at all. The icon, the name and the launcher entry of the app are exactly what they
were. The key is
derived from the password with PBKDF2-HMAC-SHA256, 600000 iterations, and is held in memory only
while the app is unlocked. There is no backdoor: a lost password means lost data.

Nothing throws while the app is locked. An app that reads its files before the password screen
covers it gets empty content instead of an exception, and files it writes while locked are written
as they are and encrypted as soon as the password is accepted, so the app cannot crash because of
the encryption.

### Transparent encryption

The patch rewrites the bytecode of the app, so that these calls of the app go through the
extension without a change in the app's code:

| Call of the app | Stored as |
|---|---|
| `Context.getSharedPreferences(name, mode)` / `Activity.getPreferences(mode)` | Every value AES-256-GCM encrypted, marked with `b9c1` and its type, in the same preferences file |
| `Context.openFileOutput(name, mode)` | The file as `B9CF` + 12 byte IV + AES-256-GCM ciphertext; appending keeps a file encrypted |
| `Context.openFileInput(name)` | Decrypted on the fly; a file without the marker (written before the patch) is read as it is |
| `new FileOutputStream(file)` / `FileWriter` / `PrintWriter` / `PrintStream` | The same file format; the app still gets the class it asked for |
| `new FileInputStream(file)` / `FileReader` | Decrypted on the fly |
| `Files.newOutputStream` / `Files.newInputStream` | The same, for the `java.nio.file` API |
| `new RandomAccessFile(file, mode)` | Decrypted into memory when it is opened, written back encrypted when it is closed, up to 64 MB. Above that it is read as it is on disk |
| `File.length()` | The length of the decrypted content, not of the file with its header and tag |
| `BitmapFactory.decodeFile(path)` | Decrypted before decoding, so images an app stores still load |
| `getExternalFilesDir` / `getExternalCacheDir` / `Environment.getExternalStorage…` | Rerouted into the private directory of the app, where the files are encrypted and no other app can read them |

Only calls on a `Context` (or an `Activity` for `getPreferences`) with exactly those parameters
are rewritten, so unrelated methods with the same name are left alone. Encrypted values and
files carry a marker, and unmarked ones are read as they are, which is what keeps apps working
that had data before the patch.

While the app is locked (before the password is entered, e.g. in a service or a provider),
encrypted values are never overwritten: a write to an encrypted value is stored as it is, a write
to an encrypted file goes to a throwaway file that is deleted when it is closed, and new values
are stored as they are. Activities of the app that were created while it was locked are recreated
when the password is accepted, and the files the app wrote in plain text meanwhile are encrypted
then, once per app launch.

Media files (images, audio, video, PDF) are left as they are unless *Encrypt Media Files Too* is
on, because players and viewers open them by path, which no hook sees.

### The menu: backup, export, share, lock

Long-press the icon of the app and choose **B9C menu**, or tap the dragon button, for a screen
with:

* **Encrypted backup (.b9c)**: written straight into
  `Download/BLACK 9 CLOUD/<packageName>.b9c` — never `b9c.b9c` — without a file picker that could
  rename it (the picker is only used on devices before Android 10). A `B9C2` container
  (PBKDF2-HMAC-SHA256, 600000 iterations, AES-256-GCM) over a ZIP with the preferences and files
  of the app *decrypted*, and the rest of the data directory as it is. The backup password can be
  the password of the app or a separate one.
* **Selective export**: the same encrypted archive with only the files that are picked.
* **Share encrypted .b9c**: the archive handed to another app through the share sheet, protected
  by its own password.
* **Temporary plaintext share (5 min)**: one file decrypted into the cache and shared; the plain
  copy is deleted after five minutes, whether the app still runs or not.
* **Mass plaintext export**: everything decrypted into
  `Download/BLACK 9 CLOUD/<packageName>-plaintext.zip`, only after the master password is entered
  again.
* **Restore from a .b9c backup**: the preferences are replaced through the encrypted preferences,
  files are rewritten encrypted, so nothing stays in plain text in the app. Because the archive
  holds the data decrypted, a backup can be restored after a reinstall or with a new app password.
* **Full app wipe**: re-enter the master password, then confirm to overwrite files with random
  bytes and delete this app's private data and its own external files/cache/media directories.
  This does not touch other apps. Flash storage wear-levelling, snapshots and backups mean a
  random overwrite cannot guarantee forensic erasure; this is a best-effort wipe, not a promise.
* **Hide / show dragon button**, and **Lock storage now**.

### One screen: the emblem, the name, the password

While the app is locked nothing else is reachable, so the entry screen is the password screen: the
emblem, `BLACK 9 CLOUD`, the tagline `STEALTHY • CRUEL`, a hairline, the password field and the
button. There is no separate intro activity any more. On a light background (the *Intro Screen*
patch can set one) the emblem is drawn as the black silhouette and the text in black, on the
default pure black of an AMOLED display as the white outline and the text in white.

### The emblem

The emblem of the password screen and of the menu is copied into the app by the patch,
and a small copy of it is carried inside the extension code itself, so the emblem shows even if
the resource of the app cannot be read: on the black of the lock screen as the white outline, on
a light intro screen as the black silhouette.

### The dragon button

A 46dp dark disc with a light ring and a 26dp dragon in it, at an edge of the screen while the app
is unlocked, so it reads on a dark app and on a light one alike. Drag it anywhere and it snaps to
the nearest edge when let go; it is slightly translucent and turns fully opaque while it is
touched; a tap opens the menu, a double tap locks the app now. It remembers its place, and it can
be hidden from the menu.

The menu also tells whether the encryption is doing anything: a status card counts the files of the
app that carry the marker of an encrypted file, and **Run Encryption Test** writes a probe file
through the very call the app's own calls are rewritten to, looks at the bytes on disk and reads
the file back, then reports whether it is stored encrypted.

On the first launch the app asks for the master password (twice, at least 6 characters), then
for it on every launch. After the configured number of wrong attempts the app exits.

### Manual API

The extension `app.black9cloud.extension.B9CCrypto` also offers:

| API | What it does |
|---|---|
| `isUnlocked()` | Whether the password was entered in this process |
| `encryptedPreferences(context, name)` | A `SharedPreferences` whose values are stored AES-256-GCM encrypted |
| `B9CBackup.exportTo(context, out, password)` / `restoreFrom(context, in, password)` | The `.b9c` archive, as used by the menu |
| `B9CBackup.exportTo(context, out, password, only)` | The same archive with only the given files |
| `B9CBackup.exportPlaintextZip(context, out)` | Everything decrypted, as a plain ZIP |

### What is not encrypted

* **SQLite databases** the app opens itself. A Morphe extension is a DEX file, so a native
  database library such as SQLCipher cannot be merged into a patched app.
* Files a native library opens by path, and files the app hands to another app by path
  (FileProvider, `Intent.EXTRA_STREAM` with a `file://` URI): no Java hook sees them. Turn
  *Encrypt Java File Streams* off for an app that loses files that way.
* `java.util.Scanner` on a file: the class is final, so no subclass can decrypt for it.
* `FileChannel` and the descriptor of a stream, and `ParcelFileDescriptor.open`: they belong to the
  file as it is on disk, so what goes through them is the encrypted form.
* SQLite databases, see above, and files the app keeps in its cache directory on purpose.
* For Firefox, Firefox-derived browsers and IronFox, native Gecko profile directories (`files/mozilla`,
  `files/moz_profiles`, `files/geckoview`) are deliberately excluded from file encryption. Gecko and
  SQLite write those files through native code; encrypting them via Java hooks could corrupt the
  profile. The menu warns that browser history and profile data are not covered.
* For Termux (`com.termux`), its native Linux environment (`files/usr`, `files/usr-staging`, and
  `files/home`) is deliberately excluded. Termux binaries and shell processes access these paths
  directly; the Java hooks cannot encrypt them safely. The menu warns that these paths are not
  covered, while preventing the unlock-time sweep from encrypting and breaking installed packages.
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
        ├── B9CCrypto.java  B9CLockScreen.java  B9CEmblem.java  B9COverlay.java
        ├── B9CSettingsActivity.java  B9CFilePickerActivity.java
        ├── B9CBackup.java  B9CShare.java  B9CShareProvider.java
        ├── B9CFileStreams.java  B9CFileOutputStream.java  B9CFileInputStream.java
        └── B9CFileReader.java  B9CFileWriter.java  B9CPrintWriter.java
            B9CPrintStream.java  B9CRandomAccessFile.java  B9CProps.java
```

## License

Open source. Patches are provided as-is. Use at your own risk.
