package org.majiro.player;

import android.content.SharedPreferences;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * In-game control rail; no system overlay permission or external window owner.
 *
 * The rail is opened by a secondary mouse button anywhere in the game, the
 * same gesture CatSystem2 uses, and by the Android back key. The old draggable
 * edge ball is gone: it covered game text, had to be re-found after every
 * rotation, and its tap target competed with the game's own left-click.
 */
final class GameSettingsOverlay {
    private final GameActivity activity;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final FrameLayout layer;
    private final SharedPreferences preferences;
    private final boolean narcissuPspShortcuts;
    private boolean closed;
    /** Rail container while it is on screen, null when hidden. */
    private FrameLayout railContainer;
    private View railPanel;
    private View railScrim;
    /** True while the rail is animating out, so a second dismiss is a no-op. */
    private boolean closing;
    private TextView status;
    private LinearLayout touchPanel;
    private GamePerformanceMonitor performanceMonitor;
    private boolean touchKeysEnabled;
    private final ArrayList<TouchKey> touchKeys=new ArrayList<>();
    private final Runnable update=new Runnable(){
        @Override public void run(){
            if(closed||railContainer==null||status==null)return;
            status.setText(modeLabel(GameBridge.translationMode())+"\n"+
                (GameBridge.isTextModeLocked()?"":TranslationService.call(activity,"status","")));
            status.postDelayed(this,1000);
        }
    };

    GameSettingsOverlay(GameActivity activity){
        this.activity=activity;
        narcissuPspShortcuts=GameBridge.supportsNarcissuPspShortcuts();
        preferences=activity.getSharedPreferences("game-overlay",0);
        Ui.Colors colors=Ui.colors(activity);
        layer=new FrameLayout(activity);
        layer.setClipChildren(false);layer.setMotionEventSplittingEnabled(true);
        activity.addContentView(layer,new ViewGroup.LayoutParams(-1,-1));
        layer.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if(r-l==or-ol&&b-t==ob-ot)return;
            fitTouchPanel();
        });
        setTouchKeysVisible(activity.getIntent().hasExtra("override_touch_keys")
            ?activity.getIntent().getBooleanExtra("override_touch_keys",false)
            :preferences.getBoolean("touch-keys",false));
        performanceMonitor=new GamePerformanceMonitor(activity,layer);
    }
    private final class TouchKey implements View.OnTouchListener,View.OnClickListener {
        final TextView view;
        final int key;
        int pointer=-1;
        long downTime;
        boolean touchClick;
        TouchKey(TextView view,int key){this.view=view;this.key=key;}
        void release(boolean cancelled){
            if(pointer<0)return;
            pointer=-1;view.setPressed(false);
            activity.sendTouchKey(key,false,cancelled,downTime);
        }
        @Override public boolean onTouch(View owner,MotionEvent event){
            switch(event.getActionMasked()){
                case MotionEvent.ACTION_DOWN:
                    if(closed||!touchKeysEnabled)return true;
                    release(true);
                    pointer=event.getPointerId(event.getActionIndex());
                    downTime=event.getDownTime();view.setPressed(true);
                    if(!activity.sendTouchKey(key,true,false,downTime)){
                        pointer=-1;view.setPressed(false);
                    }
                    return true;
                case MotionEvent.ACTION_MOVE:
                    int index=event.findPointerIndex(pointer);
                    if(pointer>=0&&(index<0||event.getX(index)<0||event.getY(index)<0||
                       event.getX(index)>=view.getWidth()||event.getY(index)>=view.getHeight()))release(true);
                    return true;
                case MotionEvent.ACTION_POINTER_UP:
                    if(event.getPointerId(event.getActionIndex())==pointer)release(false);
                    return true;
                case MotionEvent.ACTION_UP:
                    boolean clicked=pointer>=0;
                    release(false);
                    if(clicked){
                        touchClick=true;
                        try{view.performClick();}finally{touchClick=false;}
                    }
                    return true;
                case MotionEvent.ACTION_CANCEL:release(true);return true;
                default:return true;
            }
        }
        @Override public void onClick(View owner){
            if(touchClick||pointer>=0||closed||!touchKeysEnabled)return;
            long now=SystemClock.uptimeMillis();
            activity.sendTouchKey(key,true,false,now);
            activity.sendTouchKey(key,false,false,now);
        }
    }
    private void touchKey(LinearLayout parent,String label,String description,int key){
        Ui.Colors colors=Ui.colors(activity);
        TextView button=Ui.text(activity,label,14,colors.ink,true);
        button.setGravity(Gravity.CENTER);button.setMinHeight(Ui.dp(activity,48));
        button.setPadding(Ui.dp(activity,4),Ui.dp(activity,4),Ui.dp(activity,4),Ui.dp(activity,4));
        button.setBackground(Ui.ripple(activity,colors,colors.surface,10,true));
        button.setContentDescription(description);button.setFocusable(true);
        TouchKey control=new TouchKey(button,key);touchKeys.add(control);
        button.setOnTouchListener(control);button.setOnClickListener(control);
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(0,-2,1);
        params.setMargins(Ui.dp(activity,2),Ui.dp(activity,2),Ui.dp(activity,2),Ui.dp(activity,2));
        parent.addView(button,params);
    }
    private void createTouchPanel(){
        Ui.Colors colors=Ui.colors(activity);
        touchPanel=new LinearLayout(activity);touchPanel.setOrientation(LinearLayout.VERTICAL);
        touchPanel.setPadding(Ui.dp(activity,6),Ui.dp(activity,4),Ui.dp(activity,6),Ui.dp(activity,6));
        touchPanel.setBackground(Ui.outlined(activity,colors,colors.surface,14));
        touchPanel.setAlpha(.9f);touchPanel.setElevation(Ui.dp(activity,8));
        touchPanel.setClickable(true);touchPanel.setMotionEventSplittingEnabled(true);
        LinearLayout header=new LinearLayout(activity);header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=Ui.text(activity,"触屏按键",12,colors.muted,true);
        title.setPadding(Ui.dp(activity,6),0,0,0);header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        TextView hide=Ui.button(activity,"收起",colors,false);
        hide.setOnClickListener(v->setTouchKeysVisible(false));header.addView(hide);
        touchPanel.addView(header);
        LinearLayout top=new LinearLayout(activity),bottom=new LinearLayout(activity);
        LinearLayout psp=new LinearLayout(activity),pspSystem=new LinearLayout(activity);
        touchKey(top,"↑","方向键上",KeyEvent.KEYCODE_DPAD_UP);
        touchKey(top,"回车","回车键，确认",KeyEvent.KEYCODE_ENTER);
        touchKey(top,"空格","空格键",KeyEvent.KEYCODE_SPACE);
        touchKey(top,"Ctrl\n按住快进","按住 Ctrl 快进，松开停止",KeyEvent.KEYCODE_CTRL_LEFT);
        touchKey(bottom,"←","方向键左",KeyEvent.KEYCODE_DPAD_LEFT);
        touchKey(bottom,"↓","方向键下",KeyEvent.KEYCODE_DPAD_DOWN);
        touchKey(bottom,"→","方向键右",KeyEvent.KEYCODE_DPAD_RIGHT);
        touchKey(bottom,"Shift","Shift 键，按住生效",KeyEvent.KEYCODE_SHIFT_LEFT);
        touchKey(psp,"L","PSP L，按住可组合方向键",KeyEvent.KEYCODE_Q);
        touchKey(psp,"R","PSP R，按住可组合方向键",KeyEvent.KEYCODE_W);
        touchKey(psp,"△","PSP 三角",KeyEvent.KEYCODE_S);
        touchKey(psp,"□","PSP 方块",KeyEvent.KEYCODE_A);
        touchKey(pspSystem,"○","PSP 圆圈",KeyEvent.KEYCODE_Z);
        touchKey(pspSystem,"×","PSP 叉",KeyEvent.KEYCODE_X);
        touchKey(pspSystem,"START","PSP START",KeyEvent.KEYCODE_TAB);
        touchKey(pspSystem,"SELECT","PSP SELECT",KeyEvent.KEYCODE_DEL);
        touchPanel.addView(top);touchPanel.addView(bottom);
        touchPanel.addView(psp);touchPanel.addView(pspSystem);
        FrameLayout.LayoutParams params=new FrameLayout.LayoutParams(Ui.dp(activity,336),-2,Gravity.BOTTOM|Gravity.LEFT);
        params.setMargins(Ui.dp(activity,8),Ui.dp(activity,8),Ui.dp(activity,8),Ui.dp(activity,8));
        layer.addView(touchPanel,params);fitTouchPanel();
    }
    private void fitTouchPanel(){
        if(touchPanel==null||layer.getWidth()<=0)return;
        int width=Math.min(Ui.dp(activity,336),Math.max(1,layer.getWidth()-Ui.dp(activity,16)));
        ViewGroup.LayoutParams params=touchPanel.getLayoutParams();
        if(params.width!=width){params.width=width;touchPanel.setLayoutParams(params);}
    }
    private void setTouchKeysVisible(boolean visible){
        if(closed)return;
        touchKeysEnabled=visible;
        if(visible&&touchPanel==null)createTouchPanel();
        if(!visible)releaseTouchKeys();
        if(touchPanel!=null)touchPanel.setVisibility(visible?View.VISIBLE:View.GONE);
        if(!activity.getIntent().hasExtra("override_touch_keys")
                &&preferences.getBoolean("touch-keys",false)!=visible)
            preferences.edit().putBoolean("touch-keys",visible).apply();
    }
    void releaseTouchKeys(){
        for(TouchKey key:touchKeys)key.release(true);
    }
    private static String modeLabel(String mode){
        return mode.equals("online")?"在线翻译已开启":mode.equals("local")?"本地汉化":
            mode.equals("original")?"日语原文":"自动";
    }
    private void row(LinearLayout parent,String title,Runnable action){
        row(parent,title,action,false);
    }
    /**
     * Adds one drawer row.
     *
     * All rows share the geometry from {@link Ui#actionRow}, so the column
     * keeps a single rhythm; {@code emphasized} is reserved for the in-game
     * right-click entry, which is the action players reach for most often.
     */
    private void row(LinearLayout parent,String title,Runnable action,boolean emphasized){
        Ui.Colors colors=Ui.colors(activity);
        TextView button=Ui.actionRow(activity,title,colors,emphasized);
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);
        params.setMargins(0,Ui.dp(activity,8),0,0);parent.addView(button,params);
        button.setOnClickListener(v->action.run());
    }
    private void changed(){
        String requested=TranslationSettings.load(activity).mode;
        if(GameBridge.applyTextMode(requested)){
            Toast.makeText(activity,"翻译设置已应用，后续文本生效",Toast.LENGTH_SHORT).show();
        }else new android.app.AlertDialog.Builder(activity).setTitle("重新进入游戏后生效")
            .setMessage("本地汉化与原文使用不同的脚本和存档。设置已保存，返回游戏库后重新进入即可应用。")
            .setNegativeButton("继续当前游戏",null)
            .setPositiveButton("返回游戏库",(d,w)->activity.requestExit()).show();
        if(railContainer!=null&&status!=null){status.removeCallbacks(update);update.run();}
    }
    /**
     * Opens the rail.
     *
     * The rail is built inside the overlay layer instead of a Dialog so it can
     * slide in from the screen edge, and so a secondary-button press anywhere
     * in the game can open it without first handing focus to another window.
     * The dimmed backdrop behind the rail is the tap-outside-to-close target,
     * and the rail width is capped so a strip of it always stays visible.
     */
    void show(){
        if(closed||railContainer!=null||activity.isFinishing())return;
        activity.releaseGameKeys();
        Ui.Colors colors=Ui.colors(activity);
        FrameLayout container=new FrameLayout(activity);
        container.setFocusable(false);
        container.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);

        View scrim=new View(activity);
        scrim.setBackgroundColor(0x99000000);
        scrim.setOnClickListener(v->dismiss());
        container.addView(scrim,new FrameLayout.LayoutParams(-1,-1));

        ScrollView rail=new ScrollView(activity);
        rail.setFillViewport(true);
        rail.setClickable(true);
        if(android.os.Build.VERSION.SDK_INT>=28)rail.setAccessibilityPaneTitle("游戏设置");
        rail.setBackgroundColor(colors.surface);
        LinearLayout panel=new LinearLayout(activity);panel.setOrientation(LinearLayout.VERTICAL);
        int available=layer.getWidth()>0?layer.getWidth():activity.getResources().getDisplayMetrics().widthPixels;
        int railWidth=Ui.drawerWidth(activity,available);
        int side=Ui.panelPadding(activity,railWidth);
        panel.setPadding(side,Ui.dp(activity,22),side,Ui.dp(activity,26));
        rail.addView(panel);
        TextView title=Ui.text(activity,"游戏设置",23,colors.ink,true);Ui.heading(title);panel.addView(title);
        status=Ui.text(activity,"",14,colors.muted,false);
        status.setPadding(0,Ui.dp(activity,12),0,Ui.dp(activity,8));panel.addView(status);
        if(narcissuPspShortcuts){
            row(panel,"快进",()->{dismiss();GameBridge.requestPspSkip();});
            row(panel,"查看对话历史",()->{dismiss();GameBridge.requestPspBacklog();});
        }
        row(panel,touchKeysEnabled?"隐藏触屏按键":"显示触屏按键（方向／空格／Ctrl）",()->{
            dismiss();setTouchKeysVisible(!touchKeysEnabled);
        });
        row(panel,performanceMonitor.isEnabled()?"关闭性能监控":"显示性能监控",()->{
            dismiss();performanceMonitor.toggle();
        });
        if(!GameBridge.isTextModeLocked()){
        row(panel,"文本与翻译设置",()->TranslationSettingsDialog.show(activity,worker,this::changed));
        row(panel,"开启／关闭在线翻译",()->{
            TranslationSettings saved=TranslationSettings.load(activity);
            String next=GameBridge.translationMode().equals("online")?"original":"online";
            if(next.equals("online")&&(saved.url.isEmpty()||saved.model.isEmpty())){
                TranslationSettingsDialog.show(activity,worker,this::changed);return;
            }
            try{TranslationSettings.save(activity,next,saved.url,saved.key,saved.model,saved.context);changed();}
            catch(Exception error){Toast.makeText(activity,"未能保存翻译设置",Toast.LENGTH_LONG).show();}
        });
        }
        if(!narcissuPspShortcuts){
            row(panel,"游戏内保存",()->{dismiss();activity.openWindowMenu(3);});
            row(panel,"游戏内读取",()->{dismiss();activity.openWindowMenu(1);});
            row(panel,"游戏内设置",()->{dismiss();activity.openWindowMenu(99);});
        }
        row(panel,narcissuPspShortcuts?"返回／游戏菜单（右键）":"返回上一层（右键）",
            ()->{dismiss();activity.openOriginalMenu();},true);
        row(panel,"发送 Esc（部分游戏返回）",()->{dismiss();activity.sendGameKey(27);});
        row(panel,"确认当前选项（回车）",()->{dismiss();activity.sendGameKey(13);});
        if(!narcissuPspShortcuts){
            row(panel,"查看对话历史（PageUp）",()->{dismiss();activity.sendGameKey(33);});
            row(panel,"历史向后翻页（PageDown）",()->{dismiss();activity.sendGameKey(34);});
        }
        row(panel,"返回游戏",this::dismiss);
        row(panel,"退出到游戏库",()->{dismiss();activity.requestExit();});

        container.addView(rail,new FrameLayout.LayoutParams(railWidth,-1,Gravity.END));
        layer.addView(container,new FrameLayout.LayoutParams(-1,-1));
        railContainer=container;railPanel=rail;railScrim=scrim;closing=false;
        // Width is only known after the first layout pass, so start the slide
        // once the rail has been measured.
        rail.post(()->{if(railContainer==container)Ui.animateRailIn(rail,scrim,true);});
        update.run();
    }
    /**
     * Closes the rail.
     *
     * Returns true when a rail was open, so the back key can tell "close the
     * rail" apart from "go back in the game". A dismiss during the closing
     * animation is ignored rather than replayed.
     */
    boolean dismiss(){
        if(railContainer==null)return false;
        if(closing)return true;
        closing=true;
        if(status!=null)status.removeCallbacks(update);
        final FrameLayout container=railContainer;
        final View rail=railPanel,scrim=railScrim;
        Ui.animateRailOut(container,rail,scrim,true,()->{
            if(railContainer==container){
                railContainer=null;railPanel=null;railScrim=null;status=null;
            }
            closing=false;
        });
        return true;
    }
    boolean isShowing(){return railContainer!=null;}
    void pausePerformanceMonitor(){if(performanceMonitor!=null)performanceMonitor.pause();}
    void resumePerformanceMonitor(){if(performanceMonitor!=null)performanceMonitor.resume();}
    void close(){
        closed=true;releaseTouchKeys();worker.shutdownNow();
        if(railContainer!=null){
            if(railContainer.getParent()instanceof ViewGroup)
                ((ViewGroup)railContainer.getParent()).removeView(railContainer);
            railContainer=null;railPanel=null;railScrim=null;status=null;
        }
        if(performanceMonitor!=null){performanceMonitor.close();performanceMonitor=null;}
        if(layer.getParent()instanceof ViewGroup)((ViewGroup)layer.getParent()).removeView(layer);
    }
}
