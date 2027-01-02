package app.ribbon.home;

import java.io.File;

final class Book {
    static final int NEW = 0, READING = 1, FINISHED = 2;

    final String path;
    final long modified, size;
    String title, author;
    /** 0..1, or -1 when never opened. */
    double progress = -1;
    int state = NEW;
    long lastRead;
    int pages;
    String md5;
    /** Words in the text, counted only for articles; 0 if unknown. */
    int words;
    /** The day the status was last set, such as 2026-12-31, or null. */
    String marked;

    Book(File f) {
        path = f.getPath();
        modified = f.lastModified();
        size = f.length();
        title = f.getName().replaceFirst("(?i)(\\.fb2)?\\.[a-z0-9]+$", "").replace('_', ' ').trim();
        author = "";
    }

    String extension() { return path.substring(path.lastIndexOf('.') + 1).toLowerCase(java.util.Locale.ROOT); }

    int percent() { return progress < 0 ? 0 : (int) Math.round(Math.min(1, progress) * 100); }

    /** Minutes to read the whole text at a usual pace, 0 if unknown. */
    int minutes() { return words == 0 ? 0 : Math.max(1, Math.round(words / 230f)); }

    long freshness() { return Math.max(lastRead, modified); }

    /** Everything visible, so the screen is only redrawn when something really changed. */
    String signature() { return path + title + author + percent() + state + lastRead + words + marked; }
}
