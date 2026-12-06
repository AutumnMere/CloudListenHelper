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
    private TextRecognizer recognizer;
    private OcrFrame ocr, previousOcr;
    private boolean ocrBusy, allowOcr;
    private long lastCapture, generation;
    private WindowManager wm;
    private LinearLayout overlay;
    private TextView overlayStatus;
    private String status="等待启动";
    private int confirmed, attempts;
    private static final String[] TAB={"免费听"};

    static ListenService current() { return connected; }
    String status() {return status;}
    int confirmed() {return confirmed;}
    int attempts() {return attempts;}
    boolean running() {return engine.active();}
    private long now(){return SystemClock.elapsedRealtime();}

    @Override protected void onServiceConnected() {super.onServiceConnected();connected=this;wm=(WindowManager)getSystemService(WINDOW_SERVICE);}
    @Override public boolean onUnbind(Intent intent){stop("无障碍服务已断开");if(connected==this)connected=null;return super.onUnbind(intent);}
    @Override public void onInterrupt(){stop("系统中断了无障碍任务");}
    @Override public void onDestroy(){stop("服务已关闭");if(recognizer!=null){recognizer.close();recognizer=null;}if(connected==this)connected=null;super.onDestroy();}

    boolean startRun(int max,boolean useOcr){
        if(engine.active())return false;
        allowOcr=useOcr && Build.VERSION.SDK_INT>=30;
        if(allowOcr && recognizer==null){try{recognizer=TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build());}catch(RuntimeException e){allowOcr=false;}}
        engine=new Engine(max);generation++;ocr=null;previousOcr=null;confirmed=attempts=0;engine.start(now());
        showOverlay();updateStatus();
        if(!engine.active())return false;
        if(!launchMusic()){stop("找不到网易云音乐或无法启动，请确认已安装");return false;}
        handler.removeCallbacks(loop);handler.postDelayed(loop,700);return true;
    }
    void stop(String message){
        if(engine.active())engine.stop(now(),message);
        status=message;confirmed=engine.pieces;attempts=engine.rounds;
        generation++;ocr=null;previousOcr=null;handler.removeCallbacks(loop);hideOverlay();
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent e){
        if(!engine.active()||e==null)return;
        if(e.getEventType()==AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED && e.getPackageName()!=null && Rules.MUSIC.contentEquals(e.getPackageName())){
            // Only exact NetEase reward phrases. Never retain or log notification content.
            for(CharSequence t:e.getText())if(t!=null)engine.toast(Rules.MUSIC,t.toString(),now());
        }
        // Clear OCR on actual window changes; content changes can happen every video frame.
        if(e.getEventType()==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED){ocr=null;previousOcr=null;generation++;}
    }
    private final Runnable loop=new Runnable(){@Override public void run(){
        if(!engine.active())return;
        try{tick();}catch(RuntimeException ex){stop("界面读取或系统操作失败，已停止");}
        if(engine.active())handler.postDelayed(this,450);
    }};
    private void tick(){
        PowerManager pm=(PowerManager)getSystemService(POWER_SERVICE);
        KeyguardManager km=(KeyguardManager)getSystemService(KEYGUARD_SERVICE);
        if((pm!=null&&!pm.isInteractive())||(km!=null&&km.isKeyguardLocked())){stop("屏幕关闭或锁定，任务已停止");return;}
        AccessibilityNodeInfo root=getRootInActiveWindow();
        String pkg=root==null||root.getPackageName()==null?"":root.getPackageName().toString();
        long time=now();
        if(!Rules.MUSIC.equals(pkg)){
            release(root);ocr=null;previousOcr=null;
            Engine.Action action=engine.tick(new Engine.Screen(pkg,"",false,false,false,false),time);
            if(action==Engine.Action.RETURN_MUSIC && !launchMusic())engine.actionFailed(action,time);
            updateStatus();return;
        }
        List<Label> labels=new ArrayList<>();
        if(root!=null){collect(root,labels,new int[]{0},0);}
        StringBuilder text=new StringBuilder();for(Label l:labels)text.append(l.text).append('\n');
        List<Label> screenLabels=new ArrayList<>(labels);
        OcrFrame frame=ocr;
        if(frame!=null && frame.generation==generation && time-frame.timestamp<=1700){// Require two OCR observations of a target before it becomes clickable.
            if(previousOcr!=null&&previousOcr.generation==generation&&frame.timestamp-previousOcr.timestamp<=2800){
                for(Label l:frame.labels)for(Label old:previousOcr.labels)if(Rules.norm(l.text).equals(Rules.norm(old.text))&&Rect.intersects(l.bounds,old.bounds)){screenLabels.add(l);break;}
            }
            for(Label l:frame.labels)text.append(l.text).append('\n');}
        Engine.Screen screen=new Engine.Screen(pkg,text.toString(),find(screenLabels,TAB)!=null,find(screenLabels,Rules.ENTRY)!=null,find(screenLabels,Rules.JUMP)!=null,find(screenLabels,Rules.CLOSE)!=null);
        Engine.Action action=engine.tick(screen,time);
        boolean ok=true;
        switch(action){
            case OPEN_TAB:ok=click(root,screenLabels,TAB);break;
            case OPEN_AD:ok=click(root,screenLabels,Rules.ENTRY);break;
            case JUMP:ok=click(root,screenLabels,Rules.JUMP);break;
            case CLOSE_AD:ok=click(root,screenLabels,Rules.CLOSE);break;
            case BACK:ok=stillMusic()&&performGlobalAction(GLOBAL_ACTION_BACK);break;
            case RETURN_MUSIC:ok=launchMusic();break;
            default:break;
        }
        release(root);
        if(action!=Engine.Action.NONE && action!=Engine.Action.STOP){generation++;ocr=null;previousOcr=null;if(!ok)engine.actionFailed(action,time);}
        if(engine.active() && action==Engine.Action.NONE && allowOcr && !ocrBusy && time-lastCapture>=1000 && needsOcr(screen))capture();
        updateStatus();
    }
    private boolean needsOcr(Engine.Screen screen){
        switch(engine.state){
            case NAVIGATE: return !screen.entry;
            case LOAD_AD: return true;
            case RETURN_AD: return !screen.close||!Rules.adContext(screen.text);
            case WAIT_REWARD: case NEXT: return true;
            default:return false;
        }
    }
    private void updateStatus(){status=engine.message;confirmed=engine.pieces;attempts=engine.rounds;
        if(overlayStatus!=null)overlayStatus.setText("第 "+attempts+" 轮 · "+confirmed+" 块\n"+status);
        if(!engine.active()) {generation++;ocr=null;previousOcr=null;hideOverlay();}
    }
    private boolean launchMusic(){
        try{Intent i=getPackageManager().getLaunchIntentForPackage(Rules.MUSIC);if(i==null)return false;i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);startActivity(i);return true;}catch(RuntimeException e){return false;}
    }
    private boolean stillMusic(){AccessibilityNodeInfo n=getRootInActiveWindow();try{return n!=null&&Rules.MUSIC.contentEquals(n.getPackageName()==null?"":n.getPackageName());}finally{release(n);}}
    private static final class Label{
        final String text;final Rect bounds;final boolean fromOcr;
        Label(String text,Rect bounds,boolean fromOcr){this.text=text;this.bounds=new Rect(bounds);this.fromOcr=fromOcr;}
    }
    private static final class OcrFrame{
        final long generation,timestamp;final List<Label> labels;
        OcrFrame(long generation,long timestamp,List<Label> labels){this.generation=generation;this.timestamp=timestamp;this.labels=labels;}
    }
    private static void release(AccessibilityNodeInfo n){if(n!=null&&Build.VERSION.SDK_INT<33)n.recycle();}
    private static void collect(AccessibilityNodeInfo n,List<Label> out,int[] visited,int depth){
        if(n==null||depth>40||visited[0]++>1800)return;
        if(n.isVisibleToUser()){
            Rect r=new Rect();n.getBoundsInScreen(r);
            if(n.getText()!=null&&!n.getText().toString().trim().isEmpty())out.add(new Label(n.getText().toString(),r,false));
            if(n.getContentDescription()!=null&&!n.getContentDescription().toString().trim().isEmpty())out.add(new Label(n.getContentDescription().toString(),r,false));
        }
        for(int i=0;i<n.getChildCount()&&visited[0]<=1800;i++){AccessibilityNodeInfo child=n.getChild(i);try{collect(child,out,visited,depth+1);}finally{release(child);}}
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
        android.util.DisplayMetrics metrics=new android.util.DisplayMetrics();wm.getDefaultDisplay().getRealMetrics(metrics);
        if(l.bounds.centerX()>=metrics.widthPixels||l.bounds.centerY()>=metrics.heightPixels)return false;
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
    private void capture(){
        if(Build.VERSION.SDK_INT<30||recognizer==null||!stillMusic())return;
        final long token=generation;lastCapture=now();final long captured=lastCapture;ocrBusy=true;
        try{takeScreenshot(Display.DEFAULT_DISPLAY,getMainExecutor(),new TakeScreenshotCallback(){
            @Override public void onSuccess(ScreenshotResult result){
                HardwareBuffer buffer=result.getHardwareBuffer();Bitmap copy=null;
                try{if(token!=generation||!engine.active()||!stillMusic())return;
                    Bitmap hw=Bitmap.wrapHardwareBuffer(buffer,result.getColorSpace());
                    if(hw==null)return;try{copy=hw.copy(Bitmap.Config.ARGB_8888,false);}finally{hw.recycle();}
                }catch(RuntimeException ex){if(copy!=null){copy.recycle();copy=null;}}finally{buffer.close();if(copy==null)ocrBusy=false;}
                if(copy==null)return;
                final Bitmap bitmap=copy;
                try{recognizer.process(InputImage.fromBitmap(bitmap,0)).addOnSuccessListener(vision->{
                    if(token!=generation||!engine.active()||!stillMusic())return;
                    List<Label> labels=new ArrayList<>();
                    Rect excluded=new Rect();
                    if(overlay!=null){int[] position=new int[2];overlay.getLocationOnScreen(position);excluded.set(position[0],position[1],position[0]+overlay.getWidth(),position[1]+overlay.getHeight());}
                    for(Text.TextBlock block:vision.getTextBlocks())for(Text.Line line:block.getLines())if(line.getBoundingBox()!=null&&!Rect.intersects(excluded,line.getBoundingBox()))labels.add(new Label(line.getText(),line.getBoundingBox(),true));
                    previousOcr=ocr;ocr=new OcrFrame(token,captured,labels);
                }).addOnCompleteListener(task->{bitmap.recycle();ocrBusy=false;});}catch(RuntimeException e){bitmap.recycle();ocrBusy=false;}
            }
            @Override public void onFailure(int code){ocrBusy=false;}
        });}catch(RuntimeException e){ocrBusy=false;}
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
