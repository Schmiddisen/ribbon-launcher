package app.ribbon.home;

import android.content.Context;

/** Writes AGENTS.md from the tables in {@link Home}, so it always lists what this version can do. */
final class Guide {
    private Guide() { }

    static String write(Context english) {
        StringBuilder b = new StringBuilder("# Changing Ribbon's start page\n\n"
                + "Written by Ribbon " + BuildConfig.VERSION_NAME + ". Changes to this file are lost.\n\n"
                + "Edit `home.json` in this folder. Ribbon reads it whenever the start page appears, and writes it when someone\n"
                + "changes the page on the reader, so read it again before you edit it.\n\n"
                + "Then look at `status.json`. `\"ok\": true` means the page is in use, and `pages` lists what stands on which page.\n"
                + "Otherwise `error` and `line` say what is wrong, and the reader keeps showing the last page without a mistake.\n"
                + "`ignored` lists entries Ribbon doesn't know. It keeps them in the file.\n\n"
                + "## The file\n\n"
                + "It is strict JSON: no comments and no comma after the last entry. The order of `blocks` is the order on the page.\n"
                + "A page has two columns and six rows. A `wide` block fills both columns, a `half` block one. `small` is one row\n"
                + "high, `medium` two, `large` four. What doesn't fit moves to a second page. Each type can appear once. Types\n"
                + "that are missing are off. Options that are missing have their usual value.\n\n"
                + "Folders are paths from the reader's main storage, such as `Books/Classics`. An empty one means automatic.\n\n"
                + "## Blocks\n\n"
                + "Every block has `type`, `on` (true or false), `width` and `size`.\n");
        for (Home.Kind k : Home.KINDS) {
            b.append("\n### `").append(k.type).append("`: ").append(english.getString(k.title)).append("\n\n- Width and size: ").append(Home.join(k.variants)).append('\n');
            for (Home.Option o : k.options) option(b, english, o);
        }
        b.append("\nThe note shows a text file in this folder, for example with news from your server. It is plain text. A first line\n"
                + "that starts with `# ` is its title, a last line that starts with `-- ` says who wrote it.\n\n"
                + "## `look`\n\n");
        for (Home.Option o : Home.LOOK) option(b, english, o);
        return b.append("\n## `bar`\n\nThe bottom bar, up to six of the actions below.\n\n"
                + "## Actions\n\nFor `bar` and for `items` of the buttons: ").append(Home.join(Home.ACTION_NAMES))
                .append(".\nAlso `app:` with a package name, such as `app:org.example.notes`, and `folder:` with a path.\n").toString();
    }

    private static void option(StringBuilder b, Context english, Home.Option o) {
        b.append("- `").append(o.key).append("` (").append(english.getString(o.title)).append("): ");
        switch (o.kind) {
            case Home.SWITCH: b.append("true or false"); break;
            case Home.CHOICE: b.append("one of ").append(Home.join(o.values)); break;
            case Home.SET: b.append("a list with any of ").append(Home.join(o.values)); break;
            case Home.NUMBER: b.append("a whole number from 0 to ").append(o.max).append(", 0 for no goal"); break;
            case Home.FOLDER: b.append("a folder"); break;
            case Home.FOLDERS: b.append("a list of up to four folders"); break;
            case Home.ACTIONS: b.append("a list of actions, see below"); break;
            default: b.append("a file name in this folder");
        }
        b.append(". Usually `").append(o.fallback instanceof java.util.List || o.fallback instanceof String ? Json.write(o.fallback) : o.fallback).append("`\n");
    }
}
