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

    Book(File f) {
        path = f.getPath();
        modified = f.lastModified();
        size = f.length();
        title = f.getName().replaceFirst("(?i)(\\.fb2)?\\.[a-z0-9]+$", "").replace('_', ' ').trim();
        author = "";
    }

    String extension() { return path.substring(path.lastIndexOf('.') + 1).toLowerCase(java.util.Locale.ROOT); }

    int percent() { return progress < 0 ? 0 : (int) Math.round(Math.min(1, progress) * 100); }

    long freshness() { return Math.max(lastRead, modified); }

    /** Everything visible, so the screen is only redrawn when something really changed. */
    String signature() { return path + title + author + percent() + state + lastRead; }
}
