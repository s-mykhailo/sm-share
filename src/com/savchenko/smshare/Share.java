package com.savchenko.smshare;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.net.Uri;
import android.nfc.NdefMessage;
import android.nfc.NdefRecord;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Тримає вибрані файли і маленький HTTP-сервер, з якого другий телефон їх качає. */
final class Share {

    interface Listener { void onStatus(String text); }

    static volatile Listener listener;

    /** Не більше стількох файлів можна вибрати й передати за один раз. */
    static final int MAX_FILES = 30;
    /** Верхня межа розміру одного файлу; більші не приймаються від чужого телефона. */
    static final long MAX_FILE_SIZE = 8L * 1024 * 1024 * 1024;
    /** Максимальна довжина імені файлу (у символах). */
    static final int MAX_NAME = 200;

    /** Один вибраний файл. */
    static final class Item {
        final Uri uri;
        final File file;
        final String name;
        final String mime;
        final long size;

        Item(Uri uri, File file, String name, String mime, long size) {
            this.uri = uri;
            this.file = file;
            this.name = name;
            this.mime = mime;
            this.size = size;
        }
    }

    static volatile Uri uri;
    static volatile File file;
    static volatile String name;
    static volatile String mime;
    static volatile long size = -1;

    private static final List<Item> selection = new ArrayList<>();

    private static Context app;
    private static ServerSocket server;
    static volatile int port;

    /** Швидкий режим (Wi-Fi Direct): дані мережі, яку створив цей телефон. */
    static volatile String directSsid, directPass;
    static final String DIRECT_IP = "192.168.49.1";

    private Share() {}

    static void status(String s) {
        Listener l = listener;
        if (l != null) l.onStatus(s);
    }

    /** Замінює весь вибір. Порожній список працює як {@link #stop()}. */
    static synchronized void setAll(Context c, List<Item> items) {
        if (items == null || items.isEmpty()) { stop(); return; }
        app = c.getApplicationContext();
        List<Item> next = new ArrayList<>();
        for (Item it : items) {
            if (it == null) continue;
            if (next.size() >= MAX_FILES) break;
            next.add(new Item(it.uri, it.file, safeName(it.name), safeMime(it.mime), it.size));
        }
        if (next.isEmpty()) { stop(); return; }
        selection.clear();
        selection.addAll(next);
        Item first = selection.get(0);
        uri = first.uri; file = first.file; name = first.name; mime = first.mime; size = first.size;
        startServer();
    }

    /** Копія поточного вибору; ніколи не null. */
    static synchronized List<Item> items() {
        return new ArrayList<>(selection);
    }

    /** Старий API для одного файлу: працює як setAll з одним елементом. */
    static synchronized void set(Context c, Uri u, File f, String n, long sz, String m) {
        List<Item> l = new ArrayList<>(1);
        l.add(new Item(u, f, n, m, sz));
        setAll(c, l);
    }

    static synchronized void stop() {
        selection.clear();
        name = null; uri = null; file = null; mime = null; size = -1;
        if (server != null) {
            try { server.close(); } catch (Exception ignored) {}
            server = null;
        }
    }

    static boolean active() { return name != null && server != null; }

    /** Безпечне ім'я: без шляхів, керуючих символів і надмірної довжини. */
    static String safeName(String n) {
        if (n == null) return "file";
        n = n.replace('\\', '/');
        int slash = n.lastIndexOf('/');
        if (slash >= 0) n = n.substring(slash + 1);
        n = n.replaceAll("[\\p{Cntrl}:*?\"<>|]", "_").trim();
        if (n.isEmpty() || n.equals(".") || n.equals("..")) n = "file";
        if (n.length() > MAX_NAME) {
            int dot = n.lastIndexOf('.');
            String ext = dot > 0 && n.length() - dot <= 20 ? n.substring(dot) : "";
            int keep = Math.max(1, MAX_NAME - ext.length());
            n = n.substring(0, keep) + ext;
        }
        return n;
    }

    /** Безпечний MIME: без керуючих символів (захист від ін'єкції заголовків). */
    static String safeMime(String m) {
        if (m == null) return "application/octet-stream";
        m = m.replaceAll("[\\p{Cntrl}]", "").trim();
        if (m.isEmpty()) return "application/octet-stream";
        if (m.length() > 120) m = m.substring(0, 120);
        return m;
    }

    private static void startServer() {
        if (server != null) return;
        for (int p = 8765; p < 8790; p++) {
            try { server = new ServerSocket(p); port = p; break; } catch (Exception ignored) {}
        }
        if (server == null) { status("Не вдалося запустити сервер"); return; }
        final ServerSocket ss = server;
        Thread t = new Thread(() -> {
            while (!ss.isClosed()) {
                try {
                    Socket s = ss.accept();
                    new Thread(() -> handle(s)).start();
                } catch (Exception e) {
                    break;
                }
            }
        }, "sm-share-server");
        t.setDaemon(true);
        t.start();
    }

    static String ip() {
        String fallback = null;
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                String n = ni.getName();
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (!(a instanceof Inet4Address) || !a.isSiteLocalAddress()) continue;
                    String s = a.getHostAddress();
                    if (n.startsWith("wlan") || n.startsWith("ap") || n.startsWith("swlan")) return s;
                    if (fallback == null && !n.startsWith("rmnet")) fallback = s;
                }
            }
        } catch (Exception ignored) {}
        return fallback;
    }

    static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8").replace("+", "%20"); }
        catch (Exception e) { return "file"; }
    }

    static String url() {
        String ip = directSsid != null ? DIRECT_IP : ip();
        if (ip == null || !active()) return null;
        List<Item> cur = items();
        if (cur.isEmpty()) return null;
        String base = "http://" + ip + ":" + port;
        if (cur.size() == 1) return base + "/d/0/" + enc(cur.get(0).name);
        return base + "/";
    }

    static byte[] ndefMessage() {
        String u = url();
        if (u == null) return null;
        if (directSsid != null) {
            byte[] pl = (directSsid + "\n" + directPass + "\n" + u).getBytes(StandardCharsets.UTF_8);
            return new NdefMessage(NdefRecord.createExternal("smshare.app", "p2p", pl),
                    NdefRecord.createUri(u)).toByteArray();
        }
        return new NdefMessage(NdefRecord.createUri(u)).toByteArray();
    }

    // ---------- HTTP ----------

    private static String readLine(InputStream in) throws Exception {
        StringBuilder sb = new StringBuilder();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') break;
            if (c != '\r') sb.append((char) c);
            if (sb.length() > 8192) break;
        }
        if (c == -1 && sb.length() == 0) return null;
        return sb.toString();
    }

    private static void handle(Socket sock) {
        try (Socket s = sock) {
            s.setSoTimeout(20000);
            InputStream in = s.getInputStream();
            String line = readLine(in);
            if (line == null) return;
            String h;
            while ((h = readLine(in)) != null && !h.isEmpty()) { /* пропускаємо заголовки */ }
            String[] parts = line.split(" ");
            String method = parts[0];
            String path = parts.length > 1 ? parts[1] : "/";
            OutputStream out = new BufferedOutputStream(s.getOutputStream(), 64 * 1024);

            List<Item> cur = items();
            if (cur.isEmpty()) {
                simple(out, "404 Not Found", "text/plain; charset=utf-8", "Файл більше не роздається");
                return;
            }
            if (path.startsWith("/d/")) {
                int idx = indexOfPath(path);
                if (idx < 0 || idx >= cur.size()) {
                    simple(out, "404 Not Found", "text/plain; charset=utf-8", "404");
                    return;
                }
                serveFile(out, cur.get(idx), idx, cur.size(), method.equals("HEAD"));
            } else if (path.equals("/list") || path.startsWith("/list?")) {
                sendManifest(out, cur);
            } else if (path.equals("/") || path.startsWith("/?")) {
                sendPage(out, cur);
            } else {
                simple(out, "404 Not Found", "text/plain; charset=utf-8", "404");
            }
        } catch (Exception ignored) {}
    }

    /** Номер файлу з /d/<номер>/<назва>; назва не використовується для доступу. */
    private static int indexOfPath(String path) {
        String p = path.substring(3);
        int q = p.indexOf('?');
        if (q >= 0) p = p.substring(0, q);
        int slash = p.indexOf('/');
        String num = slash >= 0 ? p.substring(0, slash) : p;
        try { return Integer.parseInt(num); } catch (Exception e) { return -1; }
    }

    private static void sendPage(OutputStream out, List<Item> cur) throws Exception {
        StringBuilder html = new StringBuilder("<!doctype html><meta charset=utf-8>"
                + "<meta name=viewport content='width=device-width'>"
                + "<body style='background:#111;color:#eee;font-family:sans-serif;padding:24px'>"
                + "<h3 style='font-weight:600'>Файли</h3><ul style='list-style:none;padding:0'>");
        for (int i = 0; i < cur.size(); i++) {
            Item it = cur.get(i);
            String link = "/d/" + i + "/" + enc(it.name);
            html.append("<li style='margin:14px 0'><a style='color:#fff;font-size:20px' href='")
                    .append(link).append("'>").append(escape(it.name)).append("</a>")
                    .append(it.size >= 0 ? " <span style='color:#999'>" + MainActivity.human(it.size) + "</span>" : "")
                    .append("</li>");
        }
        html.append("</ul></body>");
        simple(out, "200 OK", "text/html; charset=utf-8", html.toString());
    }

    /** Машинночитний список для нового застосунку на іншому телефоні. */
    private static void sendManifest(OutputStream out, List<Item> cur) throws Exception {
        StringBuilder sb = new StringBuilder("SMSHARE1\n");
        for (Item it : cur) {
            sb.append(it.size).append('\t').append(enc(it.name)).append('\t')
                    .append(enc(it.mime)).append('\n');
        }
        simple(out, "200 OK", "text/plain; charset=utf-8", sb.toString());
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }

    private static void simple(OutputStream out, String code, String type, String body) throws Exception {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        String head = "HTTP/1.1 " + code + "\r\nContent-Type: " + type + "\r\nContent-Length: " + b.length
                + "\r\nConnection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.UTF_8));
        out.write(b);
        out.flush();
    }

    /** Розмір для Content-Length, якщо він не був відомий при виборі файлу. */
    private static long knownSize(Item it) {
        if (it.file != null) return it.file.length();
        if (it.uri != null && app != null) {
            try (AssetFileDescriptor afd = app.getContentResolver().openAssetFileDescriptor(it.uri, "r")) {
                if (afd != null) return afd.getLength();
            } catch (Exception ignored) {}
        }
        return -1;
    }

    private static void serveFile(OutputStream out, Item it, int index, int count, boolean headOnly) throws Exception {
        InputStream src = null;
        try {
            if (it.file != null) src = new FileInputStream(it.file);
            else if (it.uri != null && app != null) src = app.getContentResolver().openInputStream(it.uri);
        } catch (Exception ignored) {}
        if (src == null) {
            simple(out, "404 Not Found", "text/plain; charset=utf-8", "Файл недоступний");
            return;
        }
        String n = it.name;
        long total = it.size;
        if (total < 0) total = knownSize(it);
        String ascii = n.replaceAll("[^A-Za-z0-9._-]", "_");
        if (ascii.isEmpty()) ascii = "file";
        StringBuilder head = new StringBuilder("HTTP/1.1 200 OK\r\n")
                .append("Content-Type: ").append(safeMime(it.mime)).append("\r\n")
                .append("Content-Disposition: attachment; filename=\"").append(ascii)
                .append("\"; filename*=UTF-8''").append(enc(n)).append("\r\n")
                .append("Connection: close\r\n");
        if (total >= 0) head.append("Content-Length: ").append(total).append("\r\n");
        head.append("\r\n");
        out.write(head.toString().getBytes(StandardCharsets.UTF_8));
        if (headOnly) { out.flush(); src.close(); return; }

        String tag = count > 1 ? " " + (index + 1) + "/" + count : "";
        try (InputStream in = src) {
            byte[] buf = new byte[256 * 1024];
            long sent = 0, lastReport = 0;
            int r;
            status("Передаю" + tag + "...");
            while ((r = in.read(buf)) != -1) {
                out.write(buf, 0, r);
                sent += r;
                if (sent - lastReport > 512 * 1024) {
                    lastReport = sent;
                    status(total > 0 ? "Передаю" + tag + ": " + (sent * 100 / total) + "%"
                            : "Передаю" + tag + ": " + (sent / 1024) + " КБ");
                }
            }
            out.flush();
            status(count > 1 ? "Готово " + (index + 1) + "/" + count + ": " + n
                    : "Готово! Файл передано (" + MainActivity.human(sent) + ")");
        }
    }
}
