package io.jingyue.narcissu.psp;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.TextView;
import java.io.File;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import org.majiro.player.GameActivity;

/** Start the bundled game directly without extracting its resource archives. */
public final class NarcissuActivity extends Activity {
    private volatile boolean destroyed;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        TextView loading = new TextView(this);
        loading.setText(R.string.loading);
        loading.setTextSize(20);
        loading.setTextColor(0xffc6e5d2);
        loading.setGravity(Gravity.CENTER);
        loading.setBackgroundColor(0xff080c10);
        setContentView(loading);
        launch();
    }

    private void launch() {
        new Thread(() -> {
            try {
                removeLegacyCopy();
                runOnUiThread(() -> {
                    if (destroyed || isFinishing()) return;
                    Intent intent = new Intent(this, GameActivity.class);
                    intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                    intent.putExtra("game_title", getString(R.string.app_name));
                    intent.putExtra("standalone_game", true);
                    intent.putExtra("bundled_assets", true);
                    intent.putExtra("override_text_mode", "original");
                    intent.putExtra("override_touch_keys", false);
                    startActivity(intent);
                    finish();
                });
            } catch (Exception error) {
                android.util.Log.e("Narcissu", "Game launch failed", error);
                runOnUiThread(() -> {
                    if (destroyed || isFinishing()) return;
                    new AlertDialog.Builder(this).setTitle(R.string.preparation_failed)
                        .setMessage(error.getMessage())
                        .setPositiveButton(R.string.retry, (dialog, which) -> launch())
                        .setNegativeButton(R.string.exit, (dialog, which) -> finish())
                        .setCancelable(false).show();
                });
            }
        }, "Narcissu-launch").start();
    }

    private void removeLegacyCopy() throws Exception {
        // Only the old prototype's disposable game copies live here. Saves
        // remain under files/games and keep their original identity.
        File old = new File(getFilesDir(), "bundled");
        if (!old.exists()) return;
        File root = getFilesDir().getCanonicalFile();
        if (!old.getCanonicalPath().startsWith(root.getPath() + File.separator))
            throw new IOException("Invalid old resource directory");
        // walkFileTree does not follow symbolic links.
        Files.walkFileTree(old.toPath(), new SimpleFileVisitor<Path>() {
            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult postVisitDirectory(Path directory, IOException failure) throws IOException {
                if (failure != null) throw failure;
                Files.delete(directory);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    @Override protected void onDestroy() {
        destroyed = true;
        super.onDestroy();
    }
}
