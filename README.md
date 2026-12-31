# android_explorer

A minimalistic Android file explorer with a built-in archive engine. Kotlin + Jetpack Compose (Material 3, Material You dynamic color). The launcher name is **Explorer**; `android_explorer` is the project/package id.

## Requirements met
- **Android 12+** — `minSdk 31`, `compileSdk 35`, `targetSdk 35`.
- **Extract & create archives** — ZIP, 7z, TAR(.gz/.bz2/.xz) both ways; RAR extract (incl. common RAR5); standalone GZ/BZ2/XZ extract. Powered by Apache Commons Compress + junrar.
- **Password-protected extraction** — encrypted ZIP (ZipCrypto/AES via Zip4j), 7z, and RAR. When an archive needs a password the progress dialog prompts for one and retries, flagging a wrong password.
- **Extract here or to a chosen folder** — an in-app folder picker lets you extract into any directory (a folder named after the archive is created there).
- **Job bar, progress dialog + notification** — a foreground `FileJobService` runs every long job (extract, compress, copy, move, update download). While it runs, a slim bar along the bottom of every screen shows its name, bytes done and a Cancel button; tapping the bar opens the full progress dialog. The notification mirrors the same progress (with Cancel), and the finished / password / update-ready dialogs appear as before — all driven by one shared `JobProgressBus`.
- **Folder view** — each folder opens with a tappable path (jump to any folder above), the folder name in large type, and a sort control ("Name ↑": tap to pick the sort, tap the active one again to flip it) with the item count; the name moves into the top bar once you scroll. Rows show a plain file-type glyph, the name, and size + last-modified on the right (folder sizes are computed asynchronously). A grid view with real image thumbnails (Coil) is in the ⋮ menu.
- **Google Drive** — connect a Google account from the Google Drive row in Home's Places (OAuth via Play Services). Once connected, the row shows your Drive usage and tapping it opens your Drive in the same file browser UI (Disconnect is in its ⋮ menu; an expired session turns the row into Reconnect). Full read/write: browse, open (download-to-view), new folder, rename, delete (to Drive trash), and **copy/cut + paste that transfers across backends** — paste a local file into Drive to **upload**, paste a Drive file into a local folder to **download**, and cut/paste within Drive to move. **Google Docs, Sheets, Slides and Drawings open inside the app, view-only**: Docs and Slides in the PDF reader, Sheets in a viewer with a tab per sheet, charts, pinned row/column headers and pinch zoom. Long-press → *Edit in Google app* to change one; types Google can't export (Forms, Sites, …) open there directly. Copying these files out of Drive to local storage isn't supported yet.
- **Built-in viewers (plugins)** — text/code files, PDFs, and **images** open in the app's own screens instead of the system "open with" chooser, so a tap shows the file immediately. The **image viewer** is a full-screen gallery: it opens the tapped picture and lets you swipe through the other images in the same folder, with pinch / double-tap to zoom. Each viewer can be turned off (falling back to the system chooser) from the **Plugins** dialog (puzzle icon on Home).
- **Theme control** — System default / Light / Dark / **Black (OLED, true #000000)**, chosen from the ⋮ overflow menu (also on the Home screen) and persisted. Defaults to following the device. Managed by `ThemeManager`.
- **Create folders and files** — both available from the overflow menu.
- **Long-press context menu** — a bottom sheet (single column in portrait, two columns in landscape) with Open, Copy, Cut, Rename, Compress (Zip), Share, Extract (archives), **Details**, and Delete.
- **Multi-select** — enter selection mode either from the Select toggle in the browser toolbar or by **long-pressing a row's icon** (Gmail-style; long-pressing the rest of the row still opens the context menu); then row taps check items. The icon **3D-flips** from its file/folder glyph to a check as it's selected. The top bar shows the count plus Select all; Copy, Cut, Extract (single archive), Zip and Delete sit in a labelled bar along the bottom.
- **Storage analyzer** — an **"Analyze storage"** link under Home's storage figure opens a disk-usage view: a segmented **breakdown bar** shows the folder's split at a glance, then a ranked list of cards details each child (folders **and** files together) by on-disk size, with a proportion bar and % of the folder, so the top consumers surface first. Colour does one job — a single accent on the bars — while ranking reads from length + order and identity from the icon + name. Tap a folder to drill in; toggle largest/smallest-first. Sizes are computed off-thread and cached per folder for the session.
- **Clipboard** — Copy/Cut then **Paste** (paste icon appears in the toolbar and clears after a paste); recursive copy for folders, move-on-cut, auto-deduped names. Pasting runs as a foreground job with the same progress dialog + notification as archiving: a determinate bar with byte counts and file counts, a working Cancel, and it keeps running when you navigate away. Same-volume moves are renamed instantly instead of copied.
- **Details popup** — type, size (+ item count for folders), full path, and created / modified / accessed timestamps + permissions (via NIO `BasicFileAttributes`).
- **Adaptive orientation** — supports both portrait and landscape (follows the device's auto-rotate). Home switches between two columns (landscape) and one (portrait); browsing switches between the single folder view (portrait) and **two panes** (landscape). Rotating keeps the folder you are in; `configChanges` preserves state across rotation.
- **Two panes in landscape** — browsing in landscape shows two folders side by side. The active side has the thicker border; the strip between them copies or moves the selection straight to the other side (no copy-then-paste, and your clipboard is left alone), swaps the two sides, and holds Home and Search. Each side has its own path, sort, "Go to" menu (internal storage, SD cards, Download) and ⋮ menu (paste here, select, new folder/file, hidden files). The right side remembers its folder while the app runs.
- **Game controller support** — in two-pane mode the D-pad moves between rows (with a visible focus outline) and the buttons work as: **L1/R1** switch side, **A** open, **B** back, **X** select, **Y** context menu, **R2** copy across, **L2** move across. A hint strip with these appears once a controller is used.
- **Home** — one plain page: free space in large type with a bar split by file type (video, pictures, music, docs and other, summed from MediaStore; tap it to browse), an "Analyze storage" link, then **Places** (SD cards / USB, Download, the Documents / Pictures / Music / Video categories with their file counts, and Google Drive) and the last few **Recent** files (long-press for the file menu). "See all" opens the full recent-files list grouped by modified date (Today / Yesterday / This week / This month / Older).
- **Auto-update** — on launch the app asks GitHub for the latest release; if it is newer than the installed build it offers to download it. The APK downloads as a regular foreground job (same progress dialog, notification and Cancel), then the system installer opens. Offline or rate-limited checks fail silently.
- **All-files access** — requests `MANAGE_EXTERNAL_STORAGE` so it can browse and manage the whole device.

## Tests
Pure-JVM unit tests for the archive engine live in `app/src/test/java/com/android_explorer/archive/`:
```bash
./gradlew :app:testDebugUnitTest
```
They cover ZIP/7z/TAR round-trips, the Home storage-by-type classifier, encrypted-ZIP extraction (correct / wrong / missing password), zip-slip protection, and format detection.

## Project layout
```
app/src/main/java/com/android_explorer/
  archive/     ArchiveManager (extract/create), ArchiveType
  job/         JobProgress(+Bus), JobListener, TransferJobs (shared job pipeline)
  service/     FileJobService (foreground service + notifications)
  data/        FileRepository, StorageRepository, StorageBreakdown, RecentFilesRepository, FileItem,
               TransferClipboard, TransferManager (copy/move engine),
               AppUpdateRepository (GitHub release check + APK download)
  ui/update/   UpdateDialog (launch-time update prompt)
  ui/home/     HomeScreen + HomeViewModel
  ui/analyzer/ StorageAnalyzerScreen + StorageAnalyzerViewModel (disk-usage by size)
  ui/browser/  BrowserViewModel; BrowserScreen (portrait), DualPaneScreen (landscape two
               panes + controller), FolderListing, BrowserDialogs (menus shared by both)
  ui/components/ StorageSummary, PlaceRow, FileEntry, SelectionBars, dialogs,
               JobProgressDialog (+ JobStatusBar)
  ui/theme/    Material 3 theme (dynamic color)
  MainActivity.kt, App.kt
```

## Build
```bash
export ANDROID_HOME="$HOME/Library/Android/sdk"
./gradlew :app:assembleDebug
# → app/build/outputs/apk/debug/app-debug.apk
```

## Run on the emulator
```bash
export ANDROID_HOME="$HOME/Library/Android/sdk"
"$ANDROID_HOME/emulator/emulator" -avd android_explorer_avd &      # Android 14, arm64
adb install -r app/build/outputs/apk/debug/app-debug.apk
# Grant all-files access without hunting through Settings:
adb shell appops set com.android_explorer MANAGE_EXTERNAL_STORAGE allow
adb shell pm grant com.android_explorer android.permission.POST_NOTIFICATIONS
adb shell am start -n com.android_explorer/.MainActivity
```
On a real device, grant "All files access" for android_explorer in Settings → Apps → Special access.

## Notes / limitations
- RAR is extract-only (no open-source RAR writer exists); RAR5 support is best-effort via junrar.
- Creating archives is not password-protected (extraction of protected archives is fully supported).
- `local.properties` pins the SDK path for this machine; adjust if you move the SDK.
