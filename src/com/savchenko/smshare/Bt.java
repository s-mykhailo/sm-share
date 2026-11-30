package com.savchenko.smshare;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothServerSocket;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.content.res.AssetFileDescriptor;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.List;
import java.util.UUID;

/**
 * Передача між двома SM Share по Bluetooth (RFCOMM), без пари і без системних діалогів обміну.
 * Приймач слухає, відправник знаходить його пошуком, приймач підтверджує файли, далі йде потік.
 * Один файл іде старим протоколом (сумісність), кілька — новим пакетним.
 */
final class Bt {

    static final UUID SERVICE = UUID.fromString("5b0e7e1a-8f3c-4c2e-9b6a-53a7c1d0e5f1");
    private static final int MAGIC = 0x534D5348;        // "SMSH": один файл
    private static final int MAGIC_BATCH = 0x534D5349;  // "SMSI": кілька файлів
    private static final int BUF = 64 * 1024;

    interface Accept { boolean ask(String name, long size, String from); }

    static volatile boolean listening;
    private static BluetoothServerSocket server;

    private Bt() {}

    static BluetoothAdapter adapter(Context c) {
        BluetoothManager m = (BluetoothManager) c.getSystemService(Context.BLUETOOTH_SERVICE);
        return m == null ? null : m.getAdapter();
    }

    // ---------- прийом ----------

    static synchronized void listen(Context c, Accept accept) {
        stopListen();
        BluetoothAdapter a = adapter(c);
        if (a == null || !a.isEnabled()) { Share.status("Увімкни Bluetooth"); return; }
        final Context app = c.getApplicationContext();
        final BluetoothServerSocket ss;
        try {
            ss = a.listenUsingInsecureRfcommWithServiceRecord("SM Share", SERVICE);
        } catch (Exception e) {
            Share.status("Bluetooth не запустився: " + e.getMessage());
            return;
        }
        server = ss;
        listening = true;
        Thread t = new Thread(() -> {
            while (listening && server == ss) {
                try {
                    BluetoothSocket s = ss.accept();
                    handle(app, s, accept);
                } catch (Exception e) {
                    break;
                }
            }
            synchronized (Bt.class) { if (server == ss) { listening = false; server = null; } }
        }, "sm-share-bt");
        t.setDaemon(true);
        t.start();
    }

    static synchronized void stopListen() {
        listening = false;
        if (server != null) {
            try { server.close(); } catch (Exception ignored) {}
            server = null;
        }
    }

    private static void handle(Context app, BluetoothSocket s, Accept accept) {
        Receiver.busy = true;
        try (BluetoothSocket sock = s) {
            DataInputStream in = new DataInputStream(new BufferedInputStream(sock.getInputStream(), BUF));
            DataOutputStream out = new DataOutputStream(sock.getOutputStream());
            int magic = in.readInt();
            if (magic == MAGIC) receiveSingle(app, sock, in, out, accept);
            else if (magic == MAGIC_BATCH) receiveBatch(app, sock, in, out, accept);
        } catch (Exception e) {
            Share.status("Помилка Bluetooth: " + e.getMessage());
        } finally {
            Receiver.busy = false;
        }
    }

    private static void receiveSingle(Context app, BluetoothSocket sock, DataInputStream in,
                                      DataOutputStream out, Accept accept) throws Exception {
        String name = in.readUTF();
        String mime = in.readUTF();
        long size = in.readLong();
        if (size < 0 || size > Share.MAX_FILE_SIZE) {
            Share.status("Файл завеликий або некоректний, прийом відхилено");
            out.writeByte(0);
            out.flush();
            return;
        }
        String from = remoteName(sock);
        boolean ok = accept.ask(Receiver.safeName(name), size, from);
        out.writeByte(ok ? 1 : 0);
        out.flush();
        if (!ok) { Share.status("Прийом відхилено"); return; }
        Share.status("Приймаю по Bluetooth...");
        int lvl = Receiver.saveStream(app, name, mime, new Limited(in, size), size);
        out.writeByte(lvl >= Scan.BAD ? 2 : 1);
        out.flush();
    }

    private static void receiveBatch(Context app, BluetoothSocket sock, DataInputStream in,
                                     DataOutputStream out, Accept accept) throws Exception {
        int count = in.readInt();
        if (count < 1 || count > Share.MAX_FILES) {
            Share.status("Некоректна кількість файлів у списку");
            return;
        }
        String[] names = new String[count];
        String[] mimes = new String[count];
        long[] sizes = new long[count];
        long total = 0;
        for (int i = 0; i < count; i++) {
            names[i] = Receiver.safeName(in.readUTF());
            mimes[i] = Share.safeMime(in.readUTF());
            sizes[i] = in.readLong();
            if (sizes[i] < 0 || sizes[i] > Share.MAX_FILE_SIZE) {
                Share.status("Файл " + (i + 1) + "/" + count + " завеликий або некоректний, прийом відхилено");
                out.writeByte(0);
                out.flush();
                return;
            }
            total += sizes[i];
        }
        String from = remoteName(sock);
        boolean ok = accept.ask(count + " файлів", total, from);
        out.writeByte(ok ? 1 : 0);
        out.flush();
        if (!ok) { Share.status("Прийом відхилено"); return; }

        int okN = 0, badN = 0, failN = 0;
        String firstErr = null;
        for (int i = 0; i < count; i++) {
            Limited lim = new Limited(in, sizes[i]);
            int result = 0;
            try {
                Share.status("Приймаю " + (i + 1) + "/" + count + " по Bluetooth...");
                int lvl = Receiver.saveStream(app, names[i], mimes[i], lim, sizes[i], i, count);
                result = lvl >= Scan.BAD ? 2 : 1;
                if (result == 2) badN++; else okN++;
            } catch (Exception e) {
                // Дочитуємо залишок, щоб наступний файл почався з правильного місця.
                byte[] junk = new byte[8192];
                try { while (lim.read(junk) != -1) { /* drain */ } } catch (Exception ignored) {}
                failN++;
                if (firstErr == null) firstErr = names[i] + ": " + e.getMessage();
                Share.status("Файл " + (i + 1) + "/" + count + " (" + names[i] + ") не збережено: " + e.getMessage());
            }
            out.writeByte(result);
            out.flush();
        }
        if (failN > 0) {
            Share.status("Прийнято " + (okN + badN) + " з " + count + ". Помилка: " + firstErr);
        } else if (badN > 0) {
            Share.status("Прийнято " + okN + " з " + count + ", видалено небезпечних: " + badN);
        } else {
            Share.status("Готово! Прийнято файлів: " + count);
        }
    }

    private static String remoteName(BluetoothSocket sock) {
        String from = "";
        try { from = sock.getRemoteDevice().getName(); } catch (Exception ignored) {}
        return from == null ? "" : from;
    }

    /** Віддає рівно size байтів з потоку. */
    private static final class Limited extends InputStream {
        private final InputStream in;
        private long left;

        Limited(InputStream in, long size) { this.in = in; this.left = size; }

        @Override public int read() throws java.io.IOException {
            if (left <= 0) return -1;
            int b = in.read();
            if (b >= 0) left--;
            return b;
        }

        @Override public int read(byte[] b, int off, int len) throws java.io.IOException {
            if (left <= 0) return -1;
            int r = in.read(b, off, (int) Math.min(len, left));
            if (r > 0) left -= r;
            return r;
        }
    }

    // ---------- передача ----------

    static void send(Context c, BluetoothDevice dev) {
        final Context app = c.getApplicationContext();
        final List<Share.Item> items = Share.items();
        if (items.isEmpty()) return;
        final int count = items.size();
        new Thread(() -> {
            BluetoothAdapter a = adapter(app);
            try {
                long[] sizes = new long[count];
                for (int i = 0; i < count; i++) {
                    sizes[i] = resolveSize(app, items.get(i));
                    if (sizes[i] < 0) {
                        Share.status("Невідомий розмір файлу: " + items.get(i).name);
                        return;
                    }
                }
                if (a != null) a.cancelDiscovery();
                Share.status("Підключаюсь...");
                try (BluetoothSocket s = dev.createInsecureRfcommSocketToServiceRecord(SERVICE)) {
                    s.connect();
                    DataOutputStream out = new DataOutputStream(new BufferedOutputStream(s.getOutputStream(), BUF));
                    DataInputStream in = new DataInputStream(s.getInputStream());
                    if (count == 1) sendSingle(app, out, in, items.get(0), sizes[0]);
                    else sendBatch(app, out, in, items, sizes);
                }
            } catch (Exception e) {
                Share.status("Не вдалося передати: " + e.getMessage()
                        + ". Перевір, що на іншому телефоні натиснуто 'Отримати по Bluetooth'");
            }
        }, "sm-share-bt-send").start();
    }

    private static long resolveSize(Context app, Share.Item it) {
        long size = it.size;
        if (size < 0 && it.uri != null) {
            try (AssetFileDescriptor afd = app.getContentResolver().openAssetFileDescriptor(it.uri, "r")) {
                if (afd != null) size = afd.getLength();
            } catch (Exception ignored) {}
        }
        return size;
    }

    private static InputStream open(Context app, Share.Item it) throws Exception {
        if (it.file != null) return new FileInputStream(it.file);
        return app.getContentResolver().openInputStream(it.uri);
    }

    private static void sendSingle(Context app, DataOutputStream out, DataInputStream in,
                                   Share.Item it, long size) throws Exception {
        out.writeInt(MAGIC);
        out.writeUTF(it.name);
        out.writeUTF(Share.safeMime(it.mime));
        out.writeLong(size);
        out.flush();
        Share.status("Чекаю підтвердження на іншому телефоні...");
        if (in.readByte() != 1) { Share.status("Інший телефон відхилив файл"); return; }

        InputStream src = open(app, it);
        if (src == null) { Share.status("Не вдалося прочитати файл"); return; }
        long sent = 0, last = 0, t0 = System.currentTimeMillis();
        try (InputStream is = src) {
            byte[] buf = new byte[BUF];
            int r;
            while ((r = is.read(buf)) != -1) {
                out.write(buf, 0, r);
                sent += r;
                if (sent - last > 128 * 1024) {
                    last = sent;
                    double sec = Math.max(0.5, (System.currentTimeMillis() - t0) / 1000.0);
                    Share.status(String.format("Передаю по Bluetooth: %d%% (%.0f КБ/с)",
                            size > 0 ? sent * 100 / size : 0, sent / 1024.0 / sec));
                }
            }
        }
        out.flush();
        int res = in.readByte();
        Share.status(res == 1 ? "Готово! Файл передано (" + MainActivity.human(sent) + ")"
                : "Інший телефон видалив файл як небезпечний");
    }

    private static void sendBatch(Context app, DataOutputStream out, DataInputStream in,
                                  List<Share.Item> items, long[] sizes) throws Exception {
        int count = items.size();
        out.writeInt(MAGIC_BATCH);
        out.writeInt(count);
        for (int i = 0; i < count; i++) {
            out.writeUTF(items.get(i).name);
            out.writeUTF(Share.safeMime(items.get(i).mime));
            out.writeLong(sizes[i]);
        }
        out.flush();
        Share.status("Чекаю підтвердження на іншому телефоні...");
        if (in.readByte() != 1) { Share.status("Інший телефон відхилив файли"); return; }

        int okN = 0, badN = 0, failN = 0;
        long totalSent = 0;
        String firstErr = null;
        for (int i = 0; i < count; i++) {
            Share.Item it = items.get(i);
            String tag = (i + 1) + "/" + count;
            try {
                InputStream src = open(app, it);
                if (src == null) throw new Exception("не вдалося прочитати файл");
                long sent = 0, last = 0, t0 = System.currentTimeMillis();
                Share.status("Передаю " + tag + ": " + it.name);
                try (InputStream is = src) {
                    byte[] buf = new byte[BUF];
                    int r;
                    while ((r = is.read(buf)) != -1) {
                        out.write(buf, 0, r);
                        sent += r;
                        if (sent - last > 128 * 1024) {
                            last = sent;
                            double sec = Math.max(0.5, (System.currentTimeMillis() - t0) / 1000.0);
                            Share.status(String.format("Передаю %s: %d%% (%.0f КБ/с)", tag,
                                    sizes[i] > 0 ? sent * 100 / sizes[i] : 0, sent / 1024.0 / sec));
                        }
                    }
                }
                if (sent != sizes[i]) throw new Exception("розмір файлу змінився під час передачі");
                totalSent += sent;
                out.flush();
            } catch (Exception e) {
                // Потік більше не синхронізований — далі передавати не можна.
                Share.status("Помилка " + tag + " (" + it.name + "): " + e.getMessage());
                return;
            }
            int res;
            try { res = in.readByte(); }
            catch (Exception e) { Share.status("Зв'язок обірвався на " + tag); return; }
            if (res == 1) {
                okN++;
            } else if (res == 2) {
                badN++;
                Share.status("Файл " + tag + " (" + it.name + ") видалено як небезпечний");
            } else {
                failN++;
                if (firstErr == null) firstErr = it.name;
                Share.status("Файл " + tag + " (" + it.name + ") не прийнято");
            }
        }
        if (failN > 0) {
            Share.status("Передано " + (okN + badN) + " з " + count + ". Помилка: " + firstErr);
        } else if (badN > 0) {
            Share.status("Передано " + okN + " з " + count + ", видалено небезпечних: " + badN);
        } else {
            Share.status("Готово! Передано файлів: " + count + " (" + MainActivity.human(totalSent) + ")");
        }
    }
}
