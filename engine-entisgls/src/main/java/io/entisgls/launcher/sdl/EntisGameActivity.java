package io.entisgls.launcher.sdl;

import android.app.AlertDialog;
import android.content.Intent;
import android.hardware.input.InputManager;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import java.util.HashMap;
import java.util.HashSet;
import org.galplayer.controls.GameControls;
import org.galplayer.controls.GameKeyPad;
import android.content.pm.ActivityInfo;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.widget.Toast;
import java.io.File;
import java.io.IOException;
import org.libsdl.app.SDLActivity;

/** Private Shiori host. No separate launcher, resource import, or second SDL runtime. */
public final class EntisGameActivity extends SDLActivity {
    private DocumentTreeAccess documents;
    private FrameLayout layer;
    private GameControls controls;
    private GameKeyPad pad;
    private EntisMonitor monitor;
    private AlertDialog exitDialog;
    private boolean paused, exiting, statusHidden, rightDown;
    private float mouseX = -1, mouseY = -1;
    private final Handler taps = new Handler(Looper.getMainLooper());
    private final GameControls.SecondaryButton secondary = new GameControls.SecondaryButton();
    private final HashMap<Long, Integer> keys = new HashMap<>();
    private static final int PAD = Integer.MIN_VALUE, TAP = PAD + 1;
    private InputManager input;
    private final InputManager.InputDeviceListener listener = new InputManager.InputDeviceListener() {
        @Override public void onInputDeviceAdded(int device) {}
        @Override public void onInputDeviceChanged(int device) { releaseDevice(device); }
        @Override public void onInputDeviceRemoved(int device) { releaseDevice(device); }
    };

    static native long nativePresentedFrames();

    // Called from ConfigureAndroidGameFiles after SDL obtains the arguments.
    public DocumentTreeAccess getDocumentTreeAccess() { return documents; }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (mBrokenLibraries) return;
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        layer = new FrameLayout(this);
        layer.setMotionEventSplittingEnabled(true);
        addContentView(layer, new ViewGroup.LayoutParams(-1, -1));
        pad = new GameKeyPad(layer, (key, down, cancel, time) -> send(PAD, key, down),
                false, getIntent().getBooleanExtra("override_touch_keys", false), enabled -> {});
        pad.setActive(true);
        monitor = new EntisMonitor(layer, getIntent().getBooleanExtra("extra_hud_enabled", false));
        input = getSystemService(InputManager.class);
        // Register on the current main looper, independently of pending tap releases.
        if (input != null) input.registerInputDeviceListener(listener, null);
    }

    private boolean ready() {
        return !paused && !exiting && !isFinishing() && !mBrokenLibraries && mSurface != null
                && mSDLThread != null && mSDLThread.isAlive();
    }

    private void applyBars(boolean full) {
        mFullscreenModeActive = full;
        if (!full) getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        GameControls.applyBars(this, full, statusHidden);
    }

    @Override public void onBackPressed() {
        if (controls != null) { controls.back(); return; }
        if (layer == null || !ready() || exitDialog != null) return;
        // Keep a deliberately latched Ctrl. All pointer and physical keys end here.
        pad.releasePointers();
        releaseKeys(false);
        controls = new GameControls(layer, () -> {
            controls = null;
            if (mSurface != null) ((View)mSurface).requestFocus();
        });
        controls.input(this::tapRight, this::tapKey, pad);
        controls.display(monitor.isEnabled(), monitor::toggle, mFullscreenModeActive,
                () -> applyBars(!mFullscreenModeActive), statusHidden, () -> {
                    statusHidden = !statusHidden;
                    applyBars(mFullscreenModeActive);
                });
        controls.status("EntisGLS  ·  原游戏按键");
        controls.status("存档 · " + getIntent().getStringExtra("save_location"));
        controls.show(this::confirmExit);
    }

    private void confirmExit() {
        if (exitDialog != null || exiting) return;
        releaseKeys(true);
        exitDialog = new AlertDialog.Builder(this).setTitle("退出当前游戏？")
                .setMessage("退出后返回游戏库。").setNegativeButton("取消", null)
                .setPositiveButton("退出", (dialog, which) -> {
                    exiting = true;
                    if (mSDLThread != null && mSDLThread.isAlive()) nativeSendQuit();
                    else finish();
                }).create();
        exitDialog.setOnDismissListener(dialog -> exitDialog = null);
        exitDialog.show();
    }

    private boolean mouse(MotionEvent event) {
        if (layer == null) return false;
        if (controls == null && event.isFromSource(android.view.InputDevice.SOURCE_MOUSE)) {
            int[] position = new int[2];
            ((View)mSurface).getLocationOnScreen(position);
            mouseX = event.getRawX() - position[0];
            mouseY = event.getRawY() - position[1];
        }
        return secondary.handle(event, this::onBackPressed);
    }

    @Override public boolean dispatchGenericMotionEvent(MotionEvent event) {
        return mouse(event) || super.dispatchGenericMotionEvent(event);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        return mouse(event) || super.dispatchTouchEvent(event);
    }

    private void tapRight() {
        if (!ready() || rightDown) return;
        View surface = mSurface;
        if (mouseX < 0 || mouseX >= surface.getWidth() || mouseY < 0 || mouseY >= surface.getHeight()) {
            mouseX = surface.getWidth() / 2f;
            mouseY = surface.getHeight() / 2f;
        }
        // SDL's Android backend computes changed buttons from successive state masks.
        onNativeMouse(MotionEvent.BUTTON_SECONDARY, MotionEvent.ACTION_DOWN, mouseX, mouseY, false);
        rightDown = true;
        taps.postDelayed(this::releaseRight, 80);
    }

    private void releaseRight() {
        if (rightDown) onNativeMouse(0, MotionEvent.ACTION_UP, mouseX, mouseY, false);
        rightDown = false;
    }

    private void tapKey(int vk) {
        int code = switch (vk) {
            case 13 -> KeyEvent.KEYCODE_ENTER;
            case 27 -> KeyEvent.KEYCODE_ESCAPE;
            case 33 -> KeyEvent.KEYCODE_PAGE_UP;
            case 34 -> KeyEvent.KEYCODE_PAGE_DOWN;
            default -> KeyEvent.KEYCODE_UNKNOWN;
        };
        if (code != KeyEvent.KEYCODE_UNKNOWN && send(TAP, code, true))
            taps.postDelayed(() -> send(TAP, code, false), 80);
    }

    // SDL tracks keys per code. Only the last owner should send a release.
    private boolean send(int device, int code, boolean down) {
        long owner = ((long)device << 32) | (code & 0xffffffffL);
        if (down) {
            if (!ready() || controls != null || keys.containsKey(owner)) return false;
            if (!keys.containsValue(code)) onNativeKeyDown(code);
            keys.put(owner, code);
        } else if (keys.remove(owner) != null && !keys.containsValue(code)) {
            onNativeKeyUp(code);
        }
        return true;
    }

    private void releaseDevice(int device) {
        for (long owner : new HashSet<>(keys.keySet()))
            if ((int)(owner >> 32) == device) send(device, (int)owner, false);
    }

    private void releaseKeys(boolean all) {
        // Do not let a delayed UP from the previous panel release a newer press.
        taps.removeCallbacksAndMessages(null);
        if (all && pad != null) pad.releaseAll();
        for (long owner : new HashSet<>(keys.keySet())) {
            int device = (int)(owner >> 32);
            if (all || device != PAD) send(device, (int)owner, false);
        }
        releaseRight();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        if (layer == null) return super.dispatchKeyEvent(event);
        if (code == KeyEvent.KEYCODE_BACK || (controls != null && code == KeyEvent.KEYCODE_ESCAPE)) {
            if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) onBackPressed();
            return true;
        }
        if (controls != null) return controls.dispatchKeyEvent(event);
        // Capture every key the desktop engine maps so loss of focus or a
        // disconnected keyboard cannot leave a fast-forward or movement key down.
        if ((code >= KeyEvent.KEYCODE_A && code <= KeyEvent.KEYCODE_Z) ||
                (code >= KeyEvent.KEYCODE_0 && code <= KeyEvent.KEYCODE_9) ||
                (code >= KeyEvent.KEYCODE_F1 && code <= KeyEvent.KEYCODE_F12))
            return handleKey(event);
        switch (code) {
            case KeyEvent.KEYCODE_NUMPAD_ENTER: case KeyEvent.KEYCODE_TAB:
            case KeyEvent.KEYCODE_ALT_LEFT: case KeyEvent.KEYCODE_ALT_RIGHT:
            case KeyEvent.KEYCODE_MOVE_HOME: case KeyEvent.KEYCODE_MOVE_END:
            case KeyEvent.KEYCODE_INSERT: case KeyEvent.KEYCODE_FORWARD_DEL: case KeyEvent.KEYCODE_DEL:
            case KeyEvent.KEYCODE_CTRL_LEFT: case KeyEvent.KEYCODE_CTRL_RIGHT:
            case KeyEvent.KEYCODE_SHIFT_LEFT: case KeyEvent.KEYCODE_SHIFT_RIGHT:
            case KeyEvent.KEYCODE_DPAD_UP: case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_ENTER: case KeyEvent.KEYCODE_ESCAPE: case KeyEvent.KEYCODE_SPACE:
            case KeyEvent.KEYCODE_PAGE_UP: case KeyEvent.KEYCODE_PAGE_DOWN:
                return handleKey(event);
            default: return super.dispatchKeyEvent(event);
        }
    }

    private boolean handleKey(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_UP)
            send(event.getDeviceId(), event.getKeyCode(), false);
        else if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0 && !event.isCanceled())
            send(event.getDeviceId(), event.getKeyCode(), true);
        return true;
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        if (!focused) { secondary.reset(); releaseKeys(true); }
        super.onWindowFocusChanged(focused);
        if (focused && layer != null) applyBars(mFullscreenModeActive);
    }

    @Override protected void onPause() {
        paused = true;
        releaseKeys(true);
        secondary.reset();
        if (monitor != null) monitor.pause();
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        paused = false;
        if (monitor != null) monitor.resume();
    }

    @Override protected void onDestroy() {
        exiting = true;
        if (input != null) input.unregisterInputDeviceListener(listener);
        if (controls != null) controls.dismiss();
        if (exitDialog != null) exitDialog.dismiss();
        releaseKeys(true);
        if (monitor != null) monitor.close();
        super.onDestroy();
        // Like the other Shiori hosts, discard process-wide native state after
        // SDL has joined its game thread. This activity runs only in :gls.
        if (isFinishing() && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q
                && android.app.Application.getProcessName().equals(getPackageName() + ":gls"))
            android.os.Process.killProcess(android.os.Process.myPid());
    }

    @Override protected String[] getLibraries() {
        return new String[]{"c++_shared", "SDL3", "main"};
    }

    @Override public void setOrientationBis(int width, int height, boolean resizable, String hint) {
        if (width > 1 && height > 1 && "LandscapeLeft LandscapeRight".equals(hint))
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        else if (width > 1 && height > 1 && "Portrait PortraitUpsideDown".equals(hint))
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT);
        else super.setOrientationBis(width, height, resizable, hint);
    }

    @Override protected String[] getArguments() {
        Intent intent = getIntent();
        String id = intent.getStringExtra("game_id");
        if (id == null || !id.matches("[a-f0-9]{64}")) throw new IllegalStateException("游戏标识无效");
        boolean isolated = intent.getBooleanExtra("isolated", false);
        File local = new File(getFilesDir(), (isolated ? "gls-test/" : "gls/") + id);
        String base = local.getAbsolutePath();
        String path = intent.getStringExtra("game_path");
        if (path != null && !isolated) {
            return new String[]{"--game-dir", path, "--storage-dir", base, "--local-dir", base};
        }
        Uri tree = intent.getData();
        try {
            documents = DocumentTreeAccess.forLibrary(this, tree, intent.getStringExtra("game_root"));
        } catch (IOException error) {
            throw new IllegalStateException(error.getMessage(), error);
        }
        return new String[]{"--game-dir", "/__entis_saf__/" + id, "--storage-dir", base,
                "--local-dir", base, "--local-saves"};
    }

    @Override protected void main() {
        try { super.main(); }
        catch (IllegalStateException error) {
            Log.e("EntisGLS", "Cannot start game", error);
            runOnUiThread(() -> Toast.makeText(getApplicationContext(),
                "无法启动游戏：" + error.getMessage(), Toast.LENGTH_LONG).show());
        }
    }
}
