package app.ribbon.home;

import android.util.Xml;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLDecoder;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.xmlpull.v1.XmlPullParser;

/** Title, author and cover of an EPUB. */
final class Epub implements Closeable {
    private final ZipFile zip;
    String title, author, cover;

    Epub(File f) throws Exception {
        zip = new ZipFile(f);
        try {
            read();
        } catch (Exception e) {
            zip.close();
            throw e;
        }
    }

    private void read() throws Exception {
        String opf = null;
        XmlPullParser x = open("META-INF/container.xml");
        for (int t = x.next(); t != XmlPullParser.END_DOCUMENT && opf == null; t = x.next()) {
            if (t == XmlPullParser.START_TAG && local(x).equals("rootfile")) opf = x.getAttributeValue(null, "full-path");
        }
        if (opf == null) throw new IOException("no package file");
        String dir = opf.contains("/") ? opf.substring(0, opf.lastIndexOf('/') + 1) : "";
        String coverId = null, byProperty = null, byId = null, byName = null;
        x = open(opf);
        java.util.Map<String, String> images = new java.util.HashMap<>();
        for (int t = x.next(); t != XmlPullParser.END_DOCUMENT; t = x.next()) {
            if (t != XmlPullParser.START_TAG) continue;
            String tag = local(x);
            if (tag.equals("title") && title == null) title = clean(x.nextText());
            else if (tag.equals("creator") && author == null) author = clean(x.nextText());
            else if (tag.equals("meta") && "cover".equals(x.getAttributeValue(null, "name"))) coverId = x.getAttributeValue(null, "content");
            else if (tag.equals("item")) {
                String type = x.getAttributeValue(null, "media-type"), href = x.getAttributeValue(null, "href");
                String id = x.getAttributeValue(null, "id"), props = x.getAttributeValue(null, "properties");
                if (type == null || href == null || !type.startsWith("image/") || type.contains("svg")) continue;
                images.put(id, href);
                if (props != null && props.contains("cover-image")) byProperty = href;
                if (byName == null && (href + id).toLowerCase(java.util.Locale.ROOT).contains("cover")) byName = href;
            } else if (tag.equals("spine")) break;
        }
        if (coverId != null) byId = images.get(coverId);
        String href = byProperty != null ? byProperty : byId != null ? byId : byName;
        if (href != null) cover = resolve(dir, href);
    }

    byte[] coverBytes() throws IOException { return cover == null ? null : bytes(zip, zip.getEntry(cover), 24 << 20); }

    /** Roughly how many words the text has. */
    int words() throws IOException {
        int n = 0;
        for (ZipEntry e : java.util.Collections.list(zip.entries())) {
            String name = e.getName().toLowerCase(java.util.Locale.ROOT);
            if (name.endsWith(".xhtml") || name.endsWith(".html") || name.endsWith(".htm")) n += words(bytes(zip, e, 8 << 20));
        }
        return n;
    }

    /** Counts what stands between tags, outside of the head, styles and scripts. */
    static int words(byte[] html) {
        String s = new String(html, java.nio.charset.StandardCharsets.UTF_8);
        int n = 0, body = s.indexOf("<body");
        boolean in = false;
        for (int i = Math.max(0, body); i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '<') {
                int end = s.startsWith("<style", i) ? s.indexOf("</style", i) : s.startsWith("<script", i) ? s.indexOf("</script", i) : i;
                i = s.indexOf('>', Math.max(i, end));
                if (i < 0) break;
                in = false;
            } else if (Character.isLetterOrDigit(c)) {
                if (!in) n++;
                in = true;
            } else if (Character.isWhitespace(c)) in = false;
        }
        return n;
    }

    private XmlPullParser open(String name) throws Exception {
        ZipEntry e = zip.getEntry(name);
        if (e == null) throw new IOException("missing " + name);
        XmlPullParser x = Xml.newPullParser();
        x.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
        x.setInput(new java.io.ByteArrayInputStream(bytes(zip, e, 8 << 20)), null);
        return x;
    }

    static byte[] bytes(ZipFile zip, ZipEntry e, int limit) throws IOException {
        if (e == null) return null;
        try (InputStream in = zip.getInputStream(e)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream(1 << 15);
            byte[] b = new byte[1 << 14];
            for (int n; (n = in.read(b)) > 0; ) {
                out.write(b, 0, n);
                if (out.size() > limit) throw new IOException("too large");
            }
            return out.toByteArray();
        }
    }

    private static String resolve(String dir, String href) throws IOException {
        String p = dir + URLDecoder.decode(href.replace("+", "%2B"), "UTF-8");
        java.util.ArrayDeque<String> out = new java.util.ArrayDeque<>();
        for (String part : p.split("/")) {
            if (part.equals("..")) out.pollLast();
            else if (!part.equals(".") && !part.isEmpty()) out.add(part);
        }
        return android.text.TextUtils.join("/", out);
    }

    private static String local(XmlPullParser x) { String n = x.getName(); return n.substring(n.indexOf(':') + 1); }

    private static String clean(String s) {
        s = s == null ? "" : s.trim().replaceAll("\\s+", " ");
        return s.isEmpty() ? null : s;
    }

    @Override public void close() throws IOException { zip.close(); }
}
