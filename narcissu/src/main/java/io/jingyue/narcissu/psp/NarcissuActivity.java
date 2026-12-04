package io.jingyue.narcissu.psp;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.os.StatFs;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.json.JSONArray;
import org.json.JSONObject;
import org.majiro.player.GameActivity;

/** Prepare immutable bundled assets once, then launch the original game directly. */
public final class NarcissuActivity extends Activity {
    private volatile boolean destroyed;
    private TextView status;
    private ProgressBar progress;
    private boolean running;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER);
        content.setPadding(48, 32, 48, 32);
        content.setBackgroundColor(0xff080c10);
        TextView title = new TextView(this);
        title.setText(R.string.app_name);
        title.setTextSize(25);
        title.setTextColor(0xffc6e5d2);
        title.setGravity(Gravity.CENTER);
        content.addView(title);
        status = new TextView(this);
        status.setText(R.string.loading);
        status.setTextColor(0xffeeeeee);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, 24, 0, 20);
        content.addView(status);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000);
        content.addView(progress, new LinearLayout.LayoutParams(600, 12));
        setContentView(content);
        prepare();
    }

    private void prepare() {
        if (running) return;
        running = true;
        new Thread(() -> {
            try {
                File game = prepareGame();
                runOnUiThread(() -> {
                    if (destroyed || isFinishing()) return;
                    Intent intent = new Intent(this, GameActivity.class);
                    // Reopening the desktop icon resumes an existing SDL owner.
                    intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                    intent.putExtra("game_path", game.getAbsolutePath());
                    intent.putExtra("game_title", getString(R.string.app_name));
                    intent.putExtra("standalone_game", true);
                    intent.putExtra("override_text_mode", "original");
                    intent.putExtra("override_touch_keys", false);
                    startActivity(intent);
                    finish();
                });
            } catch (Exception error) {
                android.util.Log.e("Narcissu", "Game preparation failed", error);
                runOnUiThread(() -> {
                    running = false;
                    if (destroyed || isFinishing()) return;
                    new AlertDialog.Builder(this).setTitle(R.string.preparation_failed)
                        .setMessage(error.getMessage())
                        .setPositiveButton(R.string.retry, (dialog, which) -> prepare())
                        .setNegativeButton(R.string.exit, (dialog, which) -> finish())
                        .setCancelable(false).show();
                });
            }
        }, "Narcissu-prepare").start();
    }

    private File prepareGame() throws Exception {
        File parent = new File(getFilesDir(), "bundled");
        mkdir(parent);
        try (FileOutputStream lockFile = new FileOutputStream(new File(parent, "prepare.lock"), true);
             FileLock lock = lockFile.getChannel().lock()) {
            byte[] manifestBytes;
            try (InputStream input = getAssets().open("game-manifest.json")) {
                manifestBytes = readSmall(input);
            }
            JSONObject manifest = new JSONObject(new String(manifestBytes, StandardCharsets.UTF_8));
            String identity = hex(MessageDigest.getInstance("SHA-256").digest(manifestBytes));
            JSONArray files = manifest.getJSONArray("files");
            File game = new File(parent, "narcissu");
            File stage = new File(parent, "narcissu.pending");
            File previous = new File(parent, "narcissu.previous");
            // Recover an interrupted directory swap before checking readiness.
            if (!game.exists() && previous.exists() && !previous.renameTo(game))
                throw new java.io.IOException("Cannot restore previous game resources");
            if (ready(game, files, identity)) {
                remove(stage); remove(previous);
                return game;
            }
            remove(stage); remove(previous);
            long total = manifest.getLong("bytes");
            long available = new StatFs(parent.getAbsolutePath()).getAvailableBytes();
            if (available < total + 64L * 1024 * 1024)
                throw new java.io.IOException(getString(R.string.storage_required,
                    (total + 64L * 1024 * 1024 - available + 1048575) / 1048576));
            runOnUiThread(() -> status.setText(R.string.preparing));
            mkdir(stage);
            long copied = 0;
            byte[] buffer = new byte[1024 * 1024];
            for (int i = 0; i < files.length(); i++) {
                JSONObject entry = files.getJSONObject(i);
                String name = entry.getString("path");
                File destination = member(stage, name);
                mkdir(destination.getParentFile());
                MessageDigest hash = MessageDigest.getInstance("SHA-256");
                long length = 0;
                try (InputStream input = getAssets().open("game/" + name);
                     FileOutputStream output = new FileOutputStream(destination)) {
                    int count;
                    while ((count = input.read(buffer)) != -1) {
                        if (destroyed) throw new java.io.IOException("Preparation interrupted");
                        output.write(buffer, 0, count);
                        hash.update(buffer, 0, count);
                        length += count;
                        copied += count;
                        int value = (int) (copied * 1000 / Math.max(1, total));
                        if (value != progressValue) {
                            progressValue = value;
                            runOnUiThread(() -> progress.setProgress(value));
                        }
                    }
                    output.getFD().sync();
                }
                if (length != entry.getLong("bytes") || !hex(hash.digest()).equals(entry.getString("sha256")))
                    throw new java.io.IOException("Game resource failed verification: " + name);
            }
            try (FileOutputStream marker = new FileOutputStream(new File(stage, ".ready"))) {
                marker.write(identity.getBytes(StandardCharsets.US_ASCII));
                marker.getFD().sync();
            }
            if (game.exists() && !game.renameTo(previous))
                throw new java.io.IOException("Cannot stage previous game resources");
            if (!stage.renameTo(game)) {
                if (previous.exists() && !previous.renameTo(game))
                    throw new java.io.IOException("Cannot restore game resources after update failure");
                throw new java.io.IOException("Cannot publish game resources");
            }
            remove(previous);
            return game;
        }
    }

    private int progressValue = -1;

    private static File member(File root, String name) throws Exception {
        File path = new File(root, name).getCanonicalFile();
        if (!path.getPath().startsWith(root.getCanonicalPath() + File.separator))
            throw new java.io.IOException("Invalid game resource path");
        return path;
    }

    private static boolean ready(File game, JSONArray files, String identity) throws Exception {
        File marker = new File(game, ".ready");
        if (!marker.isFile()) return false;
        try (InputStream input = new FileInputStream(marker)) {
            if (!identity.equals(new String(readSmall(input), StandardCharsets.US_ASCII))) return false;
        }
        for (int i = 0; i < files.length(); i++) {
            JSONObject row = files.getJSONObject(i);
            File file = member(game, row.getString("path"));
            if (!file.isFile() || file.length() != row.getLong("bytes")) return false;
        }
        return true;
    }

    private static byte[] readSmall(InputStream input) throws Exception {
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (output.size() + count > 1024 * 1024) throw new java.io.IOException("Manifest is too large");
            output.write(buffer, 0, count);
        }
        return output.toByteArray();
    }

    private static void mkdir(File directory) throws Exception {
        if (!directory.isDirectory() && !directory.mkdirs())
            throw new java.io.IOException("Cannot prepare game directory");
    }

    private static void remove(File file) throws Exception {
        if (!file.exists()) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children == null) throw new java.io.IOException("Cannot inspect staged game resources");
            for (File child : children) remove(child);
        }
        if (!file.delete()) throw new java.io.IOException("Cannot remove staged game resources");
    }

    private static String hex(byte[] data) {
        StringBuilder text = new StringBuilder(data.length * 2);
        for (byte value : data) text.append(String.format(java.util.Locale.ROOT, "%02x", value & 255));
        return text.toString();
    }

    @Override protected void onDestroy() {
        destroyed = true;
        super.onDestroy();
    }
}
