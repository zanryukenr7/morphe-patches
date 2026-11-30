# Next Workspace Handoff — LibreTorrent and Public-File Privacy

**Repository:** `zanryukenr7/morphe-patches`

**Branch:** `arena/f729a5e6-morphe-patches` — active; continue on this branch

**PR:** [#1](https://github.com/zanryukenr7/morphe-patches/pull/1)

**Code status:** No LibreTorrent code changes have been made.

## User's requested outcome

- Focus privacy work on **public/shared files and downloads**, not blanket encryption of all app-private data.
- Protect browser and torrent downloads where it can be done safely. Investigate cookies if feasible, while distinguishing app-private cookie storage from public files.
- Fix the LibreTorrent behavior the user reproduced: with two movies in a folder, selecting only movie 1 still results in **both movies becoming playable offline**.
- Add two LibreTorrent liquid-glass themes, based on the approved concepts:
  1. Dark black/translucent glass.
  2. Light frosted glass with soft pink and blue accents.
- Include exactly **one small BLACK 9 CLOUD dragon-and-AK-47 emblem** in a profile/theme button. The user rejected mockups with multiple differently drawn marks and approved the revised concept with one.
- Do not claim a route is encrypted, blocked, or compatibility-tested without evidence and device testing. Respect scoped-storage and file-picker boundaries.

## LibreTorrent investigation so far

- F-Droid metadata identified **LibreTorrent 4.1.1** as the current version, built from GitHub source commit `ae96f20b9852d2140fd704a3f2451ed7679e35a0`.
- In upstream source, `AddTorrentViewModel` builds a priority array with `IGNORE` for unselected files and `DEFAULT` for selected files, then passes the priorities in `AddTorrentParams`.
- `TorrentSessionImpl` converts those values and calls libtorrent's `set_file_priorities`.
- That source path looks intentional, but it **does not explain** why the user's two movies both become playable offline. Do not "fix" this by changing selection logic without tracing the actual APK/engine behavior.
- The user does not have an APK locally and asked us to obtain one from GitHub. GitHub source and release metadata are accessible, but the release APK download redirects to `release-assets.githubusercontent.com`, which this workspace cannot reach.
- The user then uploaded a split universal APK archive:
  - `/tmp/arena-coding-uploads/LibreTorrent-4.1.1-universal.7z.001.html`
  - `/tmp/arena-coding-uploads/LibreTorrent-4.1.1-universal.7z.002.html`
  - `/tmp/arena-coding-uploads/LibreTorrent-4.1.1-universal.7z.003.html`
- Parts 001 and 002 were each 25,165,824 bytes. The partial archive made from only those two failed validation because part 003 was not yet uploaded. After part 003 arrived, the attempted reassembly could not run because workspace tools began failing with: **"The workspace exceeds its snapshot limit."** The complete archive has not been validated or extracted.
- Earlier temporary support packages included `py7zr` under `/tmp/arena-py7z`; if still available, import with `PYTHONPATH=/tmp/arena-py7z`.

## Firefox and privacy caveats

- Firefox's Android DownloadManager route was previously found to set a destination in a public external directory. App-only `Environment` rewrites may not intercept writes performed inside Android's framework DownloadManager service.
- Firefox cookies generally reside in Gecko profile SQLite files in app-private storage; they are not the same thing as public/shared files. Encrypting native SQLite safely requires a SQLite-aware solution and can corrupt profiles if done with generic stream hooks.
- Torrent downloads may be written by native libtorrent code or through a user-granted storage URI. Generic Java file hooks are not proof of encryption or blocking for those routes.
- Investigate each route and fail closed where a safe redirect/block is possible. Do not imply complete protection when an unhooked native/framework/provider route remains.

## Approved visual previews

- `design/libretorrent-liquid-glass-preview.png` — dark glass concept.
- `design/libretorrent-liquid-glass-soft-preview.png` — light pink/blue concept, revised to show one small emblem.
- These are design previews only; no themes or profile control have been implemented.
- The original emblem artwork was not found; the preview uses an approximation. Ask for the original image only if an exact match is required.

## Workspace and file-safety notes

- All workspace file tools (including Bash and read/write attempts) have been blocked since the snapshot-limit error, so cleanup and PDF creation could not be performed.
- Before the block, tracked edits from an earlier generic storage-hardening attempt were restored after the user clarified the narrower public-file scope.
- The last successful status check showed untracked `backups/`, `black9cloud-morphe/design/`, and generated `design/`. **Do not delete the user's `backups/` or `black9cloud-morphe/design/` files.**
- The workspace blocker is not known to be a rate limit; no reset time is available. The next workspace should first verify file access and branch/status, preserving user files.

## Next steps

1. Restore workspace access; verify branch and status without deleting user files.
2. Reassemble all three archive parts in order, validate the 7z archive, and extract the APK to `/tmp` only.
3. Inspect APK package/version/signature and trace the real file-selection and libtorrent paths.
4. Determine whether the second movie is actually transferred or merely preallocated/logically full; the user reports it becomes playable offline, so test the data path rather than assuming it is only sparse-file sizing.
5. Add the LibreTorrent Morphe patch only after locating stable APK targets. Implement both themes and a single-emblem profile/theme control against the real UI, then build and test.
6. Keep Firefox, cookies, and public-download route analysis separate; document any unsupported route rather than calling it protected.
7. Be explicit about which parts were source-inspected versus APK/device-tested.

## Source links

- [LibreTorrent source](https://github.com/proninyaroslav/libretorrent)
- [F-Droid metadata](https://github.com/f-droid/fdroiddata/blob/master/metadata/org.proninyaroslav.libretorrent.yml)
- [LibreTorrent 4.1.1 GitHub release](https://github.com/proninyaroslav/libretorrent/releases/tag/4.1.1)
- [Universal APK release asset](https://github.com/proninyaroslav/libretorrent/releases/download/4.1.1/LibreTorrent-4.1.1-universal.apk)

---
*Saved from user paste in new workspace `arena/6a230d79-morphe-patches` after file access was restored. Original PR branch: `arena/f729a5e6-morphe-patches`.*
