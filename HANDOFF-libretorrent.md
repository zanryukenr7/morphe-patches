# Handoff — LibreTorrent Liquid-Glass Themes

**Repository:** `zanryukenr7/morphe-patches`

**Branch:** `arena/6a230d79-morphe-patches` (from `10b58e2` of `main`) — active

**Code status:** Implemented, built, and CI-verified. Not yet opened as a PR.

## User's requested outcome

- Two LibreTorrent liquid-glass themes, based on the approved concepts:
  1. Dark black/translucent glass.
  2. Light frosted glass with soft pink and blue accents.
- Exactly **one small BLACK 9 CLOUD dragon-and-AK-47 emblem** in a profile/theme button (user rejected mockups with multiple differently drawn marks).
- Implement as a patch against the real APK UI, then build/test.
- Privacy scope for any future privacy work: public/shared files and downloads only, not blanket app-private encryption; Firefox/cookies caveats apply; no unverified protection claims.
- File-selection bug (select 1 of 2 files still downloads whole folder) — user declared resolved upstream ("the developer seems to have updated"); do not patch unless reopened.
- Do not claim encryption/blocking/compatibility without evidence and device testing.
- Do not delete the user's `backups/` or `black9cloud-morphe/design/` files.

## What is implemented

Five new files plus the CI workflow, all committed on this branch:

- `patches/src/main/kotlin/app/morphe/patches/libretorrent/shared/Constants.kt` — `COMPATIBILITY_LIBRETORRENT` (pkg `org.proninyaroslav.libretorrent`, 4.1.1, versionCode 9000350, minSdk 24, cert SHA-256 `b088d472…e583`).
- `patches/src/main/kotlin/app/morphe/patches/libretorrent/theme/Fingerprints.kt` — `SetupThemeFingerprint` (methodCall `setTheme`), `HomeMenuItemClickListenerFingerprint`, `IsNightModeActiveFingerprint`.
- `patches/src/main/kotlin/app/morphe/patches/libretorrent/theme/LiquidGlassThemePatch.kt` — the patch: dark/light palettes (~51 pinned Material3 color roles each incl. `android:windowBackground`), 5 strings, home-menu item inserted at index 0 (emblem icon, `showAsAction=always`), 2 styles appended to `res/values/themes.xml` as `MorpheGlassDark`/`MorpheGlassLight` (parent `BaseTheme`), emblem resource copy, 3 bytecode hooks, `setExtensionIsPatchIncluded`.
- `extensions/libretorrent/build.gradle.kts` — `extension { name = "extensions/libretorrent.mpe" }`, namespace `app.morphe.extension`, compileSdk 36, minSdk 24, Java 17, `compileOnly(libs.annotation)`.
- `extensions/libretorrent/src/main/AndroidManifest.xml` — bare `<manifest/>`.
- `extensions/libretorrent/src/main/java/app/morphe/extension/libretorrent/glass/GlassThemePatch.java` — runtime half: `isPatchIncluded`/`applyTheme`/`onHomeMenuItem`/`glassNightModeOverride`, framework `AlertDialog` single-choice picker (default/dark/light) + `Activity.recreate()`; prefs file `morphe_glass`, key `mode`; `getIdentifier` lookups only, no app R class.
- `patches/src/main/resources/libretorrent/drawable/b9c_emblem.png` — bundled emblem (82×128, transparent, 14,691 B) → target `res/drawable/b9c_emblem.png`. Raw sources in `design/` untouched.
- `.github/workflows/build_libretorrent.yml` — branch CI (see below).
- `HANDOFF-libretorrent.md` — this file.

## Build/test status (2026-11-30)

- Local gradle is impossible in this sandbox (`~/.gradle` absent; only github.com/codeload/api.github.com/npmjs/pypi reachable) — **CI is the only compile path**.
- The repo's `build_pull_request.yml` only fires for `dev` (absent on this fork) and is not dispatchable (404 on `gh workflow run`). PR #1's branch proved the fix: a workflow file **on the branch itself** with a `push` trigger runs.
- `.github/workflows/build_libretorrent.yml` does that: push to `arena/6a230d79-morphe-patches` (also `pull_request: main` and `workflow_dispatch`), Java 21, `burrunan/gradle-cache-action@v3`, GITHUB_ACTOR/GITHUB_TOKEN fallback chain for GitHub Packages auth, then:
  1. `./gradlew :patches:test --no-daemon`
  2. `./gradlew :patches:buildAndroid -PpatchesName="Morphe Test Build" --no-daemon`
  3. **Verify step**: `unzip -l` must show `libretorrent`/`b9c_emblem` entries and `strings` must find `LiquidGlassThemePatch|GlassThemePatch|morphe_glass` inside the `.mpp` (sandbox cannot download the artifact — `blob.core.windows.net` unreachable — so CI proves packaging itself).
  4. Upload `patches/build/libs`.
- **Results:** run 46520665938 green (4m57s, artifact `patches-2.4.0.mpp` 19,378,998 B); run 46522134932 green (4m30s) **including the verification step**. Compilation, packaging, and bundle contents are confirmed. On-device behavior (themes applied, picker dialog, emblem tint) is **not** tested.

## Key implementation facts (details in the files)

- Exact bytecode hooks: `setupTheme` (regs=5/ins=1) insert `EXT.applyTheme(v4)` after `setTheme` at index+1 via `getInstruction<FiveRegisterInstruction>.registerC`; `isNightModeActive` (regs=2/ins=1) prepend `glassNightModeOverride(v1)` → `if-ltz v0, :orig` → `return v0`; `onMenuItemClickListener` (regs=3/ins=1) prepend `requireContext(v1)` → `onHomeMenuItem(v0, v2)` → `if-eqz v0, :orig` → `return v0` (no `const/4` — `move-result` already holds the boolean).
- `ThemeActivity.onCreate` order: `pref=…; enableEdgeToEdge(); setupTheme(); super.onCreate();` — hook runs before view inflation; the night-mode override reads prefs directly, so running before `applyTheme` is safe.
- Patcher API: values-file appends (`strings.xml`, `themes.xml`) use `resourceXml(path, copy = false)` (add/replace same-name, remove none); `res/menu/home.xml` keeps default copy; `addInstructionsWithLabels(0, smali)` for internal-label prepends (ForceSystemFontPatch precedent).
- Dialog is framework `AlertDialog`: `gradle/libs.versions.toml` has no `material` module, so `MaterialAlertDialogBuilder` is unavailable without a catalog change; visual parity with the app's Material dialogs unverified until device test.
- `values-night/themes.xml` only redefines `AppTheme.Black` — irrelevant to `BaseTheme`-parented glass styles; `values-v31` dynamic colors avoided by parenting `BaseTheme`.
- Tint: only `iconTint` in the repo is `values/styles.xml:12` (FAB/popup); SearchBar action icons untinted → emblem PNG colors render as-is (high confidence, unverified on device).
- `extendWith("extensions/libretorrent.mpe")` resolves the `.mpe` from inside the `.mpp` via `classLoader.getResourceAsStream` — hence the verify step greps the jar.
- `settings.gradle.kts` auto-includes extension dirs via the `app.morphe.patches` settings plugin; no explicit `include` needed. `patch(default = true)` is valid DSL.

## Next steps

1. Open a PR from `arena/6a230d79-morphe-patches` to `main` (the workflow's `pull_request: main` trigger will run CI on it).
2. Device test the patched APK: both themes apply, picker opens from the emblem menu item, night-mode override follows the selected theme, emblem shows with correct colors, no dialog/style regressions.
3. If the picker dialog's Material look matters, consider adding a `material` catalog entry and switching `GlassThemePatch.java` to `MaterialAlertDialogBuilder`.
4. Keep any future privacy work scoped to public/shared files; do not reopen the file-selection bug unless the user does.

## Source links

- [LibreTorrent source](https://github.com/proninyaroslav/libretorrent) (tag 4.1.1, extracted to `/tmp/libretorrent-src/`)
- [LibreTorrent 4.1.1 GitHub release](https://github.com/proninyaroslav/libretorrent/releases/tag/4.1.1)
- Extracted APK: `/tmp/libretorrent-apk/` (dex + manifest for tracing)
- Morphe patcher API read via `gh api repos/MorpheApp/morphe-patcher/contents/...`

---
*CI-verified build on `arena/6a230d79-morphe-patches`. Earlier PR #1 (`arena/f729a5e6-morphe-patches`, BLACK 9 CLOUD storage bundle) remains open and separate.*
