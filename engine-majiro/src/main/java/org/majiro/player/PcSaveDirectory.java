package org.majiro.player;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Locale;
import java.util.HashMap;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.regex.Pattern;

/** Original files coexist with the player's versioned checkpoint tree. */
final class PcSaveDirectory {
    static final int STORY = 50000;
    static final int PROGRESS = 60000;
    private static final int LIMIT = 16 * 1024 * 1024;
    private static final Pattern SLOT = Pattern.compile("majiro_[0-9]{4}\\.sav");
    private static final char[] HEX = "0123456789abcdef".toCharArray();
    private final File folder;
    private final File game;
    private final boolean writable;
    private final Map<String, String> observed = new HashMap<>();
    private String format;

    PcSaveDirectory(File folder, File game, boolean writable) throws IOException {
        this.folder = folder;
        this.game = game;
        this.writable = writable;
        if (writable) recover();
    }

    String[] slots() {
        ArrayList<String> slots = new ArrayList<>();
        File[] files = folder.listFiles();
        if (files != null) for (File file : files) {
            if (file.isFile() && SLOT.matcher(file.getName().toLowerCase(Locale.ROOT)).matches()) {
                slots.add(file.getName());
            }
        }
        slots.sort(String.CASE_INSENSITIVE_ORDER);
        return slots.toArray(new String[0]);
    }

    private static String hex(byte[] bytes) {
        char[] chars = new char[bytes.length * 2];
        int at = 0;
        for (byte value : bytes) {
            chars[at++] = HEX[(value & 255) >>> 4];
            chars[at++] = HEX[value & 15];
        }
        return new String(chars);
    }

    private File find(String name) throws IOException {
        if (!SLOT.matcher(name).matches() && !name.equals("majiro_system.mss") && !name.equals("majiro_readmark.mss")) {
            throw new IOException("Unexpected native save name");
        }
        File[] matches = folder.listFiles(file -> file.getName().equalsIgnoreCase(name));
        if (matches == null || matches.length == 0) return null;
        if (matches.length != 1 || !matches[0].isFile() || Files.isSymbolicLink(matches[0].toPath())) {
            throw new IOException("Ambiguous native save");
        }
        return matches[0];
    }

    boolean hasProgress() throws IOException {
        return find("majiro_system.mss") != null || find("majiro_readmark.mss") != null;
    }

    private String executable(String signature) throws Exception {
        if (game == null || !signature.matches("MajiroSavV1\\.10[2-5]")) return "missing";
        byte[] wanted = (signature + "\0").getBytes(StandardCharsets.US_ASCII);
        for (File root : new File[]{game, new File(game, "bin")}) {
            if (!root.isDirectory() || !root.getCanonicalFile().equals(root)) continue;
            File[] candidates = root.listFiles(file -> file.getName().toLowerCase(Locale.ROOT).endsWith(".exe"));
            if (candidates == null) continue;
            Arrays.sort(candidates);
            for (File file : candidates) {
                if (!file.isFile() || file.length() > 128L * 1024 * 1024 || Files.isSymbolicLink(file.toPath())) continue;
                MessageDigest hash = MessageDigest.getInstance("SHA-256");
                boolean found = false;
                int matched = 0;
                byte[] bytes = new byte[65536];
                try (FileInputStream input = new FileInputStream(file)) {
                    for (int n; (n = input.read(bytes)) != -1;) {
                        hash.update(bytes, 0, n);
                        for (int i = 0; !found && i < n; i++) {
                            if (bytes[i] == wanted[matched]) matched++;
                            else matched = bytes[i] == wanted[0] ? 1 : 0;
                            found = matched == wanted.length;
                        }
                    }
                }
                if (found) return hex(hash.digest());
            }
        }
        return "missing";
    }

    private String format() throws Exception {
        if (format != null) return format;
        String matched = null;
        for (int version = 2; version <= 5; version++) {
            String candidate = "MajiroSavV1.10" + version;
            if (executable(candidate).equals("missing")) continue;
            if (matched != null) return "ambiguous";
            matched = candidate;
        }
        format = matched == null ? "missing" : matched;
        return format;
    }

    private static byte[] decode(String text) throws IOException {
        if (text.length() % 2 != 0 || text.length() > 2 * LIMIT) throw new IOException("PC file exceeds limit");
        byte[] result = new byte[text.length() / 2];
        for (int i = 0; i < result.length; i++) {
            int high = Character.digit(text.charAt(i * 2), 16);
            int low = Character.digit(text.charAt(i * 2 + 1), 16);
            if (high < 0 || low < 0) throw new IOException("Invalid PC byte");
            result[i] = (byte)((high << 4) | low);
        }
        return result;
    }

    private static void write(File file, byte[] bytes) throws IOException {
        if (!file.createNewFile()) throw new IOException("PC staging path occupied");
        try (FileOutputStream stream = new FileOutputStream(file)) {
            stream.write(bytes);
            stream.getFD().sync();
        }
        if (!Arrays.equals(bytes, Files.readAllBytes(file.toPath()))) throw new IOException("PC write verification");
    }

    private static void move(File from, File to) throws IOException {
        Files.move(from.toPath(), to.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    private void recover() throws IOException {
        File transaction = new File(folder, ".shiori-pc-pending");
        if (!transaction.exists()) return;
        if (!transaction.getCanonicalFile().equals(transaction)) throw new IOException("Invalid PC staging path");
        File journal = new File(transaction, "ready");
        if (journal.isFile()) {
            if (journal.length() > 160) throw new IOException("Invalid PC transaction");
            for (String name : Files.readAllLines(journal.toPath())) {
                String lower = name.toLowerCase(Locale.ROOT);
                File current = find(lower);
                File old = new File(transaction, name);
                File staged = new File(transaction, name + ".new");
                if (old.isFile()) {
                    if (Files.isSymbolicLink(old.toPath()) || old.length() > LIMIT) throw new IOException("Invalid PC backup");
                    File restoration = File.createTempFile("previous", ".tmp", transaction);
                    Files.copy(old.toPath(), restoration.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    move(restoration, new File(folder, name));
                } else if (current != null && !staged.exists()) {
                    move(current, staged);
                }
            }
        }
        move(transaction, new File(folder, ".shiori-pc-recovered-" + System.currentTimeMillis()));
    }

    private String publish(String query) throws Exception {
        if (!writable) return "disabled";
        String[] fields = query.split("\n", -1);
        if (fields.length != 4 || !fields[0].matches("pc_write [0-9]{1,4}")) return "error";
        int slot = Integer.parseInt(fields[0].substring(9));
        String story = String.format(Locale.ROOT, "majiro_%04d.sav", slot);
        Map<String, byte[]> updates = new LinkedHashMap<>();
        byte[] progress = decode(fields[2]);
        byte[] script = decode(fields[1]);
        if (script.length < 16 || !new String(script, 0, 16, StandardCharsets.US_ASCII).equals(format() + "\0")
                || progress.length < 0x9c58 || !new String(progress, 0, 16, StandardCharsets.US_ASCII).equals("MajiroSysV1.100\0")) {
            return "error";
        }
        updates.put("majiro_system.mss", progress);
        if (!fields[3].isEmpty()) updates.put("majiro_readmark.mss", decode(fields[3]));
        updates.put(story, script);
        File transaction = new File(folder, ".shiori-pc-pending");
        if (!transaction.mkdir()) throw new IOException("PC save transaction busy");
        try {
            ArrayList<String> names = new ArrayList<>();
            for (Map.Entry<String, byte[]> entry : updates.entrySet()) {
                String key = entry.getKey();
                File original = find(key);
                String name = original == null ? key : original.getName();
                if (original != null) {
                    if (original.length() > LIMIT) throw new IOException("PC file exceeds limit");
                    byte[] previous = Files.readAllBytes(original.toPath());
                    if (Arrays.equals(previous, entry.getValue())) continue;
                    if (key.equals(story) && (previous.length < 16 ||
                            !new String(previous, 0, 16, StandardCharsets.US_ASCII).equals(format() + "\0"))) {
                        throw new IOException("PC slot version differs");
                    }
                    if (observed.containsKey(key) && !observed.get(key).equals(hex(MessageDigest.getInstance("SHA-256").digest(previous)))) {
                        throw new IOException("PC save changed outside the active game");
                    }
                    write(new File(transaction, name), previous);
                }
                write(new File(transaction, name + ".new"), entry.getValue());
                names.add(name);
            }
            write(new File(transaction, "plan"), String.join("\n", names).getBytes(StandardCharsets.UTF_8));
            move(new File(transaction, "plan"), new File(transaction, "ready"));
            for (String name : names) move(new File(transaction, name + ".new"), new File(folder, name));
            File first = new File(folder, ".shiori-pc-original-" + slot);
            File backup = first.exists() ? new File(folder, ".shiori-pc-previous-" + slot) : first;
            File retired = new File(folder, ".shiori-retired-" + System.currentTimeMillis());
            if (backup.exists()) {
                if (!backup.getCanonicalFile().equals(backup) || !new File(backup, "ready").isFile()) {
                    throw new IOException("Unexpected PC backup");
                }
                move(backup, retired);
            }
            move(transaction, backup);
            if (retired.isDirectory()) {
                for (String name : updates.keySet()) new File(retired, name).delete();
                new File(retired, "ready").delete();
                retired.delete();
            }
            for (Map.Entry<String, byte[]> entry : updates.entrySet()) {
                observed.put(entry.getKey(), hex(MessageDigest.getInstance("SHA-256").digest(entry.getValue())));
            }
            return "OK";
        } catch (Exception error) {
            recover();
            throw error;
        }
    }

    synchronized String request(String query) {
        try {
            if (query.equals("pc_format")) return format();
            if (query.startsWith("pc_write ")) return publish(query);
            if (query.startsWith("pc_exe ")) return executable(query.substring(7));
            if (!query.startsWith("pc_read ")) return "error";
            File file = find(query.substring(8));
            if (file == null) return "missing";
            if (file.length() > LIMIT) return "error";
            byte[] bytes = Files.readAllBytes(file.toPath());
            if (bytes.length > LIMIT) return "error";
            String hash = hex(MessageDigest.getInstance("SHA-256").digest(bytes));
            observed.putIfAbsent(query.substring(8), hash);
            return hash + "\n" + hex(bytes);
        } catch (Exception error) {
            return "error";
        }
    }
}
