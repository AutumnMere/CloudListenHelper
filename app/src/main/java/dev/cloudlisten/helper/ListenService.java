package dev.cloudlisten.helper;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.app.KeyguardManager;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.hardware.HardwareBuffer;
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
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;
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
    private boolean unbinding,avoidJD,overlayUnavailable;
    private TextRecognizer recognizer;
    private OcrFrame ocr, previousOcr;
    private boolean ocrBusy, allowOcr;
    private long lastCapture, generation;
    private WindowManager wm;
    private LinearLayout overlay;
    private TextView overlayStatus;
    private String status="等待启动";
    private int confirmed, minuteClaims, attempts, earnedMinutes;
    private int observedWindowId=-1;
    private String observedPackage="";
    private final NavigationProbe navigation=new NavigationProbe();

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
        unbinding=true;
        if(engine.active())disconnect("onUnbind · 服务解绑，请检查无障碍开关");
        else{
            handler.removeCallbacks(loop);generation++;hideOverlay();
            AccessDiagnostics.record(this,"onUnbind · 服务解绑，当前没有运行中的任务","",engine.state.name(),
                    AccessDiagnostics.rounds(this),AccessDiagnostics.pieces(this),AccessDiagnostics.minutes(this),false);
        }
        if(connected==this)connected=null;return super.onUnbind(intent);
    }
    @Override public void onInterrupt(){
        if(!engine.active())return;
        long t=now();generation++;ocr=null;previousOcr=null;engine.invalidateObservation(t);
        if(!interruptGuard.interrupt(t)){disconnect("onInterrupt · 系统连续中断，已暂停任务");return;}
        accessSetting=AccessDiagnostics.configured(this);lastAccessCheck=t;
        if(accessSetting==0){disconnect("onInterrupt · 无障碍授权已关闭");return;}
        status="系统短暂中断，等待授权和窗口恢复";
        hideOverlay();
        AccessDiagnostics.record(this,"onInterrupt：暂停观察",observedPackage,engine.state.name(),engine.rounds,engine.pieces,engine.earnedMinutes,true);
    }
    @Override public void onDestroy(){
        if(!unbinding&&engine.active())disconnect("onDestroy：服务进程被停止");
        else {handler.removeCallbacks(loop);generation++;hideOverlay();}
        if(recognizer!=null){recognizer.close();recognizer=null;}
        if(connected==this)connected=null;super.onDestroy();
    }

    boolean startRun(int max,boolean useOcr,Engine.Mode mode,boolean avoid,Progress resume){
        if(resume!=null){
            if(!resume.validAt(now())){status="上次进度已过期";return false;}
            max=resume.max;mode=resume.mode;
        }
        if(engine.active())return false;
        accessSetting=AccessDiagnostics.configured(this);lastAccessCheck=now();
        if(connected!=this||unbinding||accessSetting!=1){
            status="无障碍未授权或未连接，请手动恢复";
            AccessDiagnostics.record(this,status,observedPackage,engine.state.name(),engine.rounds,engine.pieces,engine.earnedMinutes,false);
            return false;
        }
        interruptGuard.reset();nullRootSince=-1;lastCheckpoint="";lastHeartbeat=0;
        allowOcr=useOcr && Build.VERSION.SDK_INT>=30;
        if(allowOcr && recognizer==null){try{recognizer=TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build());}catch(RuntimeException e){allowOcr=false;}}
        avoidJD=avoid;overlayUnavailable=false;
        engine=new Engine(max,mode,avoidJD);generation++;ocr=null;previousOcr=null;confirmed=minuteClaims=attempts=earnedMinutes=0;
        observedWindowId=-1;observedPackage="";
        long t=now();
        if(resume==null){
            AccessDiagnostics.clearProgress(this);engine.start(t);
        }else{
            if(!resume.validAt(t)){status="上次进度已过期";return false;}
            engine.resume(resume,t);
        }
        AccessDiagnostics.record(this,resume==null?"手动开始任务":"手动继续，重新核对网易云","",engine.state.name(),
                engine.rounds,engine.pieces,engine.earnedMinutes,true);
        updateStatus();
        if(!engine.active())return false;
        if(!launchMusic()){
            if(resume==null)stop("找不到网易云音乐或无法启动，请确认已安装");
            else disconnect("暂时无法启动网易云音乐，进度已保留");
            return false;
        }
        handler.removeCallbacks(loop);handler.postDelayed(loop,700);return true;
    }
    private void disconnect(String message){
        if(engine.active())AccessDiagnostics.saveProgress(this,engine.progress());
        finishRun(message+" · 中断前 "+engine.state.name());
    }
    void stop(String message){
        AccessDiagnostics.clearProgress(this);finishRun(message);
    }
    private void finishRun(String message){
        if(engine.active())engine.stop(now(),message);
        status=message;confirmed=engine.pieces;minuteClaims=engine.minuteClaims;earnedMinutes=engine.earnedMinutes;attempts=engine.rounds;
        generation++;ocr=null;previousOcr=null;interruptGuard.reset();handler.removeCallbacks(loop);hideOverlay();
        AccessDiagnostics.record(this,message,observedPackage,engine.state.name(),attempts,confirmed,earnedMinutes,false);
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent e){
        if(!engine.active()||e==null||!authorized())return;
        if(e.getEventType()==AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED && e.getPackageName()!=null && Rules.MUSIC.contentEquals(e.getPackageName())){
            // Only exact NetEase reward phrases. Never retain or log notification content.
            int previous=engine.pieces;
            // Exclude ordinary status-bar notifications (for example chat messages).
            if(e.getParcelableData() instanceof android.app.Notification)return;
            for(CharSequence t:e.getText())if(t!=null&&t.length()<=160)engine.toast(Rules.MUSIC,t.toString(),now());
            if(previous!=engine.pieces)updateStatus();
        }
    }
    private final Runnable loop=new Runnable(){@Override public void run(){
        if(!engine.active())return;
        try{tick();}
        catch(SecurityException ex){disconnect("系统限制了服务操作，已暂停");}
        catch(RuntimeException ex){disconnect("界面读取或系统操作失败 · "+ex.getClass().getSimpleName());}
        if(engine.active())handler.postDelayed(this,450);
    }};
    private void tick(){
        PowerManager pm=(PowerManager)getSystemService(POWER_SERVICE);
        KeyguardManager km=(KeyguardManager)getSystemService(KEYGUARD_SERVICE);
        if((pm!=null&&!pm.isInteractive())||(km!=null&&km.isKeyguardLocked())){stop("屏幕关闭或锁定，任务已停止");return;}
        long time=now();
        if(time-lastAccessCheck>=450||interruptGuard.pending()){
            accessSetting=AccessDiagnostics.configured(this);lastAccessCheck=time;
        }
        if(connected!=this||unbinding||accessSetting==0||accessSetting<0&&!interruptGuard.pending()){
            disconnect(accessSetting==0?"无障碍授权已关闭":"服务未连接或无法核实授权");return;
        }
        AccessibilityNodeInfo root=taskRoot();
        String pkg=root==null||root.getPackageName()==null?"":root.getPackageName().toString();
        int windowId=root==null?-1:root.getWindowId();
        if(!Rules.MUSIC.equals(pkg)||interruptGuard.pending())hideOverlay();
        InterruptGuard.Decision health=interruptGuard.check(time,connected==this,accessSetting,
            pkg.isEmpty()||Rules.SELF.equals(pkg)||Rules.blockedPackage(pkg)?"":pkg+":"+windowId);
        if(health==InterruptGuard.Decision.STOP){release(root);disconnect("无障碍窗口未恢复或系统限制仍在");return;}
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
                generation++;ocr=null;previousOcr=null;nullRootSince=time;
                AccessDiagnostics.record(this,"前台窗口不可读",observedPackage,engine.state.name(),engine.rounds,engine.pieces,engine.earnedMinutes,true);
            }
            release(root);
            if(time-nullRootSince>=12000){disconnect("前台窗口持续不可读，已暂停");return;}
            status="前台窗口暂不可读，暂停操作和计时";
            if(overlayStatus!=null)overlayStatus.setText(status);
            return;
        }
        if(nullRootSince>=0){
            nullRootSince=-1;engine.invalidateObservation(time);
            AccessDiagnostics.record(this,"窗口重新可读",pkg,engine.state.name(),engine.rounds,engine.pieces,engine.earnedMinutes,true);
        }
        if(windowId!=observedWindowId||!pkg.equals(observedPackage)){
            observedWindowId=windowId;observedPackage=pkg;generation++;ocr=null;previousOcr=null;
        }
        // Give priority to the user's stop control. Do not foreground Music
        // over the assistant while the user is checking or stopping a run.
        if(Rules.SELF.equals(pkg)){
            release(root);engine.invalidateObservation(time);
            if(engine.expired(time)){stop("本次任务已超时");return;}
            status="正在查看任务，返回原应用后重新计时";
            return;
        }
        boolean trusted=systemDialog(pkg);
        if(!Rules.MUSIC.equals(pkg)){
            ocr=null;previousOcr=null;
            // Inspect only known system UI surfaces. No external app screenshots,
            // no external app content collection, and no generic permission grants.
            List<Label> dialogLabels=new ArrayList<>();
            if(root!=null&&trusted)collectLimited(root,dialogLabels,240,85);
            String joined=joined(dialogLabels);
            boolean permission=trusted&&Rules.permissionPrompt(pkg,joined);
            boolean prompt=trusted&&Rules.launchPrompt(pkg,joined);
            Engine.Screen screen=new Engine.Screen(pkg,prompt?joined:"",false,false,false,false,false,false,
                    prompt,permission);
            Engine.Action action=engine.tick(screen,time);
            boolean ok=true;
            if(action==Engine.Action.RETURN_MUSIC){
                if(!authorized()){release(root);disconnect("返回前服务授权已变化");return;}
                ok=launchMusic();
            }
            else if(action==Engine.Action.CONFIRM_LAUNCH||action==Engine.Action.CANCEL_LAUNCH)
                ok=handleLaunch(pkg,windowId,joined,action);
            release(root);
            if(!ok)engine.actionFailed(action,time);
            updateStatus();return;
        }
        List<Label> labels=new ArrayList<>();
        if(root!=null){collectLimited(root,labels,850,180);}
        StringBuilder text=new StringBuilder();for(Label l:labels)text.append(l.text).append('\n');
        List<Label> screenLabels=new ArrayList<>(labels);
        OcrFrame frame=ocr;
        // Only stable OCR evidence enters decisions, including reward text.
        // Replaying one cached frame on successive polls is not corroboration.
        boolean pair=frame!=null&&previousOcr!=null&&Rules.ocrPair(time,generation,
                previousOcr.generation,previousOcr.timestamp,frame.generation,frame.timestamp);
        if(pair){
            for(Label l:frame.labels){
                String key=Rules.norm(l.text);
                for(Label old:previousOcr.labels){
                    if(Rect.intersects(l.bounds,old.bounds)&&key.equals(Rules.norm(old.text))){
                        screenLabels.add(l);text.append(l.text).append('\n');break;
                    }
                }
            }
        }
        android.util.DisplayMetrics metrics=screenMetrics();
        List<NavGeometry.Token> tokens=navTokens(screenLabels);
        NavigationProbe.Result nav=engine.state==Engine.State.NAVIGATE?
                navigation.inspect(tokens,metrics.widthPixels,metrics.heightPixels,generation,time,allowOcr,
                        pair?previousOcr.timestamp:-1):null;
        Label tab=nav!=null&&nav.tab>=0?screenLabels.get(nav.tab):null;
        Label home=nav!=null&&nav.home>=0?screenLabels.get(nav.home):null;
        String joined=Rules.norm(text.toString());
        // In-app confirmations must be backed by an actual accessibility button;
        // OCR-only '允许' is never clicked as authorization.
        String treeText=joined(labels);
        boolean prompt=Rules.launchPrompt(pkg,treeText);
        boolean permission=Rules.permissionPrompt(pkg,treeText);
        boolean entry=find(screenLabels,Rules.ENTRY)!=null;
        boolean minuteEntry=find(screenLabels,Rules.MINUTE_ENTRY)!=null;
        int remaining=remainingTime(labels,pair?frame:null);
        MinuteGeometry.Card minuteCard=Rules.minutePanel(joined)?MinuteGeometry.choose(tokens,metrics.widthPixels,metrics.heightPixels):new MinuteGeometry.Card(0,0,-1);
        int upgradeClose=Rules.minuteUpgradePopup(joined)?MinuteGeometry.upgradeClose(tokens,metrics.widthPixels,metrics.heightPixels):-1;
        Engine.Screen screen=new Engine.Screen(pkg,text.toString(),
            tab!=null,entry,find(screenLabels,Rules.JUMP)!=null,find(screenLabels,Rules.CLOSE)!=null,
            home!=null,nav!=null&&nav.canSwipe,prompt,permission,
            Rules.wrongDailyPage(joined),nav!=null&&nav.waiting,minuteEntry,remaining,minuteCard.amount,minuteCard.dwell,minuteCard.button>=0);
        Engine.Action action=engine.tick(screen,time);
        if(action!=Engine.Action.NONE&&action!=Engine.Action.STOP&&!authorized()){
            release(root);disconnect("执行前服务授权已变化");return;
        }
        // Detach before the tap rather than waiting for the next poll.
        if(!engine.overlayAllowed(pkg,action)||prompt||permission)hideOverlay();
        else if(action==Engine.Action.NONE&&overlay==null&&!overlayUnavailable&&stillMusic())showOverlay();
        if(action==Engine.Action.JUMP||action==Engine.Action.OPEN_AD||action==Engine.Action.OPEN_MINUTE_CARD)
            AccessDiagnostics.saveProgress(this,engine.progress());
        boolean ok=true;
        switch(action){
            case OPEN_HOME:ok=openNavigation(home,windowId);break;
            case REVEAL_TAB:
                ok=nav!=null&&nav.canSwipe&&revealTabStrip(nav.row);
                if(ok)navigation.afterSwipe(nav.row,generation+1);
                break;
            case OPEN_TAB:ok=openNavigation(tab,windowId);break;
            case NAV_BACK:ok=stillMusic()&&performGlobalAction(GLOBAL_ACTION_BACK);break;
            case CANCEL_LAUNCH: case CONFIRM_LAUNCH:ok=handleLaunch(pkg,windowId,treeText,action);break;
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
        if(action!=Engine.Action.NONE && action!=Engine.Action.STOP){generation++;ocr=null;previousOcr=null;if(!ok)engine.actionFailed(action,time);}
        if(nav!=null&&(action==Engine.Action.OPEN_HOME||action==Engine.Action.REVEAL_TAB
                ||action==Engine.Action.OPEN_TAB||action==Engine.Action.NAV_BACK)){
            AccessDiagnostics.record(this,"导航 · "+action.name()+(ok?" 已发出":" 已拦截或未执行"),
                pkg,engine.state.name(),engine.rounds,engine.pieces,engine.earnedMinutes,true);
        }
        if(engine.active() && action==Engine.Action.NONE && allowOcr && !ocrBusy && time-lastCapture>=1000 && needsOcr(screen) && !screen.permissionPrompt && !screen.launchConfirm)capture();
        updateStatus();
    }
    private boolean needsOcr(Engine.Screen screen){
        switch(engine.state){
            case NAVIGATE: case MINUTE_PANEL: return true;
            case LOAD_AD: return true;
            case CANCELLED_JD: case RECHECK: case RETURN_AD: return true;
            case WAIT_REWARD: case NEXT: case WAIT_JUMP: return true;
            default:return false;
        }
    }
    private void updateStatus(){status=engine.message;confirmed=engine.pieces;minuteClaims=engine.minuteClaims;earnedMinutes=engine.earnedMinutes;attempts=engine.rounds;
        String line="第 "+attempts+" 轮 · 拼图 "+confirmed+" · "+earnedMinutes+"分\n"+status;
        if(overlayStatus!=null&&!line.contentEquals(overlayStatus.getText()))overlayStatus.setText(line);
        long t=now();String key=observedPackage+"|"+engine.state+"|"+attempts+"|"+confirmed+"|"+earnedMinutes;
        if(!key.equals(lastCheckpoint)){
            lastCheckpoint=key;lastHeartbeat=t;
            if(engine.active())AccessDiagnostics.saveProgress(this,engine.progress());
            String event=engine.active()?(Rules.browserPackage(observedPackage)?"浏览器中转，未计停留":
                    engine.state==Engine.State.CANCELLED_JD?"已取消京东外跳":"任务状态变化"):status;
            AccessDiagnostics.record(this,event,observedPackage,engine.state.name(),attempts,confirmed,earnedMinutes,engine.active());
        }else if(t-lastHeartbeat>=4000){
            lastHeartbeat=t;AccessDiagnostics.heartbeat(this,observedPackage,engine.state.name(),attempts,confirmed,earnedMinutes,engine.active());
        }
        if(!engine.active()) {AccessDiagnostics.clearProgress(this);generation++;ocr=null;previousOcr=null;hideOverlay();}
    }
    private int remainingTime(List<Label> tree,OcrFrame frame){
        int result=readTimer(tree);
        if(result>=0)return result;
        if(frame!=null&&previousOcr!=null){
            int first=readTimer(previousOcr.labels),second=readTimer(frame.labels);
            if(first>=0&&second>=0&&Math.abs(first-second)<=65)return second;
        }
        return -1;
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
    private boolean authorized(){
        return connected==this&&!unbinding&&!interruptGuard.pending()&&AccessDiagnostics.configured(this)==1;
    }
    private boolean launchMusic(){
        try{Intent i=getPackageManager().getLaunchIntentForPackage(Rules.MUSIC);if(i==null)return false;i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);startActivity(i);return true;}catch(RuntimeException e){return false;}
    }
    private boolean sameForeground(String pkg,int expectedWindow){
        AccessibilityNodeInfo n=taskRoot();
        try{return n!=null&&Rules.sameWindow(pkg,expectedWindow,n.getPackageName(),n.getWindowId());}
        finally{release(n);}
    }
    private boolean stillMusic(){return sameForeground(Rules.MUSIC,observedWindowId);}
    private static String joined(List<Label> labels){
        StringBuilder b=new StringBuilder();for(Label l:labels)b.append(l.text).append('\n');return Rules.norm(b.toString());
    }
    private boolean systemDialog(String pkg){
        // Some OS packages display arbitrary notification text. Never treat
        // that text as a cross-app prompt, or trust an unverified namesake.
        if(!Rules.systemDialogHost(pkg)||"com.android.systemui".equals(pkg))return false;
        if("android".equals(pkg))return true;
        try{
            android.content.pm.ApplicationInfo app=getPackageManager().getApplicationInfo(pkg,0);
            return (app.flags&(android.content.pm.ApplicationInfo.FLAG_SYSTEM
                    |android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0;
        }catch(android.content.pm.PackageManager.NameNotFoundException|SecurityException unavailable){
            return false;
        }
    }
    private AccessibilityNodeInfo taskRoot(){
        // Never inspect a background window under a browser or protected screen.
        try{return Build.VERSION.SDK_INT>=33?getRootInActiveWindow(0):getRootInActiveWindow();}
        catch(SecurityException|IllegalStateException ignored){return null;}
    }
    private static Label launchButton(List<Label> labels,String text){
        Label once=find(labels,Rules.OPEN_ONCE);
        if(once!=null)return once;
        // A three-option dialog may never fall back to "always open" or a
        // generic permission button if the one-time option is inaccessible.
        if(Rules.openOncePrompt(text)||Rules.any(text,"始终打开","总是打开","Always open"))return null;
        return find(labels,Rules.LAUNCH_CONFIRM);
    }
    private boolean handleLaunch(String pkg,int window,String seen,Engine.Action action){
        if(!Rules.MUSIC.equals(pkg)&&!systemDialog(pkg))return false;
        if(!engine.active()||!authorized())return false;
        AccessibilityNodeInfo fresh=taskRoot();
        try{
            if(fresh==null||fresh.getWindowId()!=window||fresh.getPackageName()==null||
                    !pkg.contentEquals(fresh.getPackageName()))return false;
            List<Label> labels=new ArrayList<>();collectLimited(fresh,labels,Rules.MUSIC.equals(pkg)?850:240,150);
            String text=joined(labels);
            if(!text.equals(seen)||!Rules.launchPrompt(pkg,text)||Rules.permissionPrompt(pkg,text))return false;
            boolean cancel=action==Engine.Action.CANCEL_LAUNCH;
            if(cancel){
                if(!Rules.jdWebPrompt(pkg,text)&&!(avoidJD&&Rules.fromMusic(pkg,text)&&Rules.mentionsJD(text)))return false;
            }else if(!Rules.autoOpen(pkg,text)||avoidJD&&Rules.mentionsJD(text))return false;
            Label button=cancel?find(labels,Rules.CANCEL_LAUNCH):launchButton(labels,text);
            // The dialog can be gone by the time a gesture is dispatched.
            // Use only a verified node in the original active window.
            return button!=null&&clickNode(fresh,button,new int[]{0},0,pkg,window,ClickMode.BUTTON,SystemClock.uptimeMillis()+150);
        }finally{release(fresh);}
    }
    private android.util.DisplayMetrics screenMetrics(){
        android.util.DisplayMetrics metrics=new android.util.DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(metrics);return metrics;
    }
    private static List<NavGeometry.Token> navTokens(List<Label> labels){
        List<NavGeometry.Token> out=new ArrayList<>();
        for(Label l:labels)out.add(new NavGeometry.Token(l.text,l.bounds.left,l.bounds.top,l.bounds.right,l.bounds.bottom,l.selected,l.fromOcr));
        return out;
    }
    // The verified label itself can be clicked, never its parent card.
    // On devices exposing a static text node use its own checked center.
    private boolean openNavigation(Label label,int window){
        if(label==null||!authorized())return false;
        if(label.fromOcr)return tapPoint(label,window);
        AccessibilityNodeInfo fresh=taskRoot();
        try{
            // No fall-through to old coordinates when the current tree has
            // changed, the node is disabled, or traversal ran out of time.
            ClickMode mode=engine.retryingTab()?ClickMode.NAV_CENTER:ClickMode.NAVIGATION;
            return clickNode(fresh,label,new int[]{0},0,Rules.MUSIC,window,mode,
                    SystemClock.uptimeMillis()+180);
        }finally{release(fresh);}
    }
    private boolean tapNavigation(Label label,int expectedWindow){
        return tapPoint(label,expectedWindow);
    }
    private boolean tapPoint(Label label,int expectedWindow){
        if(label==null||label.bounds.isEmpty())return false;
        if(!sameForeground(Rules.MUSIC,expectedWindow))return false;
        android.util.DisplayMetrics m=screenMetrics();int x=label.bounds.centerX(),y=label.bounds.centerY();
        if(x<0||x>=m.widthPixels||y<0||y>=m.heightPixels)return false;
        if(overlay!=null){int[] xy=new int[2];overlay.getLocationOnScreen(xy);
            if(new Rect(xy[0],xy[1],xy[0]+overlay.getWidth(),xy[1]+overlay.getHeight()).contains(x,y))return false;}
        Path path=new Path();path.moveTo(x,y);
        return dispatchGesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(path,0,65)).build(),
            new GestureResultCallback(){@Override public void onCancelled(GestureDescription gesture){}},handler);
    }
    private boolean revealTabStrip(NavGeometry.Row row){
        if(row==null||!authorized()||!stillMusic())return false;
        android.util.DisplayMetrics m=screenMetrics();
        float y=row.y,right=Math.min(m.widthPixels-dp(20),row.right);
        float left=Math.max(Math.max(dp(20),row.left),right-m.widthPixels*.40f);
        if(right-left<m.widthPixels*.15f||y<=0||y>m.heightPixels*.145f)return false;
        if(overlay!=null){
            int[] xy=new int[2];overlay.getLocationOnScreen(xy);
            Rect controls=new Rect(xy[0],xy[1],xy[0]+overlay.getWidth(),xy[1]+overlay.getHeight());
            if(controls.intersects((int)left,row.y-1,(int)right,row.y+1))return false;
        }
        Path path=new Path();path.moveTo(right,y);path.lineTo(left,y);
        return dispatchGesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(path,0,350)).build(),
                new GestureResultCallback(){@Override public void onCancelled(GestureDescription gesture){}},handler);
    }
    private static final class Label{
        final String text;final Rect bounds;final boolean fromOcr,selected;
        Label(String text,Rect bounds,boolean fromOcr){this(text,bounds,fromOcr,false);}
        Label(String text,Rect bounds,boolean fromOcr,boolean selected){
            this.text=text;this.bounds=new Rect(bounds);this.fromOcr=fromOcr;this.selected=selected;
        }
    }
    private static final class OcrFrame{
        final long generation,timestamp;final List<Label> labels;
        OcrFrame(long generation,long timestamp,List<Label> labels){this.generation=generation;this.timestamp=timestamp;this.labels=labels;}
    }
    private static void release(AccessibilityNodeInfo n){if(n!=null&&Build.VERSION.SDK_INT<33)n.recycle();}
    private static void collectLimited(AccessibilityNodeInfo n,List<Label> out,int maxNodes,long millis){
        collectBudget(n,out,new int[]{0},0,maxNodes,SystemClock.uptimeMillis()+millis);
    }
    private static void collectBudget(AccessibilityNodeInfo n,List<Label> out,int[] visited,int depth,int maxNodes,long deadline){
        if(n==null||depth>32||visited[0]++>=maxNodes||SystemClock.uptimeMillis()>=deadline)return;
        if(n.isVisibleToUser()&&!n.isPassword()){
            Rect r=new Rect();n.getBoundsInScreen(r);
            CharSequence t=n.getText(),d=n.getContentDescription();
            if(t!=null&&t.length()>0&&t.length()<=2048)out.add(new Label(t.toString(),r,false,n.isSelected()));
            if(d!=null&&d.length()>0&&d.length()<=2048)out.add(new Label(d.toString(),r,false,n.isSelected()));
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
        if(root==null||root.getWindowId()!=observedWindowId||!stillMusic())return false;
        Label l=find(labels,choices);if(l==null)return false;
        // First use the accessibility action for the exact identified label and a bounded ancestor.
        if(!l.fromOcr&&clickNode(root,l,new int[]{0},0,Rules.MUSIC,root.getWindowId(),ClickMode.TASK,SystemClock.uptimeMillis()+160))return true;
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
        if(!authorized()||!stillMusic())return false;
        final Engine owner=engine;
        return dispatchGesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(path,0,70)).build(),
            new GestureResultCallback(){@Override public void onCancelled(GestureDescription gesture){
                if(engine==owner&&owner.active()&&!interruptGuard.pending()&&stillMusic())
                    stop("点击手势被系统取消，已暂停");
            }},handler);
    }
    private enum ClickMode { BUTTON, NAVIGATION, NAV_CENTER, TASK }
    private boolean clickNode(AccessibilityNodeInfo n,Label label,int[] visited,int depth,
                              String pkg,int window,ClickMode mode,long deadline){
        if(n==null||depth>32||visited[0]++>=850||SystemClock.uptimeMillis()>=deadline
                ||!Rules.sameWindow(pkg,window,n.getPackageName(),n.getWindowId()))return false;
        Rect r=new Rect();n.getBoundsInScreen(r);
        String t=n.getText()==null?"":n.getText().toString();String d=n.getContentDescription()==null?"":n.getContentDescription().toString();
        if(n.isVisibleToUser()&&n.isEnabled()&&!n.isPassword()&&r.equals(label.bounds)&&(Rules.norm(t).equals(Rules.norm(label.text))||Rules.norm(d).equals(Rules.norm(label.text)))){
            // Some tab views acknowledge ACTION_CLICK but never change
            // page. On a retry, use only this freshly matched label's center.
            if(mode==ClickMode.NAV_CENTER)return authorized()&&tapPoint(label,window);
            if(n.isClickable())return authorized()&&sameForeground(pkg,window)&&n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            if(mode==ClickMode.BUTTON)return false;
            if(mode==ClickMode.NAVIGATION)return authorized()&&tapPoint(label,window);
            AccessibilityNodeInfo parent=n.getParent();
            for(int i=0;parent!=null&&i<3;i++){
                AccessibilityNodeInfo next=null;
                try{Rect p=new Rect();parent.getBoundsInScreen(p);
                    long maxArea=Math.max(1L,(long)r.width()*r.height())*12L;
                    if(!Rules.sameWindow(pkg,window,parent.getPackageName(),parent.getWindowId())
                            ||!p.contains(r)||(long)p.width()*p.height()>maxArea)return false;
                    if(parent.isVisibleToUser()&&parent.isEnabled()&&!parent.isPassword()&&parent.isClickable())
                        return authorized()&&sameForeground(pkg,window)&&parent.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                    next=parent.getParent();
                }finally{release(parent);}parent=next;
            }
            release(parent);return false;
        }
        for(int i=0;i<n.getChildCount()&&visited[0]<850&&SystemClock.uptimeMillis()<deadline;i++){
            AccessibilityNodeInfo child=n.getChild(i);
            try{if(clickNode(child,label,visited,depth+1,pkg,window,mode,deadline))return true;}
            finally{release(child);}
        }
        return false;
    }
    private void capture(){
        if(Build.VERSION.SDK_INT<30||recognizer==null||!authorized()||!stillMusic())return;
        final long token=generation;lastCapture=now();final long captured=lastCapture;ocrBusy=true;
        final int window=observedWindowId;
        try{TakeScreenshotCallback cb=new TakeScreenshotCallback(){
            @Override public void onSuccess(ScreenshotResult result){
                HardwareBuffer buffer=result.getHardwareBuffer();Bitmap copy=null;
                try{if(token!=generation||!engine.active()||!authorized()||!stillMusic())return;
                    Bitmap hw=Bitmap.wrapHardwareBuffer(buffer,result.getColorSpace());
                    if(hw==null)return;try{copy=hw.copy(Bitmap.Config.ARGB_8888,false);}finally{hw.recycle();}
                }catch(RuntimeException ex){if(copy!=null){copy.recycle();copy=null;}}finally{buffer.close();if(copy==null)ocrBusy=false;}
                if(copy==null)return;
                final Bitmap bitmap=copy;
                try{recognizer.process(InputImage.fromBitmap(bitmap,0)).addOnSuccessListener(vision->{
                    if(token!=generation||!engine.active()||!authorized()||!stillMusic())return;
                    List<Label> labels=new ArrayList<>();
                    Rect excluded=new Rect();
                    if(overlay!=null){int[] position=new int[2];overlay.getLocationOnScreen(position);excluded.set(position[0],position[1],position[0]+overlay.getWidth(),position[1]+overlay.getHeight());}
                    for(Text.TextBlock block:vision.getTextBlocks())for(Text.Line line:block.getLines()){
                        if(line.getBoundingBox()!=null&&!Rect.intersects(excluded,line.getBoundingBox()))labels.add(new Label(line.getText(),line.getBoundingBox(),true));
                        // A whole OCR line can contain several horizontal navigation
                        // tabs. Keep the individual word bounds as well.
                        List<Text.Element> elements=line.getElements();
                        for(int i=0;i<elements.size();i++){
                            Text.Element element=elements.get(i);Rect b=element.getBoundingBox();
                            if(b==null||Rect.intersects(excluded,b))continue;
                            labels.add(new Label(element.getText(),b,true));
                            // Chinese OCR sometimes separates a single label into
                            // adjacent characters. Merge only tightly spaced pieces
                            // that spell an exact known navigation word.
                            String word=element.getText();Rect combined=new Rect(b);
                            for(int j=i+1;j<elements.size()&&j<i+5;j++){
                                Text.Element next=elements.get(j);Rect q=next.getBoundingBox();
                                if(q==null||Rect.intersects(excluded,q)||Math.abs(q.centerY()-combined.centerY())>Math.max(3,b.height()/3)
                                        ||q.left-combined.right>Math.max(3,b.height()/2)||q.left<combined.left)break;
                                word+=next.getText();combined.union(q);
                                if(NavGeometry.knownNavWord(word))labels.add(new Label(word,combined,true));
                            }
                        }
                    }
                    // A receipt's close icon is often drawn rather than exposed
                    // as an accessibility node or text. Verify its circular
                    // background and diagonal cross, relative to the title.
                    if(Rules.minuteUpgradePopup(joined(labels))){
                        for(Label title:labels){
                            if(!Rules.any(title.text,"恭喜获得60分钟免费听","恭喜获得60分免费听"))continue;
                            PopupCloseDetector.Hit hit=PopupCloseDetector.find(bitmap.getWidth(),bitmap.getHeight(),title.bounds.left,title.bounds.top,title.bounds.right,title.bounds.bottom,bitmap::getPixel);
                            if(hit!=null){
                                Rect b=new Rect(hit.x-hit.radius,hit.y-hit.radius,hit.x+hit.radius,hit.y+hit.radius);
                                if(!Rect.intersects(excluded,b))labels.add(new Label("×",b,true));
                                break;
                            }
                        }
                    }
                    previousOcr=ocr;ocr=new OcrFrame(token,captured,labels);
                }).addOnCompleteListener(task->{bitmap.recycle();ocrBusy=false;});}catch(RuntimeException e){bitmap.recycle();ocrBusy=false;}
            }
            @Override public void onFailure(int code){ocrBusy=false;}
        };
        if(Build.VERSION.SDK_INT>=34)takeScreenshotOfWindow(window,getMainExecutor(),cb);
        else takeScreenshot(Display.DEFAULT_DISPLAY,getMainExecutor(),cb);
        }catch(RuntimeException e){ocrBusy=false;}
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
        try{wm.addView(overlay,p);}catch(RuntimeException e){
            overlay=null;overlayStatus=null;overlayUnavailable=true;
            AccessDiagnostics.record(this,"悬浮条不可用，可从助手停止任务",observedPackage,engine.state.name(),
                    engine.rounds,engine.pieces,engine.earnedMinutes,true);
        }
    }
    private void hideOverlay(){if(overlay!=null){try{wm.removeViewImmediate(overlay);}catch(RuntimeException ignored){}overlay=null;overlayStatus=null;}}
}
