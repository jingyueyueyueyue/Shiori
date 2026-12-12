package org.majiro.player;

import android.app.Activity;
import android.content.SharedPreferences;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.widget.FrameLayout;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.json.JSONObject;
import org.galplayer.performance.FrameRateSampler;
import org.galplayer.performance.PerformanceOverlay;
import org.galplayer.performance.SystemPerformanceSampler;
import org.galplayer.performance.SystemPerformanceSnapshot;

final class GamePerformanceMonitor {
    private static final String EXTRA_HUD_ENABLED="extra_hud_enabled";
    private final Activity activity;
    private final FrameLayout root;
    private final SharedPreferences preferences;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final HandlerThread samplingThread=new HandlerThread("Majiro performance");
    private final Handler sampling;
    private final FrameRateSampler frameRate=new FrameRateSampler(2_000_000_000L);
    private PerformanceOverlay view;
    private JSONObject previous;
    private SystemPerformanceSampler sampler;
    private volatile boolean samplingActive;
    private volatile long samplingGeneration;
    private boolean enabled,resumed=true,closed;

    GamePerformanceMonitor(Activity activity,FrameLayout root){
        this.activity=activity;this.root=root;
        preferences=activity.getSharedPreferences("performance_overlay",Activity.MODE_PRIVATE);
        enabled=activity.getIntent().hasExtra(EXTRA_HUD_ENABLED)
            ?activity.getIntent().getBooleanExtra(EXTRA_HUD_ENABLED,false)
            :preferences.getBoolean("enabled",false);
        samplingThread.start();sampling=new Handler(samplingThread.getLooper());
        if(enabled)show();
    }

    boolean isEnabled(){return enabled;}
    void toggle(){setEnabled(!enabled);}
    private void setEnabled(boolean value){
        if(closed||enabled==value)return;
        enabled=value;preferences.edit().putBoolean("enabled",value).apply();
        if(value)show();else hide();
    }
    private void show(){
        if(closed)return;
        if(view==null)view=new PerformanceOverlay(root);
        if(resumed)startSampling();
    }
    private void hide(){
        stopSampling();
        if(view!=null){root.removeView(view);view=null;}
    }
    void pause(){
        resumed=false;stopSampling();
    }
    void resume(){
        if(closed)return;
        resumed=true;
        if(enabled)startSampling();
    }
    void close(){
        if(closed)return;
        closed=true;hide();samplingThread.quitSafely();
    }

    private void startSampling(){
        if(closed||!resumed||!enabled||samplingActive)return;
        samplingActive=true;
        final long generation=++samplingGeneration;
        sampling.removeCallbacksAndMessages(null);
        sampling.post(()->{
            if(!isSampling(generation))return;
            sampler=new SystemPerformanceSampler(activity.getApplicationContext());
            previous=null;
            frameRate.reset();sample(generation);
        });
    }
    private void stopSampling(){
        samplingActive=false;++samplingGeneration;
        sampling.removeCallbacksAndMessages(null);
    }
    private boolean isSampling(long generation){
        return !closed&&resumed&&enabled&&samplingActive&&samplingGeneration==generation;
    }
    private void sample(long generation){
        if(!isSampling(generation))return;
        SystemPerformanceSnapshot metrics=sampler.sample();
        JSONObject counters=readCounters();
        Long presented=counters!=null&&counters.has("presented")?counters.optLong("presented"):null;
        Float fps=frameRate.sample(System.nanoTime(),presented);
        String details=engineDetails(counters,previous);
        previous=counters;
        ui.post(()->{if(isSampling(generation)&&view!=null)view.update(metrics,fps,"提交 FPS",details);});
        sampling.postDelayed(()->sample(generation),1000);
    }

    private JSONObject readCounters(){
        String name=switch(activity.getPackageName()){
            case "org.majiro.player"->"majiro-debug";
            case "org.majiro.player.recovery"->"majiro-debug-recovery";
            default->"majiro-debug-"+activity.getPackageName();
        };
        try(LocalSocket socket=new LocalSocket()){
            socket.connect(new LocalSocketAddress(name,LocalSocketAddress.Namespace.ABSTRACT));
            socket.setSoTimeout(750);
            OutputStream output=socket.getOutputStream();
            output.write("RENDER_COUNTERS\n".getBytes(StandardCharsets.US_ASCII));output.flush();
            InputStream input=socket.getInputStream();
            ByteArrayOutputStream response=new ByteArrayOutputStream();
            byte[] buffer=new byte[4096];
            while(response.size()<=65536){
                int count=input.read(buffer);
                if(count<0)return null;
                for(int index=0;index<count;++index){
                    if(buffer[index]=='\n'){
                        response.write(buffer,0,index);
                        JSONObject stats=new JSONObject(new String(response.toByteArray(),StandardCharsets.UTF_8));
                        return stats;
                    }
                }
                response.write(buffer,0,count);
            }
            return null;
        }catch(Exception unavailable){return null;}
    }

    private static String engineDetails(JSONObject now, JSONObject before) {
        if (now == null) return "Majiro  暂无引擎计数";
        StringBuilder text = new StringBuilder("Majiro  ");
        text.append(now.optString("render_backend", "—").toUpperCase(Locale.ROOT));
        if (now.has("image_cache_bytes")) {
            text.append(String.format(Locale.ROOT, "  图像缓存 %.1f MiB", now.optLong("image_cache_bytes") / 1048576.0));
        }
        if (before != null) {
            appendTiming(text, "逻辑", "host_ticks", "tick_wall_us", now, before);
            appendTiming(text, "交换", "gles_swaps", "egl_swap_us", now, before);
        }
        return text.toString();
    }

    private static void appendTiming(StringBuilder text, String label, String count, String time,
                                     JSONObject now, JSONObject before) {
        if (!now.has(count) || !before.has(count) || !now.has(time) || !before.has(time)) return;
        long events = now.optLong(count) - before.optLong(count);
        long micros = now.optLong(time) - before.optLong(time);
        if (events > 0 && micros >= 0) {
            text.append(String.format(Locale.ROOT, "  %s均值 %.2f ms", label, micros / (1000.0 * events)));
        }
    }
}
