# The start page

The start page is made of blocks. Every block can be switched off, and most come in several sizes.

| Block | Shows | Sizes |
| --- | --- | --- |
| Now reading | Your current book, the time left and the day you will finish it | wide small, medium, large; half medium |
| Articles | Unread files from your articles folder, with their reading time | wide medium, large; half medium |
| Book shelf | Recent books, new ones or one folder, as covers or spines | wide medium; half medium |
| Today's goal | Minutes read today, and the last seven days as ribbons | wide small; half small, medium |
| Reading rhythm | A dot for each day, bigger for longer reading: this month or six months | wide medium; half medium |
| Highlight | A passage you marked in KOReader | wide medium; half medium |
| Word you looked up | From KOReader's vocabulary builder, with its sentence | half medium |
| Pick for me | A book you haven't started | half medium |
| Books this year | Finished books, with a goal if you like | wide medium; half medium |
| Folders | Up to four folders | wide medium |
| Buttons | Search, a random book, Wi-Fi, night light, apps, folders and more | wide small; half medium |
| Note from outside | A text file, for example written by your server | wide small; half medium |

The first five are on at first. Blocks that don't fit go to a second page. Turn it with the page buttons, a swipe or a tap on "Page 1 of 2".

Times, streaks and the reading rhythm come from KOReader's statistics plugin, which is on unless you switched it off.

## On the reader

Hold a block to move it, change its size, open its options or hide it. On a book, choose "Change this
block" in the menu that opens. The settings have the whole list under "Start page". "Look" there has ready pages, the text size, the clock,
the bottom bar and undo for the last ten changes. You can save one page of your own.

## By file

Everything is in `ribbon/home.json` in the reader's main storage, so a script, a sync tool or an AI agent
can change it. Ribbon creates the folder with four files:

| File | |
| --- | --- |
| `home.json` | The page. Ribbon reads it when the start page appears, and writes it when you change something on the reader |
| `status.json` | What Ribbon made of it: `ok` and the blocks on each page, or the mistake and its line |
| `AGENTS.md` | Every block, option and value that the installed version knows |
| `my-page.json` | The page you saved, if you did |

A short example. What it leaves out is off or has its usual value:

```json
{
  "version": 1,
  "look": { "clock": "words" },
  "bar": ["library", "koreader", "search", "light"],
  "blocks": [
    { "type": "reading", "width": "wide", "size": "large" },
    { "type": "articles", "width": "half", "size": "medium", "folder": "Books/Articles", "first": "shortest" },
    { "type": "today", "width": "half", "size": "medium", "goal_minutes": 45 }
  ]
}
```

- **Mistakes are harmless.** The last good page stays, and the reader names the line.
- **Undo** covers changes by file too.
- **Unknown entries are kept.** `status.json` lists them, because they are often typing mistakes.
- **To start again,** delete `home.json`.
- **If the file has a mistake and you change the page on the reader,** your change wins. The faulty file stays as `home.broken.json`.

## A note from your server

Write a text file to `ribbon/note.txt` and switch on "Note from outside". A first line that starts with `# ` is
the title, a last line that starts with `-- ` names the sender:

```
# Good morning
3 articles came in overnight.
-- Home server
```

It is only text. Nothing in this folder is ever run.
