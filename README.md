# Ribbon

A home screen for Tolino e-readers, built around [KOReader](https://github.com/koreader/koreader).
It opens with a start page you put together yourself: your book, new articles, your shelf, how much you
read. The bookmark ribbon on each cover shows how far you got.

| Start page | Another one | Its settings |
| --- | --- | --- |
| ![Start page: current book, articles, shelf, today's reading goal and a month of reading](docs/home.png) | ![Start page made for looking back: six months of reading, the last seven days, books finished this year](docs/home-log.png) | ![List of blocks with size, order and a switch for each](docs/home-settings.png) |

| Folders | All books | Light |
| --- | --- | --- |
| ![Library: folders with covers peeking out, then single books](docs/folders.png) | ![Library: covers in a grid with progress ribbons](docs/library.png) | ![Sliders for brightness and warmth](docs/light.png) |

## What it does

- **A start page from blocks:** current book, articles, shelf, daily goal, reading rhythm, highlights, looked-up words, a forgotten book, books this year, folders, buttons, and a note your server can write. Each has a switch, a size and options.
- **Change it by hand or by file:** hold a block to move or change it, or let a script or an AI agent edit one JSON file. A mistake in the file never breaks the page. [How it works](docs/START-PAGE.md).
- **Continue reading:** your current book with its progress, the time left and the day you will finish it. One tap opens it in KOReader.
- **Library:** every book on the reader with its cover. Browse your own folders, or filter by reading, new or finished. Sort by date, title or author. The page buttons turn the pages.
- **Mark as read:** hold a book, or a folder to mark everything inside. KOReader shows the same status. Folders say how many books will change and can be undone.
- **Page buttons do more:** hold one for light and warmth, the other to go home, also while reading in KOReader. Swap them or turn them off in the settings.
- **New articles arrive automatically:** what you save to your own server, or share from a phone, shows up within seconds. No "Sync now". If you like, the same server learns how far you read. [How to set it up](docs/PUSH.md).
- **Turns with the reader:** hold it upside down to read with the other hand. The page buttons change places too, and KOReader does the same.
- **Light, Wi-Fi and battery** on the home screen, including warmth on supported Tolinos.
- **A floating Home button** in other apps, with an optional Back button. Tolinos have neither for sideloaded apps.
- **Search** by title or author, with its own keyboard.
- **Apps:** put them in the bar at the bottom, hide the ones you never use. The Tolino app stays one tap away.
- **Updates** from this repository, installed only when you tap.
- **Made for e-ink:** no animations, no scrolling, and covers dithered once to the panel's 16 greys. The app is about 210 KB and uses no libraries.

The interface is in English and German. It follows the reader's language.

## Which readers

| Device | Status |
| --- | --- |
| Tolino Vision 6 (Android 8.1, firmware 16.2.1) | Works, including the light |
| Tolino Shine 4, Epos 3 | Same platform, so it should work. Untested |
| Other readers with Android 5.1 to 13 | Should work without warmth control and ghost clearing. Untested |

Android 14 and later refuse apps built this way, see [Why targetSdk is 22](CONTRIBUTING.md#why-targetsdk-is-22).

## Install

You need KOReader and a way to install APKs on your reader. On a Tolino that means ADB or the
hidden debug menu; [this guide](https://gist.github.com/hasezoey/d16ba0f980f00cd2193132afe4714c7c)
for the Vision 5 describes both. You do this at your own risk.

1. Download `Ribbon.apk` from the [latest release](https://github.com/Schmiddisen/ribbon-launcher/releases/latest) and install it, for example with `adb install Ribbon.apk`.
2. When Android asks for a home app, choose Ribbon, then "Always".
3. Open KOReader once and allow it to access your files.

**Updates:** Ribbon looks for a new version once a day when Wi-Fi is already on, and marks the
settings icon with a dot. Tap the version on the last page of the settings to install it. The first
time, Android asks you to allow installs from Ribbon.

**Going back:** in Ribbon's settings, tap "Go back to the Tolino home screen", pick the Tolino app
and "Always". Uninstalling Ribbon does the same. Before you uninstall, set both page buttons to
"Nothing" and switch off "Turn the screen with the reader" and "Get new articles automatically", which removes Ribbon's patches from KOReader.

## Privacy

Ribbon never changes your books. It keeps its start page in the folder `ribbon`. In KOReader's folder it writes a book's read status when
you change it, and up to two small [user patches](https://github.com/koreader/koreader/wiki/User-patches):
`patches/2-ribbon-buttons.lua` for the page buttons and for turning the screen, and
`patches/2-ribbon-progress.lua` if your server asks for reading progress. When one of these
changes, Ribbon closes a KOReader waiting in the background, so it starts again with the new state.
Ribbon has no accounts, ads or tracking. It makes two kinds of connection, and you can switch off both in the settings:

- The update check downloads a small file from GitHub.
- If KOReader's cloud storage has a WebDAV folder with sync folders, Ribbon asks that server and the
  current Wi-Fi's gateway for new books. It never sends the password. Your own server can ask how far you got in the
  books it sent; Ribbon reports that only to a server that proved it knows the password. [docs/PUSH.md](docs/PUSH.md) has the details.

## Contributing

Bug reports from real devices help most. [CONTRIBUTING.md](CONTRIBUTING.md) explains the build and
the code, [docs/RELEASING.md](docs/RELEASING.md) how a release is made.

## Credits

This repository is a fork of [Simple Ink Launcher](https://github.com/dsimbiriatin/simple-ink-launcher)
by Dmitriy Simbiriatin. Ribbon's code was written new, with ideas from that launcher and its forks by
[NeverSm1le](https://github.com/NeverSm1le/simple-ink-launcher-2),
[Confuxd](https://github.com/Confuxd/simple-ink-launcher) and
[davide125](https://github.com/davide125/simple-ink-launcher), and from
[InkNest](https://github.com/2techy/inknest). The light and refresh values for Tolino hardware come from
KOReader's [android-luajit-launcher](https://github.com/koreader/android-luajit-launcher).

The screenshots show public domain books from [Standard Ebooks](https://standardebooks.org).

Ribbon is not affiliated with tolino or KOReader.

## License

[GPL-3.0](COPYING). The bundled fonts Literata and Figtree are under the SIL Open Font License; their
license texts are in [app/src/main/assets/fonts](app/src/main/assets/fonts).
