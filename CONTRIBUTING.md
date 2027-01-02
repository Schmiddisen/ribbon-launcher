# Contributing

## Reporting a problem

Please include the reader's model, its firmware version, the KOReader version, and what you did.
A photo of the screen helps with ghosting and layout problems.

## Building

You need JDK 17 or later and the Android SDK with platform 35.

    ./gradlew testReleaseUnitTest assembleDebug

The APK ends up in `app/build/outputs/apk/debug`. A debug build can't be installed over a released
one, because it has a different signature. Uninstall the released one first.

To try it without a reader, use an Android 8.1 (API 27) emulator with a 1264 x 1680 screen and
install KOReader's x86 APK there.

## The code

Everything is in `app/src/main/java/app/ribbon/home`, in plain Java and without libraries.

| File | Purpose |
| --- | --- |
| `MainActivity` | The screens: start page, library, apps, light, settings. One view draws them all |
| `Home` | What the start page shows: the blocks, their sizes and options, where they stand, and the [file](docs/START-PAGE.md) |
| `HomeStore`, `Json`, `Guide` | Reads and writes that file, finds mistakes and their line, undo, and the guide next to it |
| `StartPage`, `StartSettings` | Draws the start page, and its settings |
| `Days` | Minutes read on each day: streaks, and the day a book will be done |
| `Search` | Search with its own keyboard |
| `Page` | Base of every screen: tap and hold areas, the sheet at the bottom, the light panel |
| `Ink` | Drawing: type, icons, covers and the ribbon. All sizes are fractions of the screen width |
| `Library` | Finds books and reads KOReader's history, progress and statistics |
| `Sidecar` | KOReader's metadata file of one book: finds it and sets the read status |
| `Folder` | The library as folders |
| `Lua` | Reads and edits KOReader's data files without running them |
| `Epub`, `Covers` | Book details, and covers prepared for 16 greys |
| `Apps` | Installed, pinned and hidden apps; opens books in KOReader |
| `Light` | Brightness and warmth |
| `Buttons`, `res/raw/buttons.lua` | The page buttons on an upright and a turned screen, what holding them does, and the KOReader patch for both |
| `LinkActivity` | `ribbon://light` and `ribbon://home`, which that patch opens |
| `FloatingButtons`, `BackService` | Home and Back over other apps |
| `Courier`, `Sender`, `Received` | New books from a server or phone: when to connect, the [protocol](docs/PUSH.md), and what arrived before |
| `Progress`, `res/raw/progress.lua` | Reading progress for a server that asks, and the KOReader patch that saves where chapters start |
| `Updater` | Looks for releases on GitHub and hands them to Android's installer |
| `App` | Start-up, and stepping back after repeated crashes |

Texts are in `res/values` (English) and `res/values-de` (German), those of the start page in `start.xml`. Please add both.

## Adding a block

1. Add a line to `Home.KINDS`: the name in the file, the sizes, the options. The settings screen, the
   checks and the guide for agents follow from it.
2. Draw it in `StartPage.block`. A small block has 85 units of height, a medium one 190, a large one 400.
   Say what will appear there while it is empty.
3. If it needs new data, look for it in `Library.scan`, only while the block is on, and add it to
   `Snapshot.signature`. Otherwise the page won't be redrawn when it changes.

Never rename or remove a block, an option or a value: files on readers use them. Blocks show text and
never run anything.

## Writing to KOReader's files

KOReader keeps the open book's metadata in memory and saves it when it leaves the screen or closes. A
change made behind its back would be overwritten, so end a waiting KOReader first with
`Apps.stopKoreader()`. Replace only the entry you mean to change, and let `Sidecar` check the result.

## Designing for e-ink

- Every redraw is a visible flicker. Draw a page once, and only again if something on it changed.
- No animations, no scrolling, no feedback that lasts a fraction of a second.
- Black on white. Thin grey lines and light grey text disappear on the panel.
- Bitmaps are drawn at the size they were dithered for, never scaled.
- Give memory back when KOReader is in front: these readers have about 1 GB.

## Why targetSdk is 22

On Android 8.1, apps that target 22 get access to storage, the light and floating buttons when they
are installed. Newer targets would need several switches in Android's settings, which Tolinos hide.
Android also refuses the Tolino's own warmth setting to apps with a newer target.
