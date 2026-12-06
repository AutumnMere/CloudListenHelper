package dev.cloudlisten.helper;

import static dev.cloudlisten.helper.Engine.Action.*;
import static dev.cloudlisten.helper.Engine.State.*;

public final class RecoveryTest {
    static int checks;
    static void eq(Object got,Object expected,String context){checks++;if(!expected.equals(got))throw new AssertionError(context+": expected="+expected+" actual="+got);}
    static Engine.Screen screen(String pkg,String text,boolean tab,boolean home,boolean strip,boolean confirm,boolean permission){
        return new Engine.Screen(pkg,text,tab,false,false,false,home,strip,confirm,permission);
    }
    static Engine.Screen external(String p){return screen(p,"",false,false,false,false,false);}
    static Engine.Screen home(){return screen(Rules.MUSIC,"首页",false,true,false,false,false);}
    static Engine.Screen strip(){return screen(Rules.MUSIC,"音乐 播客 听书 首页",false,true,true,false,false);}
    static Engine.Screen tab(){return screen(Rules.MUSIC,"免费听",true,true,true,false,false);}
    static final String MUSIC=Rules.MUSIC, TAO="com.taobao.taobao", BROWSER="com.android.chrome", OS="com.android.permissioncontroller";
    static Engine ad(){Engine e=new Engine(8);e.start(1000);eq(e.tick(EngineTest.page(),1500),OPEN_AD,"start ad");eq(e.tick(EngineTest.ad(),2000),JUMP,"declared jump");return e;}
    public static void main(String[] args){
        eq(Rules.launchPrompt(OS,Rules.norm("是否允许打开其他应用？ 允许打开 不允许")),true,"open app prompt");
        eq(Rules.launchPrompt(MUSIC,Rules.norm("即将打开淘宝，打开")),true,"in-app launch prompt");
        eq(Rules.launchPrompt("com.random.app",Rules.norm("是否允许打开其他应用")),false,"unknown host");
        eq(Rules.launchPrompt(OS,Rules.norm("是否允许打开相机权限 允许")),false,"camera not launch");
        eq(Rules.launchPrompt(OS,Rules.norm("允许访问通讯录 允许")),false,"contacts not launch");
        eq(Rules.launchPrompt(OS,Rules.norm("是否允许打开其他应用并读取短信")),false,"mixed permission blocked");
        eq(Rules.launchPrompt(OS,Rules.norm("允许网易云获取定位权限")),false,"location not launch");
        eq(Rules.launchPrompt(OS,Rules.norm("点击跳转APP停留8秒，可获得权益")),false,"ad instruction not dialog");
        eq(Rules.permissionPrompt(OS,Rules.norm("允许淘宝访问照片和视频？ 不允许")),true,"photos");
        eq(Rules.permissionPrompt(OS,Rules.norm("允许应用发送通知？ 不允许")),true,"notifications");
        eq(Rules.permissionPrompt(OS,Rules.norm("是否允许打开其他应用？ 允许打开 不允许")),false,"launch distinguished");
        Engine e=new Engine(8);e.start(1000);
        eq(e.tick(home(),2000),OPEN_HOME,"navigate home");eq(e.tick(strip(),3000),NONE,"cooldown");
        eq(e.tick(strip(),6000),REVEAL_TAB,"reveal header");eq(e.tick(tab(),10000),OPEN_TAB,"open free tab");
        eq(e.tick(tab(),14000),OPEN_TAB,"retry if tap didn't navigate");eq(e.tick(EngineTest.page(),15000),OPEN_AD,"enter puzzle");
        e=ad();Engine.Screen launch=screen(OS,"是否允许打开其他应用？ 允许打开",false,false,false,true,false);
        eq(e.tick(launch,2500),CONFIRM_LAUNCH,"authorized app launch");eq(e.tick(launch,3000),NONE,"debounce");
        eq(e.tick(external(BROWSER),3500),NONE,"external browser");eq(e.tick(external(TAO),4000),NONE,"landing app chain");
        eq(e.state,EXTERNAL,"chain is not a failure");
        for(long now=4500;now<14000;now+=500)eq(e.tick(external(TAO),now),NONE,"full dwell in final app");
        eq(e.tick(external(TAO),14000),RETURN_MUSIC,"return only after final app dwell");
        e=ad();eq(e.tick(external(TAO),2500),NONE,"app launch");
        Engine.Screen permission=screen(OS,"允许访问通讯录？ 不允许",false,false,false,false,true);
        eq(e.tick(permission,3000),NONE,"no automatic grant");eq(e.tick(permission,7000),NONE,"wait manual choice");
        eq(e.tick(external(TAO),7500),NONE,"restart timer after manual choice");
        for(long now=8000;now<17500;now+=500)eq(e.tick(external(TAO),now),NONE,"permission time excluded");
        eq(e.tick(external(TAO),17500),RETURN_MUSIC,"qualified");
        e=ad();eq(e.tick(launch,2500),CONFIRM_LAUNCH,"first confirm");eq(e.tick(launch,5000),CONFIRM_LAUNCH,"second confirm");eq(e.tick(launch,7500),CONFIRM_LAUNCH,"third confirm");eq(e.tick(launch,10000),STOP,"bounded");
        e=ad();eq(e.tick(permission,2500),NONE,"manual choice");eq(e.tick(permission,93000),STOP,"permission timeout");
        e=new Engine(8);e.start(1000);eq(e.tick(launch,1500),STOP,"no unrelated opening");
        String launchText=Rules.norm("“网易云音乐”想要打开“中国移动” 始终打开 仅打开一次 取消");
        eq(Rules.openOncePrompt(launchText),true,"observed one-time dialog");
        eq(Rules.launchPrompt("com.vendor.systemdialog",launchText,true),true,"trusted OEM host");
        eq(Rules.launchPrompt("com.vendor.systemdialog",launchText,false),false,"untrusted host");
        eq(Rules.permissionPrompt("com.vendor.systemdialog",launchText,true),false,"not runtime permission");
        eq(Rules.launchPrompt("com.vendor.systemdialog",Rules.norm("网易云音乐想要打开相机权限 始终打开 仅打开一次 取消"),true),false,"sensitive request");
        eq(Rules.exact("始终打开",Rules.LAUNCH_CONFIRM),false,"never persistent grant");
        eq(Rules.exact("仅打开一次",Rules.LAUNCH_CONFIRM),true,"one-time grant");
        e=ad();eq(e.tick(external(TAO),2500),NONE,"external");
        for(long time=3000;time<12500;time+=500)eq(e.tick(external(TAO),time),NONE,"dwell");
        eq(e.tick(external(TAO),12500),RETURN_MUSIC,"return requested");
        eq(e.tick(launch,13000),CONFIRM_LAUNCH,"late launch dialog");
        eq(e.state,WAIT_JUMP,"must wait for real target");
        eq(e.tick(external("com.chinamobile"),13500),NONE,"fresh target");
        eq(e.state,EXTERNAL,"fresh dwell");
        System.out.println("PASS: "+checks+" navigation, permission safety, chained app and recovery assertions");
    }
}
