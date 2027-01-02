package app.ribbon.home;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * A server or phone that offers books, as described in docs/PUSH.md. Both sides prove that they know the
 * password without sending it, so asking a stranger is harmless and a stranger's files are never kept.
 */
final class Sender {
    static final int PORT = 8098;
    private static final String BASE = "/ribbon/1/";
    private static final SecureRandom RANDOM = new SecureRandom();

    final String host;
    private final int port;
    private final byte[] key;

    Sender(String host, int port, String password) {
        this.host = host;
        this.port = port;
        key = password.getBytes(StandardCharsets.UTF_8);
    }

    String list() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        fetch("list", out, 4 << 20);
        return out.toString("UTF-8");
    }

    /** Writes the file only as long as the size is right; the caller deletes it if this fails. */
    void file(String name, long size, File to) throws IOException {
        try (FileOutputStream out = new FileOutputStream(to)) {
            if (fetch("file/" + encode(name), out, size) != size) throw new IOException("incomplete");
            out.getFD().sync();
        }
    }

    void done(String name) throws IOException {
        HttpURLConnection h = open("done/" + encode(name), nonce(), 15_000);
        try {
            h.getResponseCode();
        } finally {
            h.disconnect();
        }
    }

    /** Only for a sender whose list asked for it, because the list proves who it is. */
    void progress(String json) throws IOException {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        String nonce = nonce(), path = BASE + "progress";
        HttpURLConnection h = open("progress", nonce, 15_000);
        try {
            h.setRequestMethod("POST");
            h.setDoOutput(true);
            h.setFixedLengthStreamingMode(body.length);
            h.setRequestProperty("Content-Type", "application/json");
            h.setRequestProperty("X-Ribbon-Auth", sign(key, "POST\n" + path + "\n" + nonce + "\n" + hex(sha256().digest(body))));
            try (OutputStream out = h.getOutputStream()) { out.write(body); }
            if (h.getResponseCode() != 204) throw new IOException("HTTP " + h.getResponseCode());
        } finally {
            h.disconnect();
        }
    }

    /** The held connection. Reading a line from it blocks until there is news or a sign of life. */
    HttpURLConnection waiting() throws IOException {
        String nonce = nonce();
        HttpURLConnection h = open("wait", nonce, 130_000);
        try {
            check(h, nonce, sha256());
            return h;
        } catch (IOException | RuntimeException e) {
            h.disconnect();
            throw e;
        }
    }

    private long fetch(String what, OutputStream out, long limit) throws IOException {
        String nonce = nonce();
        HttpURLConnection h = open(what, nonce, 30_000);
        try {
            if (h.getResponseCode() != 200) throw new IOException("HTTP " + h.getResponseCode());
            MessageDigest digest = sha256();
            long total = 0;
            try (InputStream in = h.getInputStream()) {
                byte[] b = new byte[1 << 16];
                for (int n; (n = in.read(b)) > 0; ) {
                    if ((total += n) > limit) throw new IOException("too large");
                    digest.update(b, 0, n);
                    out.write(b, 0, n);
                }
            }
            check(h, nonce, digest);
            return total;
        } finally {
            h.disconnect();
        }
    }

    private HttpURLConnection open(String what, String nonce, int patience) throws IOException {
        String path = BASE + what;
        HttpURLConnection h = (HttpURLConnection) new URL("http", host, port, path).openConnection(Proxy.NO_PROXY);
        h.setConnectTimeout(8_000);
        h.setReadTimeout(patience);
        h.setUseCaches(false);
        h.setInstanceFollowRedirects(false);
        h.setRequestProperty("Accept-Encoding", "identity");
        h.setRequestProperty("X-Ribbon-Nonce", nonce);
        h.setRequestProperty("X-Ribbon-Auth", sign(key, "GET\n" + path + "\n" + nonce));
        return h;
    }

    private void check(HttpURLConnection h, String nonce, MessageDigest body) throws IOException {
        if (h.getResponseCode() != 200) throw new IOException("HTTP " + h.getResponseCode());
        String proof = h.getHeaderField("X-Ribbon-Proof"), expected = sign(key, "OK\n" + nonce + "\n" + hex(body.digest()));
        if (proof == null || !MessageDigest.isEqual(proof.getBytes(StandardCharsets.UTF_8), expected.getBytes(StandardCharsets.UTF_8))) throw new IOException("not our sender");
    }

    private static String nonce() {
        byte[] b = new byte[16];
        RANDOM.nextBytes(b);
        return hex(b);
    }

    static String sign(byte[] key, String text) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return hex(mac.doFinal(text.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder s = new StringBuilder();
        for (byte b : bytes) s.append(Character.forDigit(b >> 4 & 15, 16)).append(Character.forDigit(b & 15, 16));
        return s.toString();
    }

    static String encode(String name) {
        StringBuilder s = new StringBuilder();
        for (byte b : name.getBytes(StandardCharsets.UTF_8)) {
            if (b >= 'a' && b <= 'z' || b >= 'A' && b <= 'Z' || b >= '0' && b <= '9' || b == '-' || b == '_' || b == '.') s.append((char) b);
            else s.append('%').append(hex(new byte[]{b}).toUpperCase(java.util.Locale.ROOT));
        }
        return s.toString();
    }
}
