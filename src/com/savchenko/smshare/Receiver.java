package com.savchenko.smshare;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.Uri;
import android.net.wifi.WifiNetworkSpecifier;
import android.nfc.NdefMessage;
import android.nfc.NdefRecord;
import android.nfc.NfcAdapter;
import android.os.Build;
import android.os.Environment;
import android.os.Parcelable;
import android.provider.MediaStore;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Прийом файлів: Wi-Fi Direct (через NFC) і спільне збереження з перевіркою для всіх способів. */
final class Receiver {

    static volatile boolean busy;
    private static ConnectivityManager.NetworkCallback cb;

    /** Один файл зі списку, який віддав інший телефон. */
    private static final class Entry {
        final String name;
        final String mime;
        final long size;

        Entry(String name, String mime, long size) {
            this.name = name; this.mime = mime; this.size = size;
        }
    }

    private Receiver() {}

    static boolean isP2p(Intent i) {
        return i != null && NfcAdapter.ACTION_NDEF_DISCOVERED.equals(i.getAction());
    }

    static void receive(Context ctx, Intent i) {
        Context app = ctx.getApplicationContext();
        String[] d = parse(i);
        if (d == null) return;
        if (Build.VERSION.SDK_INT < 29) {
            Share.status("Для швидкого прийому потрібен Android 10+");
            return;
        }
        busy = true;
        Share.status("Підключаюсь до іншого телефона...");
        ConnectivityManager cm = (ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
        try {
            if (cb != null) { try { cm.unregisterNetworkCallback(cb); } catch (Exception ignored) {} }
            WifiNetworkSpecifier spec = new WifiNetworkSpecifier.Builder()
                    .setSsid(d[0]).setWpa2Passphrase(d[1]).build();
            NetworkRequest req = new NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .setNetworkSpecifier(spec).build();
            final String url = d[2];
            cb = new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network n) {
                    new Thread(() -> download(app, n, url), "sm-share-recv").start();
                }
                @Override public void onUnavailable() {
                    busy = false;
                    Share.status("Не вдалося підключитися. Прикладіть телефони ще раз");
                }
            };
            cm.requestNetwork(req, cb);
        } catch (Exception e) {
            busy = false;
            Share.status("Помилка підключення: " + e.getMessage());
        }
    }

    private static String[] parse(Intent i) {
        Parcelable[] raw = i.getParcelableArrayExtra(NfcAdapter.EXTRA_NDEF_MESSAGES);
        if (raw == null) return null;
        for (Parcelable p : raw) {
            for (NdefRecord r : ((NdefMessage) p).getRecords()) {
                if (r.getTnf() == NdefRecord.TNF_EXTERNAL_TYPE
                        && "smshare.app:p2p".equals(new String(r.getType(), StandardCharsets.UTF_8))) {
                    String[] parts = new String(r.getPayload(), StandardCharsets.UTF_8).split("\n");
                    if (parts.length >= 3) return parts;
                }
            }
        }
        return null;
    }

    private static void download(Context app, Network net, String url) {
        try {
            if (isDirectFile(url)) {
                Share.status("Качаю...");
                downloadOne(app, net, url, 0, 1);
            } else {
                downloadBatch(app, net, url);
            }
        } catch (Exception e) {
            Share.status("Помилка прийому: " + e.getMessage());
        } finally {
            busy = false;
            try {
                ConnectivityManager cm = (ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
                if (cb != null) cm.unregisterNetworkCallback(cb);
            } catch (Exception ignored) {}
            cb = null;
        }
    }

    /** Стара версія (і одиночний файл) дає пряме посилання /d/...; список — корінь. */
    private static boolean isDirectFile(String url) {
        try {
            String p = new URL(url).getPath();
            return p != null && p.startsWith("/d/");
        } catch (Exception e) {
            return false;
        }
    }

    /** Приймає всі файли зі списку по одному, звітує "3/12". */
    private static void downloadBatch(Context app, Network net, String url) throws Exception {
        String base = baseOf(url);
        List<Entry> entries = fetchManifest(net, base + "/list");
        if (entries.isEmpty()) {
            Share.status("На тому телефоні не вибрано файлів");
            return;
        }
        int n = entries.size();
        int ok = 0, bad = 0, fail = 0;
        String firstErr = null;
        for (int i = 0; i < n; i++) {
            Entry e = entries.get(i);
            String fileUrl = base + "/d/" + i + "/" + Share.enc(e.name);
            try {
                Share.status("Качаю " + (i + 1) + "/" + n + "...");
                int lvl = downloadOne(app, net, fileUrl, i, n);
                if (lvl >= Scan.BAD) bad++; else ok++;
            } catch (Exception ex) {
                fail++;
                if (firstErr == null) firstErr = e.name + ": " + ex.getMessage();
                Share.status("Файл " + (i + 1) + "/" + n + " (" + e.name + ") не прийнято: " + ex.getMessage());
            }
        }
        if (fail > 0) {
            Share.status("Готово " + (ok + bad) + " з " + n + ". Помилка: " + firstErr);
        } else if (bad > 0) {
            Share.status("Прийнято " + ok + " з " + n + ", видалено небезпечних: " + bad);
        } else {
            Share.status("Готово! Прийнято файлів: " + n);
        }
    }

    private static int downloadOne(Context app, Network net, String url, int index, int count) throws Exception {
        HttpURLConnection h = (HttpURLConnection) net.openConnection(new URL(url));
        h.setConnectTimeout(15000);
        h.setReadTimeout(30000);
        int code = h.getResponseCode();
        if (code != 200) throw new Exception("сервер відповів " + code);
        String name = nameFromUrl(url);
        String mime = Share.safeMime(h.getContentType());
        long total = h.getContentLengthLong();
        if (total > Share.MAX_FILE_SIZE) throw new Exception("файл завеликий");
        try (InputStream in = h.getInputStream()) {
            return saveStream(app, name, mime, in, total, index, count);
        }
    }

    private static String nameFromUrl(String url) {
        String s = url;
        int q = s.indexOf('?');
        if (q >= 0) s = s.substring(0, q);
        int slash = s.lastIndexOf('/');
        String raw = slash >= 0 ? s.substring(slash + 1) : "file";
        try { return URLDecoder.decode(raw, "UTF-8"); } catch (Exception e) { return raw; }
    }

    private static String baseOf(String url) throws Exception {
        URL u = new URL(url);
        String auth = u.getAuthority();
        if (auth == null || auth.isEmpty()) throw new Exception("погана адреса");
        return u.getProtocol() + "://" + auth;
    }

    private static List<Entry> fetchManifest(Network net, String url) throws Exception {
        HttpURLConnection h = (HttpURLConnection) net.openConnection(new URL(url));
        h.setConnectTimeout(15000);
        h.setReadTimeout(20000);
        int code = h.getResponseCode();
        if (code != 200) throw new Exception("сервер відповів " + code);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (InputStream in = h.getInputStream()) {
            byte[] buf = new byte[4096];
            int r;
            while ((r = in.read(buf)) != -1) {
                if (bos.size() + r > 64 * 1024) throw new Exception("список завеликий");
                bos.write(buf, 0, r);
            }
        }
        String text = new String(bos.toByteArray(), StandardCharsets.UTF_8);
        String[] lines = text.split("\n");
        if (lines.length == 0 || !"SMSHARE1".equals(lines[0].trim()))
            throw new Exception("невідомий формат списку");
        List<Entry> out = new ArrayList<>();
        for (int i = 1; i < lines.length && out.size() < Share.MAX_FILES; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) continue;
            String[] p = line.split("\t", -1);
            if (p.length < 3) continue;
            long sz;
            try { sz = Long.parseLong(p[0]); } catch (Exception e) { continue; }
            if (sz < 0) sz = -1;
            if (sz > Share.MAX_FILE_SIZE) continue;
            String nm, mm;
            try {
                nm = URLDecoder.decode(p[1], "UTF-8");
                mm = URLDecoder.decode(p[2], "UTF-8");
            } catch (Exception e) { continue; }
            out.add(new Entry(Share.safeName(nm), Share.safeMime(mm), sz));
        }
        return out;
    }

    static String safeName(String n) {
        return Share.safeName(n);
    }

    /**
     * Зберігає потік у Завантаження, перевіряє файл (Scan). Небезпечне видаляє.
     * Повертає рівень перевірки (Scan.OK / WARN / BAD). Кидає виняток, якщо прийом обірвався.
     */
    static int saveStream(Context app, String rawName, String mime, InputStream in, long total) throws Exception {
        return saveStream(app, rawName, mime, in, total, 0, 1);
    }

    static int saveStream(Context app, String rawName, String mime, InputStream in, long total,
                          int index, int count) throws Exception {
        ContentResolver cr = app.getContentResolver();
        if (total > Share.MAX_FILE_SIZE) throw new Exception("файл завеликий");
        String name = Share.safeName(rawName);
        if (mime == null) mime = "application/octet-stream";
        mime = Share.safeMime(mime);
        name = uniqueName(cr, name);
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        cv.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
        cv.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri out = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
        if (out == null) throw new Exception("не вдалося створити файл");
        String tag = count > 1 ? " (" + (index + 1) + "/" + count + ")" : "";
        try {
            long done = 0, last = 0, t0 = System.currentTimeMillis();
            try (OutputStream os = cr.openOutputStream(out)) {
                byte[] buf = new byte[256 * 1024];
                int r;
                while ((r = in.read(buf)) != -1) {
                    os.write(buf, 0, r);
                    done += r;
                    if (done > Share.MAX_FILE_SIZE) throw new Exception("файл завеликий");
                    if (done - last > 512 * 1024) {
                        last = done;
                        Share.status(total > 0 ? "Приймаю" + tag + ": " + (done * 100 / total) + "%"
                                : "Приймаю" + tag + ": " + MainActivity.human(done));
                    }
                }
            }
            if (total >= 0 && done != total) throw new Exception("передача обірвалась");
            double sec = Math.max(0.001, (System.currentTimeMillis() - t0) / 1000.0);

            Share.status("Перевіряю файл" + tag + "...");
            Scan.Result sr = Scan.scan(app, out, name);
            if (sr.level >= Scan.BAD) {
                cr.delete(out, null, null);
                Share.status("Файл " + name + tag + " видалено, він виглядає небезпечним:\n" + sr.text());
                return Scan.BAD;
            }
            cv.clear();
            cv.put(MediaStore.MediaColumns.IS_PENDING, 0);
            cr.update(out, cv, null, null);

            String speed = String.format("%s, %.2f МБ/с", MainActivity.human(done), done / 1048576.0 / sec);
            if (sr.level == Scan.WARN) {
                Share.status("Готово, але обережно. " + name + tag + " (" + speed + ") у Завантаженнях.\n" + sr.text());
            } else {
                Share.status("Готово! " + name + tag + " у Завантаженнях (" + speed + "). Перевірка: чисто");
                if (count == 1 && name.toLowerCase().endsWith(".apk")) {
                    try {
                        Intent v = new Intent(Intent.ACTION_VIEW)
                                .setDataAndType(out, "application/vnd.android.package-archive")
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                        app.startActivity(v);
                    } catch (Exception ignored) {}
                }
            }
            return sr.level;
        } catch (Exception e) {
            try { cr.delete(out, null, null); } catch (Exception ignored) {}
            throw e;
        }
    }

    /** Імена, уже зайняті в цьому запуску (захист від паралельних однакових назв). */
    private static final Set<String> usedNames = Collections.synchronizedSet(new HashSet<>());

    /** Не перезаписує наявні файли: додає " (1)", " (2)" тощо. */
    private static String uniqueName(ContentResolver cr, String name) {
        synchronized (usedNames) {
            if (usedNames.size() > 2000) usedNames.clear();
            if (!usedNames.contains(name) && !exists(cr, name)) {
                usedNames.add(name);
                return name;
            }
            String base = name, ext = "";
            int dot = name.lastIndexOf('.');
            if (dot > 0 && name.length() - dot <= 20) {
                base = name.substring(0, dot);
                ext = name.substring(dot);
            }
            for (int i = 1; i < 10000; i++) {
                String candidate = base + " (" + i + ")" + ext;
                if (!usedNames.contains(candidate) && !exists(cr, candidate)) {
                    usedNames.add(candidate);
                    return candidate;
                }
            }
            String candidate = base + " (" + System.currentTimeMillis() + ")" + ext;
            usedNames.add(candidate);
            return candidate;
        }
    }

    private static boolean exists(ContentResolver cr, String name) {
        try (Cursor c = cr.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.MediaColumns._ID},
                MediaStore.MediaColumns.DISPLAY_NAME + "=?", new String[]{name}, null)) {
            return c != null && c.moveToFirst();
        } catch (Exception e) {
            return false;
        }
    }
}
