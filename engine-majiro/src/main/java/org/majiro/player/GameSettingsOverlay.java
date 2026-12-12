package org.majiro.player;

import android.content.SharedPreferences;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.Toast;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.galplayer.controls.GameControls;
import org.galplayer.controls.GameKeyPad;

final class GameSettingsOverlay {
    private final GameActivity activity;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final FrameLayout layer;
    private final GamePerformanceMonitor performanceMonitor;
    private final GameKeyPad pad;
    private final boolean narcissuPspShortcuts;
    private GameControls controls;
    private boolean statusHidden;
    private boolean closed;

    GameSettingsOverlay(GameActivity activity) {
        this.activity = activity;
        layer = new FrameLayout(activity);
        layer.setMotionEventSplittingEnabled(true);
        activity.addContentView(layer, new ViewGroup.LayoutParams(-1, -1));
        narcissuPspShortcuts = GameBridge.supportsNarcissuPspShortcuts();
        SharedPreferences preferences = activity.getSharedPreferences("game-overlay", 0);
        boolean override = activity.getIntent().hasExtra("override_touch_keys");
        boolean visible = override ? activity.getIntent().getBooleanExtra("override_touch_keys", false)
                : preferences.getBoolean("touch-keys", false);
        pad = new GameKeyPad(layer, activity::sendTouchKey, narcissuPspShortcuts, visible, enabled -> {
            if (!override) preferences.edit().putBoolean("touch-keys", enabled).apply();
        });
        pad.setActive(true);
        performanceMonitor = new GamePerformanceMonitor(activity, layer);
    }

    void restoreBars() {
        if (!closed) activity.applyBars(activity.isFullscreen(), statusHidden);
    }

    void back() {
        if (closed || activity.isFinishing()) return;
        if (controls != null) {
            controls.back();
            return;
        }
        pad.releasePointers();
        activity.releaseKeyboardKeys();
        controls = new GameControls(layer, () -> controls = null);
        controls.input(activity::openOriginalMenu, activity::sendGameKey, pad);
        controls.display(performanceMonitor.isEnabled(), performanceMonitor::toggle,
                activity.isFullscreen(), () -> activity.applyBars(!activity.isFullscreen(), statusHidden),
                statusHidden, () -> {
                    statusHidden = !statusHidden;
                    restoreBars();
                });
        String mode = switch (GameBridge.translationMode()) {
            case "online" -> "在线翻译  " + TranslationService.call(activity, "status", "");
            case "local" -> "本地汉化";
            case "original" -> "日语原文";
            default -> "自动";
        };
        controls.status("Majiro  ·  " + mode);
        if (activity.getIntent().hasExtra("save_location")) controls.status("存档 · " + activity.getIntent().getStringExtra("save_location"));
        if (activity.getIntent().hasExtra("save_location")) {
            controls.status("存档 · " + activity.getIntent().getStringExtra("save_location"));
        }
        if (GameBridge.pcSaves != null) controls.extra("读取 PC 原版存档", this::showPcSlots);
        if (narcissuPspShortcuts) {
            controls.extra("快进", GameBridge::requestPspSkip);
            controls.extra("查看对话历史", GameBridge::requestPspBacklog);
        } else {
            controls.extra("游戏内保存", () -> activity.openWindowMenu(3));
            controls.extra("游戏内读取", () -> activity.openWindowMenu(1));
            controls.extra("游戏内设置", () -> activity.openWindowMenu(99));
        }
        if (!GameBridge.isTextModeLocked()) {
            controls.extra("文本与翻译设置", () -> TranslationSettingsDialog.show(activity, worker, this::changed));
            controls.extra(GameBridge.translationMode().equals("online") ? "关闭在线翻译" : "开启在线翻译",
                    this::toggleTranslation);
        }
        controls.show(activity::requestExit);
    }

    private void showPcSlots() {
        PcSaveDirectory directory = GameBridge.pcSaves;
        if (directory == null) return;
        worker.execute(() -> {
            String[] slots = directory.slots();
            activity.runOnUiThread(() -> {
                if (closed || activity.isFinishing() || GameBridge.pcSaves != directory) return;
                String[] labels = new String[slots.length + 1];
                labels[0] = "刷新系统进度（CG 与已读）";
                System.arraycopy(slots, 0, labels, 1, slots.length);
                new android.app.AlertDialog.Builder(activity)
                        .setTitle("PC 原版存档")
                        .setItems(labels, (dialog, choice) -> {
                            if (choice == 0) {
                                activity.openWindowMenu(PcSaveDirectory.PROGRESS);
                                return;
                            }
                            String name = slots[choice - 1];
                            int slot = Integer.parseInt(name.substring(7, 11));
                            new android.app.AlertDialog.Builder(activity)
                                    .setTitle("读取 " + name + "？")
                                    .setMessage("请确认 PC 与当前游戏使用相同版本的脚本和补丁。读取后将替换当前未保存的剧情进度。")
                                    .setPositiveButton("版本一致，读取", (d, which) ->
                                            activity.openWindowMenu(PcSaveDirectory.STORY + slot))
                                    .setNegativeButton("取消", null).show();
                        })
                        .setNegativeButton("关闭", null).show();
            });
        });
    }

    private void toggleTranslation() {
        TranslationSettings saved = TranslationSettings.load(activity);
        String next = GameBridge.translationMode().equals("online") ? "original" : "online";
        if (next.equals("online") && (saved.url.isEmpty() || saved.model.isEmpty())) {
            TranslationSettingsDialog.show(activity, worker, this::changed);
            return;
        }
        try {
            TranslationSettings.save(activity, next, saved.url, saved.key, saved.model, saved.context);
            changed();
        } catch (Exception error) {
            Toast.makeText(activity, "未能保存翻译设置", Toast.LENGTH_LONG).show();
        }
    }

    private void changed(){
        String requested=TranslationSettings.load(activity).mode;
        if(GameBridge.applyTextMode(requested)){
            Toast.makeText(activity,"翻译设置已应用，后续文本生效",Toast.LENGTH_SHORT).show();
        }else new android.app.AlertDialog.Builder(activity).setTitle("重新进入游戏后生效")
            .setMessage("本地汉化与原文使用不同的脚本和存档。请返回游戏库，在单游戏设置中选择所需语种后重新进入。")
            .setNegativeButton("继续当前游戏",null)
            .setPositiveButton("返回游戏库",(d,w)->activity.requestExit()).show();
    }

    boolean isShowing() { return controls != null; }
    void dismiss() { if (controls != null) controls.dismiss(); }
    void releaseTouchKeys() { pad.releaseAll(); }
    void pausePerformanceMonitor() { performanceMonitor.pause(); }
    void resumePerformanceMonitor() { performanceMonitor.resume(); }

    void close() {
        closed = true;
        dismiss();
        pad.setActive(false);
        worker.shutdownNow();
        performanceMonitor.close();
        if (layer.getParent() instanceof ViewGroup parent) parent.removeView(layer);
    }
}
