package dev.cloudlisten.helper;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.app.KeyguardManager;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.Display;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

public final class ListenService extends AccessibilityService {
    private static ListenService connected;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private Engine engine=new Engine(8);
    private final InterruptGuard interruptGuard=new InterruptGuard();
    private long lastHeartbeat,lastAccessCheck,nullRootSince=-1;
    private int accessSetting=-1;
    private String lastCheckpoint="";
    private boolean unbinding;
    // Reduced-access compatibility build: no screenshot or multi-window capability.
    private WindowManager wm;
    private LinearLayout overlay;
    private TextView overlayStatus;
    private String status="等待启动";
    private int confirmed, minuteClaims, attempts, earnedMinutes;
    private int observedWindowId=-1;
    private String observedPackage="";
    private int stripDirection;
    private long lastNavigationGesture;
    private static final String[] TAB=Rules.TAB;

    static ListenService current() { return connected; }
    String status() {return status;}
    int confirmed() {return confirmed;}
    int minuteClaims() {return minuteClaims;}
    int earnedMinutes() {return earnedMinutes;}
    int attempts() {return attempts;}
    boolean running() {return engine.active();}
    private long now(){return SystemClock.elapsedRealtime();}

    @Override protected void onServiceConnected() {
        super.onServiceConnected();connected=this;wm=(WindowManager)getSystemService(WINDOW_SERVICE);
        unbinding=false;interruptGuard.reset();accessSetting=AccessDiagnostics.configured(this);
        lastAccessCheck=now();nullRootSince=-1;
        // Reconnection after a real service disconnect never restarts an ad.
        status="服务已连接，请手动开始任务";
        AccessDiagnostics.record(this,"onServiceConnected","",engine.state.name(),
            AccessDiagnostics.rounds(this),AccessDiagnostics.pieces(this),AccessDiagnostics.minutes(this),false);
    }
    @Override public boolean onUnbind(Intent intent){
        unbinding=true;stop("onUnbind：系统已断开无障碍服务，请重新检查授权");
        if(connected==this)connected=null;return super.onUnbind(intent);
    }
    @Override public void onInterrupt(){
        if(!engine.active())return;
        long t=now();engine.invalidateObservation(t);
        if(!interruptGuard.interrupt(t)){stop("onInterrupt：系统连续中断，已停止任务");return;}
        accessSetting=AccessDiagnostics.configured(this);lastAccessCheck=t;
        if(accessSetting==0){stop("onInterrupt：系统无障碍授权已关闭");return;}
        status="系统短暂中断，等待授权和窗口恢复";
        if(overlayStatus!=null)overlayStatus.setText(status);
        AccessDiagnostics.record(this,"onInterrupt：暂停观察",observedPackage,engine.state.name(),engine.rounds,engine.pieces,engine.earnedMinutes,true);
    }
    @Override public void onDestroy(){
        if(!unbinding&&engine.active())stop("onDestroy：服务进程被停止");
        else {handler.removeCallbacks(loop);hideOverlay();}
        if(connected==this)connected=null;super.onDestroy();
    }

    boolean startRun(int max,boolean useOcr,Engine.Mode mode){
        if(engine.active())return false;
        accessSetting=AccessDiagnostics.configured(this);lastAccessCheck=now();
        if(connected!=this||accessSetting==0){
            status="无障碍未授权或未连接，请手动恢复";
            AccessDiagnostics.record(this,status,observedPackage,engine.state.name(),engine.rounds,engine.pieces,engine.earnedMinutes,false);
            return false;
        }
        interruptGuard.reset();nullRootSince=-1;lastCheckpoint="";lastHeartbeat=0;
        engine=new Engine(max,mode);confirmed=minuteClaims=attempts=earnedMinutes=0;
        observedWindowId=-1;observedPackage="";stripDirection=0;lastNavigationGesture=0;
        engine.start(now());
        AccessDiagnostics.record(this,"手动开始任务","",engine.state.name(),0,0,0,true);
        showOverlay();updateStatus();
        if(!engine.active())return false;
        if(!launchMusic()){stop("找不到网易云音乐或无法启动，请确认已安装");return false;}
        handler.removeCallbacks(loop);handler.postDelayed(loop,700);return true;
    }
    void stop(String message){
        if(engine.active())engine.stop(now(),message);
        status=message;confirmed=engine.pieces;minuteClaims=engine.minuteClaims;earnedMinutes=engine.earnedMinutes;attempts=engine.rounds;
        interruptGuard.reset();handler.removeCallbacks(loop);hideOverlay();
        AccessDiagnostics.record(this,message,observedPackage,engine.state.name(),attempts,confirmed,earnedMinutes,false);
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent e){
        if(!engine.active()||e==null||interruptGuard.pending())return;
        if(e.getEventType()==AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED && e.getPackageName()!=null && Rules.MUSIC.contentEquals(e.getPackageName())){
            // Only exact NetEase reward phrases. Never retain or log notification content.
            for(CharSequence t:e.getText())if(t!=null)engine.toast(Rules.MUSIC,t.toString(),now());
        }
        // Our status overlay can emit frequent window/content events. Only the
        // active window identity observed in tick() invalidates screenshot matches.
    }
    private final Runnable loop=new Runnable(){@Override public void run(){
        if(!engine.active())return;
        try{tick();}catch(RuntimeException ex){stop("界面读取或系统操作失败："+ex.getClass().getSimpleName());}
        if(engine.active())handler.postDelayed(this,450);
    }};
    private void tick(){
        PowerManager pm=(PowerManager)getSystemService(POWER_SERVICE);
        KeyguardManager km=(KeyguardManager)getSystemService(KEYGUARD_SERVICE);
        if((pm!=null&&!pm.isInteractive())||(km!=null&&km.isKeyguardLocked())){stop("屏幕关闭或锁定，任务已停止");return;}
        long time=now();
        if(time-lastAccessCheck>=1500||interruptGuard.pending()){
            accessSetting=AccessDiagnostics.configured(this);lastAccessCheck=time;
        }
        if(connected!=this||accessSetting==0){stop("系统无障碍授权已关闭或服务已断开，请手动恢复");return;}
        AccessibilityNodeInfo root=taskRoot();
        String pkg=root==null||root.getPackageName()==null?"":root.getPackageName().toString();
        int windowId=root==null?-1:root.getWindowId();
        InterruptGuard.Decision health=interruptGuard.check(time,connected==this,accessSetting,
            pkg.isEmpty()||Rules.SELF.equals(pkg)||Rules.blockedPackage(pkg)?"":pkg+":"+windowId);
        if(health==InterruptGuard.Decision.STOP){release(root);stop("无障碍窗口未恢复或系统限制仍在，任务已停止");return;}
        if(health==InterruptGuard.Decision.WAIT){
            release(root);engine.invalidateObservation(time);return;
        }
        if(health==InterruptGuard.Decision.RECOVERED){
            engine.invalidateObservation(time);
            AccessDiagnostics.record(this,"短暂中断后已恢复授权与窗口",pkg,engine.state.name(),engine.rounds,engine.pieces,engine.earnedMinutes,true);
        }
        if(pkg.isEmpty()){
            engine.invalidateObservation(time);
            if(nullRootSince<0){
                nullRootSince=time;
                AccessDiagnostics.record(this,"前台窗口不可读",observedPackage,engine.state.name(),engine.rounds,engine.pieces,engine.earnedMinutes,true);
            }
            release(root);
            if(time-nullRootSince>=12000){stop("前台窗口持续不可读，可能受到系统保护");return;}
            status="前台窗口暂不可读，暂停操作和计时";
            if(overlayStatus!=null)overlayStatus.setText(status);
            return;
        }
        if(nullRootSince>=0){
            nullRootSince=-1;engine.invalidateObservation(time);
            AccessDiagnostics.record(this,"窗口重新可读",pkg,engine.state.name(),engine.rounds,engine.pieces,engine.earnedMinutes,true);
        }
        if(windowId!=observedWindowId||!pkg.equals(observedPackage)){
            observedWindowId=windowId;observedPackage=pkg;
        }
        if(!Rules.MUSIC.equals(pkg)){
            // Never inspect external app content or act on any OS permission dialog.
            // The OS can deny even the active-window root; no fallback is attempted.
            boolean systemDialog=Rules.blockedPackage(pkg);
            Engine.Screen screen=new Engine.Screen(pkg,"",false,false,false,false,false,false,false,systemDialog);
            Engine.Action action=engine.tick(screen,time);
            release(root);
            if(action==Engine.Action.RETURN_MUSIC&&!launchMusic())engine.actionFailed(action,time);
            updateStatus();return;
        }
        List<Label> labels=new ArrayList<>();
        if(root!=null){collectLimited(root,labels,850,180);}
        StringBuilder text=new StringBuilder();for(Label l:labels)text.append(l.text).append('\n');
        List<Label> screenLabels=new ArrayList<>(labels);
        android.util.DisplayMetrics metrics=screenMetrics();
        List<NavGeometry.Token> tokens=navTokens(screenLabels);
        NavGeometry.Row row=NavGeometry.top(tokens,metrics.widthPixels,metrics.heightPixels);
        List<Label> navTop=row==null?new ArrayList<>():selectLabels(screenLabels,row.targets);
        List<Label> navBottom=selectLabels(screenLabels,NavGeometry.home(tokens,metrics.widthPixels,metrics.heightPixels));
        Rect strip=row==null?null:new Rect(row.left,row.y-row.tolerance,row.right,row.y+row.tolerance);
        String joined=Rules.norm(text.toString());
        // In-app confirmations must be backed by an actual accessibility button;
        // OCR-only '允许' is never clicked as authorization.
        String treeText=joined(labels);
        boolean prompt=Rules.launchPrompt(pkg,treeText);
        boolean confirm=false;
        boolean permission=Rules.permissionPrompt(pkg,treeText)||prompt;
        boolean entry=find(screenLabels,Rules.ENTRY)!=null;
        boolean minuteEntry=find(screenLabels,Rules.MINUTE_ENTRY)!=null;
        int remaining=readTimer(labels);
        MinuteGeometry.Card minuteCard=Rules.minutePanel(joined)?MinuteGeometry.choose(tokens,metrics.widthPixels,metrics.heightPixels):new MinuteGeometry.Card(0,0,-1);
        int upgradeClose=Rules.minuteUpgradePopup(joined)?MinuteGeometry.upgradeClose(tokens,metrics.widthPixels,metrics.heightPixels):-1;
        boolean tab=find(navTop,TAB)!=null;
        Engine.Screen screen=new Engine.Screen(pkg,text.toString(),
            tab,entry,find(screenLabels,Rules.JUMP)!=null,find(screenLabels,Rules.CLOSE)!=null,
            find(navBottom,Rules.HOME)!=null,strip!=null,confirm,permission||(prompt&&!confirm),
            Rules.wrongDailyPage(joined),tab&&Rules.any(joined,"加载中","正在加载"),minuteEntry,remaining,minuteCard.amount,minuteCard.dwell,minuteCard.button>=0);
        Engine.Action action=engine.tick(screen,time);
        boolean ok=true;
        switch(action){
            case OPEN_HOME:ok=tapNavigation(find(navBottom,Rules.HOME),windowId);break;
            case REVEAL_TAB:ok=revealTabStrip(strip);break;
            case OPEN_TAB:ok=tapNavigation(find(navTop,TAB),windowId);break;
            case NAV_BACK:ok=stillMusic()&&performGlobalAction(GLOBAL_ACTION_BACK);break;
            case CONFIRM_LAUNCH:ok=false;break;
            case OPEN_AD:ok=click(root,screenLabels,Rules.ENTRY);break;
            case OPEN_MINUTES:ok=click(root,screenLabels,Rules.MINUTE_ENTRY);break;
            case OPEN_MINUTE_CARD:ok=minuteCard.button>=0&&Rules.minutePanel(joined)&&tapNavigation(screenLabels.get(minuteCard.button),windowId);break;
            case DISMISS_MINUTE_UPGRADE:
                // Prefer the close glyph beside the receipt title. The lower
                // ad overlay's separate close button must never be chosen.
                ok=Rules.minuteUpgradePopup(joined)&&stillMusic()&&(upgradeClose>=0?
                    tapNavigation(screenLabels.get(upgradeClose),windowId):performGlobalAction(GLOBAL_ACTION_BACK));break;
            case JUMP:ok=click(root,screenLabels,Rules.JUMP);break;
            case CLOSE_AD:ok=click(root,screenLabels,Rules.CLOSE);break;
            case BACK:ok=stillMusic()&&performGlobalAction(GLOBAL_ACTION_BACK);break;
            case RETURN_MUSIC:ok=launchMusic();break;
            default:break;
        }
        release(root);
        if(action!=Engine.Action.NONE && action!=Engine.Action.STOP){if(!ok)engine.actionFailed(action,time);}
        updateStatus();
    }
    private void updateStatus(){status=engine.message;confirmed=engine.pieces;minuteClaims=engine.minuteClaims;earnedMinutes=engine.earnedMinutes;attempts=engine.rounds;
        if(overlayStatus!=null)overlayStatus.setText("第 "+attempts+" 轮 · 拼图 "+confirmed+" · "+earnedMinutes+"分\n"+status);
        long t=now();String key=observedPackage+"|"+engine.state+"|"+attempts+"|"+confirmed+"|"+earnedMinutes;
        if(!key.equals(lastCheckpoint)){
            lastCheckpoint=key;lastHeartbeat=t;
            AccessDiagnostics.record(this,engine.active()?"任务状态变化":status,observedPackage,engine.state.name(),attempts,confirmed,earnedMinutes,engine.active());
        }else if(t-lastHeartbeat>=4000){
            lastHeartbeat=t;AccessDiagnostics.heartbeat(this,observedPackage,engine.state.name(),attempts,confirmed,earnedMinutes,engine.active());
        }
        if(!engine.active()) {hideOverlay();}
    }
    private int readTimer(List<Label> labels){
        // First try the ordered node text, then reconstruct the timer using
        // its heading and nearby number/unit labels. No fixed device pixels.
        int direct=Rules.remainingSeconds(joined(labels));
        if(direct>=0)return direct;
        Label heading=find(labels,new String[]{"免费听时长剩余"});
        if(heading==null)return -1;
        android.util.DisplayMetrics m=screenMetrics();
        List<Label> candidates=new ArrayList<>();
        for(Label l:labels){
            Rect b=l.bounds;String t=Rules.norm(l.text);
            if(b.centerY()<=heading.bounds.centerY()||b.centerY()-heading.bounds.centerY()>m.heightPixels*.11
                ||b.left<heading.bounds.left-m.widthPixels*.04||b.right>m.widthPixels*.72
                ||!t.matches("[0-9天小时分钟秒]+"))continue;
            candidates.add(l);
        }
        candidates.sort((x,y)->Integer.compare(x.bounds.left,y.bounds.left));
        StringBuilder timer=new StringBuilder("免费听时长剩余");
        Rect last=null;
        for(Label l:candidates){
            if(last!=null&&Rect.intersects(last,l.bounds))continue;
            timer.append(l.text);last=l.bounds;
        }
        return Rules.remainingSeconds(timer.toString());
    }
    private boolean launchMusic(){
        try{Intent i=getPackageManager().getLaunchIntentForPackage(Rules.MUSIC);if(i==null)return false;i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);startActivity(i);return true;}catch(RuntimeException e){return false;}
    }
    private boolean stillMusic(){AccessibilityNodeInfo n=getRootInActiveWindow();try{return n!=null&&Rules.MUSIC.contentEquals(n.getPackageName()==null?"":n.getPackageName());}finally{release(n);}}
    private static String joined(List<Label> labels){
        StringBuilder b=new StringBuilder();for(Label l:labels)b.append(l.text).append('\n');return Rules.norm(b.toString());
    }
    private AccessibilityNodeInfo taskRoot(){
        return getRootInActiveWindow();
    }
    private android.util.DisplayMetrics screenMetrics(){
        android.util.DisplayMetrics metrics=new android.util.DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(metrics);return metrics;
    }
    private static List<NavGeometry.Token> navTokens(List<Label> labels){
        List<NavGeometry.Token> out=new ArrayList<>();
        for(Label l:labels)out.add(new NavGeometry.Token(l.text,l.bounds.left,l.bounds.top,l.bounds.right,l.bounds.bottom));
        return out;
    }
    private static List<Label> selectLabels(List<Label> labels,List<Integer> indexes){
        List<Label> out=new ArrayList<>();for(int i:indexes)out.add(labels.get(i));return out;
    }
    // Navigation deliberately uses the verified label's own center. A clickable
    // ancestor may span a whole recommendation card or adjacent tab.
    private boolean tapNavigation(Label label,int expectedWindow){
        return tapPoint(label,Rules.MUSIC,expectedWindow,false);
    }
    private boolean tapPoint(Label label,String expectedPackage,int expectedWindow,boolean systemDialog){
        if(label==null||label.bounds.isEmpty())return false;
        AccessibilityNodeInfo fresh=systemDialog?taskRoot():getRootInActiveWindow();
        try{if(fresh==null||fresh.getWindowId()!=expectedWindow||!expectedPackage.contentEquals(fresh.getPackageName()==null?"":fresh.getPackageName()))return false;}
        finally{release(fresh);}
        android.util.DisplayMetrics m=screenMetrics();int x=label.bounds.centerX(),y=label.bounds.centerY();
        if(x<0||x>=m.widthPixels||y<0||y>=m.heightPixels)return false;
        if(overlay!=null){int[] xy=new int[2];overlay.getLocationOnScreen(xy);
            if(new Rect(xy[0],xy[1],xy[0]+overlay.getWidth(),xy[1]+overlay.getHeight()).contains(x,y))return false;}
        Path path=new Path();path.moveTo(x,y);
        return dispatchGesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(path,0,65)).build(),
            new GestureResultCallback(){@Override public void onCancelled(GestureDescription gesture){}},handler);
    }
    private boolean revealTabStrip(Rect row){
        if(row==null||!stillMusic()||now()-lastNavigationGesture<1700)return false;
        android.util.DisplayMetrics m=screenMetrics();
        float y=row.centerY(),left=Math.max(dp(20),row.left),right=Math.min(m.widthPixels-dp(20),row.right);
        if(right-left<m.widthPixels*.15f||y<=0||y>m.heightPixels*.145f)return false;
        // The recording confirms the free-listening tab is to the right.
        // Never swipe cards or blindly reverse direction.
        Path path=new Path();path.moveTo(right,y);path.lineTo(left,y);
        lastNavigationGesture=now();
        return dispatchGesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(path,0,330)).build(),
                new GestureResultCallback(){@Override public void onCancelled(GestureDescription gesture){}},handler);
    }
    private static final class Label{
        final String text;final Rect bounds;final boolean fromOcr;
        Label(String text,Rect bounds,boolean fromOcr){this.text=text;this.bounds=new Rect(bounds);this.fromOcr=fromOcr;}
    }
    private static void release(AccessibilityNodeInfo n){if(n!=null&&Build.VERSION.SDK_INT<33)n.recycle();}
    private static void collect(AccessibilityNodeInfo n,List<Label> out,int[] visited,int depth){
        collectBudget(n,out,visited,depth,550,SystemClock.uptimeMillis()+150);
    }
    private static void collectLimited(AccessibilityNodeInfo n,List<Label> out,int maxNodes,long millis){
        collectBudget(n,out,new int[]{0},0,maxNodes,SystemClock.uptimeMillis()+millis);
    }
    private static void collectBudget(AccessibilityNodeInfo n,List<Label> out,int[] visited,int depth,int maxNodes,long deadline){
        if(n==null||depth>32||visited[0]++>=maxNodes||SystemClock.uptimeMillis()>=deadline)return;
        if(n.isVisibleToUser()){
            Rect r=new Rect();n.getBoundsInScreen(r);
            CharSequence t=n.getText(),d=n.getContentDescription();
            if(t!=null&&t.length()>0)out.add(new Label(t.toString(),r,false));
            if(d!=null&&d.length()>0)out.add(new Label(d.toString(),r,false));
        }
        int count=n.getChildCount();
        for(int i=0;i<count&&visited[0]<maxNodes&&SystemClock.uptimeMillis()<deadline;i++){
            AccessibilityNodeInfo child=n.getChild(i);
            try{collectBudget(child,out,visited,depth+1,maxNodes,deadline);}finally{release(child);}
        }
    }
    private static Label find(List<Label> labels,String[] choices){
        // Prefer explicit text over OCR; multiple different targets are treated as ambiguous.
        Label result=null;
        for(String choice:choices){
            result=null;
            for(Label l:labels){
                if(!Rules.exact(l.text,new String[]{choice})||l.bounds.isEmpty())continue;
                if(result!=null&&result.fromOcr==l.fromOcr&&!Rect.intersects(result.bounds,l.bounds))return null;
                if(result==null||(!l.fromOcr&&result.fromOcr))result=l;
            }
            if(result!=null)return result;
        }
        return null;
    }
    private boolean click(AccessibilityNodeInfo root,List<Label> labels,String[] choices){
        if(root==null||!stillMusic())return false;
        Label l=find(labels,choices);if(l==null)return false;
        // First use the accessibility action for the exact identified label and a bounded ancestor.
        if(!l.fromOcr&&clickNode(root,l,new int[]{0},0))return true;
        // Screen coordinates are derived from the current matched text, not device-specific presets.
        if(!stillMusic()||l.bounds.isEmpty()||l.bounds.centerX()<0||l.bounds.centerY()<0)return false;
        android.util.DisplayMetrics metrics=screenMetrics();
        if(l.bounds.centerX()>=metrics.widthPixels||l.bounds.centerY()>=metrics.heightPixels)return false;
        // Do not tap through the stop overlay.
        if(overlay!=null){
            int[] xy=new int[2];overlay.getLocationOnScreen(xy);
            Rect controls=new Rect(xy[0],xy[1],xy[0]+overlay.getWidth(),xy[1]+overlay.getHeight());
            if(controls.contains(l.bounds.centerX(),l.bounds.centerY()))return false;
        }
        Path path=new Path();path.moveTo(l.bounds.centerX(),l.bounds.centerY());
        return dispatchGesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(path,0,70)).build(),new GestureResultCallback(){@Override public void onCancelled(GestureDescription gesture){if(engine.active())stop("点击手势被系统取消，已暂停");}},handler);
    }
    private static boolean clickNode(AccessibilityNodeInfo n,Label label,int[] visited,int depth){
        if(n==null||depth>40||visited[0]++>1800)return false;
        Rect r=new Rect();n.getBoundsInScreen(r);
        String t=n.getText()==null?"":n.getText().toString();String d=n.getContentDescription()==null?"":n.getContentDescription().toString();
        if(n.isVisibleToUser()&&n.isEnabled()&&r.equals(label.bounds)&&(Rules.norm(t).equals(Rules.norm(label.text))||Rules.norm(d).equals(Rules.norm(label.text)))){
            if(n.isClickable()&&n.performAction(AccessibilityNodeInfo.ACTION_CLICK))return true;
            AccessibilityNodeInfo parent=n.getParent();
            for(int i=0;parent!=null&&i<3;i++){
                AccessibilityNodeInfo next=null;
                try{Rect p=new Rect();parent.getBoundsInScreen(p);
                    long maxArea=Math.max(1L,(long)r.width()*r.height())*12L;
                    if((long)p.width()*p.height()>maxArea)return false;
                    if(parent.isVisibleToUser()&&parent.isEnabled()&&parent.isClickable()&&parent.performAction(AccessibilityNodeInfo.ACTION_CLICK))return true;
                    next=parent.getParent();
                }finally{release(parent);}parent=next;
            }
            release(parent);return false;
        }
        for(int i=0;i<n.getChildCount()&&visited[0]<=1800;i++){AccessibilityNodeInfo child=n.getChild(i);try{if(clickNode(child,label,visited,depth+1))return true;}finally{release(child);}}
        return false;
    }
    private int dp(float x){return (int)(x*getResources().getDisplayMetrics().density+.5f);}
    private void showOverlay(){
        if(wm==null||overlay!=null)return;
        overlay=new LinearLayout(this);overlay.setOrientation(LinearLayout.HORIZONTAL);overlay.setGravity(Gravity.CENTER_VERTICAL);overlay.setPadding(dp(9),dp(4),dp(4),dp(4));
        GradientDrawable bg=new GradientDrawable();bg.setColor(0xEE222222);bg.setCornerRadius(dp(16));overlay.setBackground(bg);
        overlayStatus=new TextView(this);overlayStatus.setTextColor(Color.WHITE);overlayStatus.setTextSize(11);overlayStatus.setMaxWidth(dp(175));overlayStatus.setMaxLines(3);overlay.addView(overlayStatus,new LinearLayout.LayoutParams(dp(138),-2));
        Button stop=new Button(this);stop.setText("停止");stop.setTextSize(12);stop.setTextColor(Color.WHITE);stop.setAllCaps(false);GradientDrawable red=new GradientDrawable();red.setColor(0xFFC12D3E);red.setCornerRadius(dp(12));stop.setBackground(red);stop.setOnClickListener(v->stop("已手动停止"));overlay.addView(stop,new LinearLayout.LayoutParams(dp(52),dp(38)));
        WindowManager.LayoutParams p=new WindowManager.LayoutParams(-2,-2,WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,PixelFormat.TRANSLUCENT);p.gravity=Gravity.START|Gravity.CENTER_VERTICAL;p.x=dp(4);p.y=dp(95);
        overlayStatus.setOnTouchListener(new android.view.View.OnTouchListener(){float startX,startY;int oldX,oldY; public boolean onTouch(android.view.View v,android.view.MotionEvent e){switch(e.getActionMasked()){case android.view.MotionEvent.ACTION_DOWN:startX=e.getRawX();startY=e.getRawY();oldX=p.x;oldY=p.y;return true;case android.view.MotionEvent.ACTION_MOVE:p.x=Math.max(0,oldX+(int)(e.getRawX()-startX));p.y=oldY+(int)(e.getRawY()-startY);try{wm.updateViewLayout(overlay,p);}catch(RuntimeException ignored){}return true;case android.view.MotionEvent.ACTION_UP:case android.view.MotionEvent.ACTION_CANCEL:return true;default:return false;}}});
        try{wm.addView(overlay,p);}catch(RuntimeException e){overlay=null;overlayStatus=null;engine.stop(now(),"无法显示停止控制，任务未启动");}
    }
    private void hideOverlay(){if(overlay!=null){try{wm.removeView(overlay);}catch(RuntimeException ignored){}overlay=null;overlayStatus=null;}}
}
