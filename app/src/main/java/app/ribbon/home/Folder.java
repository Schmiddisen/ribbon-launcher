package app.ribbon.home;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;

/** A folder on the reader, seen through the books in it. Folders without books don't exist here. */
final class Folder {
    final String path;
    /** Books directly in this folder. */
    final List<Book> books = new ArrayList<>();
    /** Books in this folder and everything below it. */
    final List<Book> all = new ArrayList<>();

    private Folder(String path) { this.path = path; }

    static Folder of(String path, List<Book> library) {
        Folder f = new Folder(path);
        for (Book b : library) {
            if (!b.path.startsWith(path + "/")) continue;
            f.all.add(b);
            if (parent(b.path).equals(path)) f.books.add(b);
        }
        return f;
    }

    /** The deepest folder that holds every book, so the library doesn't open on a lone "Books" folder. */
    static String top(List<Book> library) {
        String top = null;
        for (Book b : library) {
            if (top == null) top = parent(b.path);
            while (!b.path.startsWith(top + "/")) top = parent(top);
        }
        return top == null ? "" : top;
    }

    List<Folder> folders() {
        TreeSet<String> names = new TreeSet<>();
        for (Book b : all) {
            String rest = b.path.substring(path.length() + 1);
            if (rest.contains("/")) names.add(rest.substring(0, rest.indexOf('/')));
        }
        List<String> order = new ArrayList<>(names);
        Collections.sort(order, Collator.getInstance());
        List<Folder> out = new ArrayList<>();
        for (String n : order) out.add(of(path + "/" + n, all));
        return out;
    }

    List<Book> newest(int max) {
        List<Book> out = new ArrayList<>(all);
        Collections.sort(out, (a, b) -> Long.compare(b.freshness(), a.freshness()));
        return out.subList(0, Math.min(max, out.size()));
    }

    String name() { return path.substring(path.lastIndexOf('/') + 1); }

    private static String parent(String p) { return p.substring(0, p.lastIndexOf('/')); }
}
