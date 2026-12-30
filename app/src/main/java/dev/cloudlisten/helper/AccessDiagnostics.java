package dev.cloudlisten.helper;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Process;
import android.provider.Settings;
import android.view.accessibility.AccessibilityManager;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Local, bounded diagnostic records. No UI text, screenshots, account data,
 * network access, or writes to protected system settings. */
final class AccessDiagnostics {
    private static final String STORE="access_diagnostics";
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences(STORE,Context.MODE_PRIVATE);}
    private static long boot(Context c){
        try{return Settings.Global.getInt(c.getContentResolver(),Settings.Global.BOOT_COUNT,-1);}
        catch(RuntimeException ignored){return -1;}
    }
    static void saveProgress(Context c,Progress p){
        SharedPreferences sp=prefs(c);
        String old=sp.getString("progress",null);
        long boot=boot(c);
        if(p==null||boot<0){
            if(old!=null)clearProgress(c);
            return;
        }
        String encoded=p.encode(boot);
        if(!encoded.equals(old))sp.edit().putString("progress",encoded).apply();
    }
    static Progress progress(Context c){
        String value=prefs(c).getString("progress",null);
        if(value==null)return null;
        Progress p=Progress.decode(value,boot(c),android.os.SystemClock.elapsedRealtime());
        if(p==null)clearProgress(c);
        return p;
    }
    static void clearProgress(Context c){prefs(c).edit().remove("progress").apply();}
    static int configured(Context c){
        ComponentName self=new ComponentName(c,ListenService.class);
        try{
            String enabled=Settings.Secure.getString(c.getContentResolver(),Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if(enabled==null)return 0;
            for(String name:enabled.split(":")){
                ComponentName item=ComponentName.unflattenFromString(name);
                if(self.equals(item))return 1;
            }
            return 0;
        }catch(RuntimeException e){
            try{
                AccessibilityManager am=(AccessibilityManager)c.getSystemService(Context.ACCESSIBILITY_SERVICE);
                if(am==null)return -1;
                for(AccessibilityServiceInfo info:am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)){
                    ComponentName item=ComponentName.unflattenFromString(info.getId());
                    if(self.equals(item))return 1;
                }
                // The manager's view can be incomplete under OEM restrictions.
                return -1;
            }catch(RuntimeException ignored){return -1;}
        }
    }
    static String accessLabel(int value){return value==1?"系统设置已启用":value==0?"系统设置未启用":"无法读取系统授权状态";}
    private static String safe(String s,int max){
        if(s==null)return "";
        String x=s.replace('\n',' ').replace('\r',' ');
        return x.length()>max?x.substring(0,max):x;
    }
    private static String clock(long t){return new SimpleDateFormat("MM-dd HH:mm:ss",Locale.ROOT).format(new Date(t));}
    static void record(Context c,String event,String pkg,String state,int rounds,int pieces,int minutes,boolean active){
        SharedPreferences sp=prefs(c);
        long time=System.currentTimeMillis();
        pkg=DiagnosticPrivacy.label(pkg);
        String line=clock(time)+" | "+safe(event,150)+" | "+safe(pkg,100)+" | "+safe(state,40)
            +" | "+accessLabel(configured(c))+" | "+rounds+"轮/"+pieces+"块/"+minutes+"分";
        String history=DiagnosticPrivacy.history(sp.getString("history",""));
        String[] lines=(history+"\n"+line).trim().split("\n");
        StringBuilder limited=new StringBuilder();
        for(int i=Math.max(0,lines.length-14);i<lines.length;i++){
            if(limited.length()>0)limited.append('\n');
            limited.append(lines[i]);
        }
        sp.edit().putString("history",limited.toString()).putString("event",safe(event,150))
            .putString("package",safe(pkg,100)).putString("state",safe(state,40))
            .putInt("rounds",rounds).putInt("pieces",pieces).putInt("minutes",minutes)
            .putBoolean("active",active).putLong("last_time",time).putInt("pid",Process.myPid()).apply();
    }
    static void heartbeat(Context c,String pkg,String state,int rounds,int pieces,int minutes,boolean active){
        prefs(c).edit().putString("package",DiagnosticPrivacy.label(pkg)).putString("state",safe(state,40))
            .putInt("rounds",rounds).putInt("pieces",pieces).putInt("minutes",minutes)
            .putBoolean("active",active).putLong("last_time",System.currentTimeMillis())
            .putInt("pid",Process.myPid()).apply();
    }
    static String latest(Context c){
        SharedPreferences sp=prefs(c);
        long time=sp.getLong("last_time",0);
        if(time==0)return "还没有任务诊断记录";
        return clock(time)+" · "+sp.getString("event","")
            +"\n最后前台应用："+DiagnosticPrivacy.label(sp.getString("package","未知"))
            +"\n任务阶段："+sp.getString("state","未知")+" · 已确认 "
            +sp.getInt("pieces",0)+"块 / "+sp.getInt("minutes",0)+"分钟";
    }
    static int pieces(Context c){return prefs(c).getInt("pieces",0);}
    static int minutes(Context c){return prefs(c).getInt("minutes",0);}
    static int rounds(Context c){return prefs(c).getInt("rounds",0);}
    static String report(Context c,boolean connected){
        SharedPreferences sp=prefs(c);
        StringBuilder b=new StringBuilder("云听助手 v0.1.10 中断诊断\n");
        b.append("Android ").append(Build.VERSION.RELEASE).append(" / SDK ").append(Build.VERSION.SDK_INT)
            .append(" / ").append(Build.MANUFACTURER).append('\n')
            .append("当前授权：").append(accessLabel(configured(c))).append('\n')
            .append("服务连接：").append(connected?"已连接":"未连接").append('\n')
            .append(latest(c)).append('\n');
        if(Build.VERSION.SDK_INT>=30){
            try{
                ActivityManager am=(ActivityManager)c.getSystemService(Context.ACTIVITY_SERVICE);
                List<ApplicationExitInfo> exits=am==null?null:am.getHistoricalProcessExitReasons(c.getPackageName(),0,5);
                if(exits!=null)for(ApplicationExitInfo x:exits){
                    if(x.getTimestamp()+60000<sp.getLong("last_time",0))continue;
                    b.append("系统进程退出记录：").append(clock(x.getTimestamp())).append(" / ");
                    switch(x.getReason()){
                        case ApplicationExitInfo.REASON_ANR:b.append("ANR");break;
                        case ApplicationExitInfo.REASON_CRASH:b.append("Java崩溃");break;
                        case ApplicationExitInfo.REASON_CRASH_NATIVE:b.append("Native崩溃");break;
                        case ApplicationExitInfo.REASON_LOW_MEMORY:b.append("低内存");break;
                        case ApplicationExitInfo.REASON_USER_REQUESTED:b.append("用户或系统停止");break;
                        default:b.append("reason=").append(x.getReason());
                    }
                    b.append('\n');break;
                }
            }catch(RuntimeException ignored){}
        }
        b.append("\n最近服务事件（仅本机保存）：\n").append(DiagnosticPrivacy.history(sp.getString("history","")));
        return b.toString();
    }
}
