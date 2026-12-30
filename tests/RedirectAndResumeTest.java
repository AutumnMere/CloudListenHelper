package dev.cloudlisten.helper;

import static dev.cloudlisten.helper.Engine.Action.*;
import static dev.cloudlisten.helper.Engine.State.*;

/** Synthetic inputs at the same boundary as the service's active-window reader. */
public final class RedirectAndResumeTest {
    static int checks;
    static final String MUSIC=Rules.MUSIC, JD="com.jingdong.app.mall", WEB="com.vivo.browser", VIVO="com.vivo.appfilter";
    static final String TO_JD="“网易云音乐”想要打开“京东” 始终打开 仅打开一次 取消";
    static final String TO_WEB="“京东”想要打开“vivo浏览器” 始终打开 仅打开一次 取消";
    static void eq(Object got,Object expected,String why){
        checks++;
        if(!java.util.Objects.equals(got,expected))throw new AssertionError(why+": "+got+" != "+expected);
    }
    static Engine.Screen dialog(String text){
        String s=Rules.norm(text);
        return new Engine.Screen(VIVO,s,false,false,false,false,false,false,
                Rules.launchPrompt(VIVO,s),Rules.permissionPrompt(VIVO,s));
    }
    static Engine.Screen ext(String pkg){return EngineTest.ext(pkg);}
    static Engine start(boolean avoid,int max){
        Engine e=new Engine(max,Engine.Mode.PUZZLE,avoid);e.start(1000);
        eq(e.tick(EngineTest.page(),1500),OPEN_AD,"open ad");
        eq(e.overlayAllowed(MUSIC,OPEN_AD),false,"detach before opening first ad");
        eq(e.tick(EngineTest.ad(),2000),JUMP,"unlabelled target");
        eq(e.overlayAllowed(MUSIC,JUMP),false,"detach before jump");
        eq(e.overlayAllowed(MUSIC,NONE),false,"no re-attach while waiting");
        return e;
    }
    static Engine entered(){
        Engine e=start(false,4);
        eq(e.tick(ext(VIVO),2200),NONE,"blank OEM dialog");
        eq(e.state,WAIT_JUMP,"not an app");
        eq(e.tick(dialog(TO_JD),2500),CONFIRM_LAUNCH,"normal JD handoff");
        eq(e.tick(ext(JD),3000),NONE,"JD foreground");eq(e.state,EXTERNAL,"real dwell started");
        eq(e.overlayAllowed(JD,NONE),false,"no overlay on JD");return e;
    }
    static void redirects(){
        eq(Rules.blockedPackage(VIVO),true,"Vivo appfilter is system UI");
        eq(Rules.autoOpen(VIVO,Rules.norm(TO_WEB)),false,"no opening browser on behalf of JD");
        eq(Rules.autoOpen(VIVO,Rules.norm("其他应用想要打开网易云音乐 仅打开一次 取消")),false,"caller not target");
        eq(Rules.autoOpen(VIVO,Rules.norm("网易云音乐想要打开京东 记住选择 允许")),false,"no persistent grant");
        eq(Rules.autoOpen("com.vivo.browser",Rules.norm(TO_JD)),false,"browser is never a trusted dialog host");
        eq(Rules.autoOpen(VIVO,Rules.norm("网易云音乐想要打开京东后台并关闭无障碍服务")),false,"no settings changes");
        eq(Rules.autoOpen(VIVO,Rules.norm("网易云音乐想要打开淘宝 仅打开一次 取消")),true,"ordinary target");
        eq(Rules.exact("允许",Rules.LAUNCH_CONFIRM),false,"generic allow blocked");
        eq(Rules.exact("确定",Rules.LAUNCH_CONFIRM),false,"generic OK blocked");
        Engine e=entered();
        for(long t=3500;t<10500;t+=500)eq(e.tick(ext(JD),t),NONE,"JD continuous");
        eq(e.tick(dialog(TO_WEB),10500),CANCEL_LAUNCH,"cancel only the secondary browser request");
        eq(e.tick(dialog(TO_WEB),11000),NONE,"no repeated dialog action");
        eq(e.tick(ext(JD),11500),NONE,"original JD window");
        for(long t=12000;t<21500;t+=500)eq(e.tick(ext(JD),t),NONE,"no timer carry-over");
        eq(e.tick(ext(JD),21500),RETURN_MUSIC,"fresh JD dwell");
        eq(e.pieces,0,"no inferred receipt");
        eq(e.overlayAllowed(MUSIC,NONE),true,"overlay only back on Music");
        e=entered();
        eq(e.tick(dialog("京东想要打开浏览器并访问相机权限 允许 取消"),3600),NONE,"sensitive request not touched");
        eq(e.tick(dialog("京东想要打开浏览器 仅打开一次"),4000),NONE,"cannot cancel without target");
        eq(e.tick(dialog("京东想要打开其他应用 打开 取消"),4500),NONE,"other app not authorized");
        e=entered();
        eq(e.tick(ext(WEB),3500),NONE,"browser cannot qualify");
        eq(e.overlayAllowed(WEB,NONE),false,"browser overlay detached");
        eq(e.tick(ext(WEB),4300),NONE,"short redirect");
        for(long t=5000;t<15000;t+=500)eq(e.tick(ext(JD),t),NONE,"fresh continuous dwell after website");
        eq(e.tick(ext(JD),15000),RETURN_MUSIC,"full fresh duration");
        e=entered();
        for(long t=3500;t<7500;t+=500)eq(e.tick(ext(WEB),t),NONE,"web grace");
        eq(e.tick(ext(WEB),7500),RETURN_MUSIC,"persistent web page returns for verification");
        eq(e.tick(EngineTest.returned(),10500),NONE,"no ad closure after unqualified web dwell");
        eq(e.tick(EngineTest.returned(),15500),NONE,"no unqualified back");
        eq(e.pieces,0,"persistent web page grants nothing");
        for(String b:new String[]{WEB,"com.android.chrome","com.tencent.mtt","com.huawei.browser","com.UCMobile"}){
            e=start(false,1);
            eq(e.tick(ext(b),3000),NONE,"browser first");
            eq(e.state,WAIT_JUMP,"not landed");
            eq(e.tick(ext("com.xunmeng.pinduoduo"),4000),NONE,"handoff to expected app");
            eq(e.state,EXTERNAL,"real app");
        }
    }
    static void optionalProtection(){
        Engine e=start(true,3);
        eq(e.tick(dialog(TO_JD),2500),CANCEL_LAUNCH,"explicit opt-in JD cancellation");
        eq(e.state,CANCELLED_JD,"no JD launch");eq(e.tick(dialog(TO_JD),2900),NONE,"do not cancel twice");
        eq(e.tick(EngineTest.page(),5100),NONE,"back at original page");
        eq(e.pieces,0,"no reward on cancel");eq(e.rounds,1,"still charged to ad cap");
        eq(e.tick(EngineTest.page(),7000),NONE,"settle after the prompt has gone");
        eq(e.tick(EngineTest.page(),8500),OPEN_AD,"bounded second attempt");
        eq(e.tick(EngineTest.music("京东 "+EngineTest.AD,false,false,true,true),9000),NONE,"explicit JD ad never tapped");
        eq(e.state,CANCELLED_JD,"avoid without system prompt");
        eq(e.tick(EngineTest.page(),11500),STOP,"no repeated loop");
        e=start(true,1);
        eq(e.tick(dialog(TO_JD.replace("取消","")),2800),NONE,"unknown cancel button");
        eq(e.tick(dialog("网易云音乐想要打开淘宝 仅打开一次 取消"),3500),CONFIRM_LAUNCH,"other app still works");
        e=MinutesTest.begin(2,"00分00秒");
        eq(e.tick(MinutesTest.panel(30,true),2000),OPEN_MINUTE_CARD,"minute starts");
        eq(e.overlayAllowed(MUSIC,OPEN_MINUTE_CARD),false,"detach before minute jump");
    }
    static Engine restore(Progress old,long now){
        Progress p=Progress.decode(old.encode(17),17,now);
        eq(p!=null,true,"resume record");
        Engine e=new Engine(p.max,p.mode);
        eq(e.active(),false,"connection alone never resumes");
        e.resume(p,now);return e;
    }
    static void recovery(){
        Engine e=entered();
        Progress saved=e.progress();
        e.stop(4500,"onUnbind");
        eq(e.active(),false,"no further automation");eq(e.progress(),null,"stopped state not resumable by itself");
        eq(e.tick(EngineTest.page(),6000),NONE,"no action after unbind");
        eq(Progress.decode(saved.encode(17),18,10000),null,"no cross reboot recovery");
        eq(Progress.decode(saved.encode(17),17,721000),null,"expired original cap");
        eq(Progress.decode(saved.encode(17),17,900),null,"clock reset");
        eq(Progress.decode("bad",17,11000),null,"bad record");
        eq(Progress.decode(saved.encode(17).replace("/4/1/","/4/10/"),17,11000),null,"impossible count");
        Engine r=restore(saved,10000);
        eq(r.state,RECHECK,"reconcile only");eq(r.rounds,1,"interrupted round retained");
        eq(r.dwell,0,"old dwell not restored");
        eq(r.tick(dialog(TO_JD),10500),NONE,"never replay pending launch");
        eq(r.tick(ext(JD),11000),NONE,"no ad actions while reconciling");
        eq(r.tick(EngineTest.page(),11500),NONE,"new page");
        r.toast(MUSIC,EngineTest.REWARD,12000);r.toast(MUSIC,EngineTest.REWARD,12500);
        eq(r.tick(EngineTest.page(),12500),NONE,"receipt");eq(r.pieces,1,"reward once");
        eq(r.state,NEXT,"reward confirmed");
        Engine again=restore(r.progress(),13500);
        eq(again.pieces,1,"preserve previously confirmed puzzle");
        eq(again.rounds,1,"preserve used rounds");eq(again.state,NAVIGATE,"no pending credit");
        Engine.Screen stale=EngineTest.music(EngineTest.PAGE+" "+EngineTest.REWARD,true,true,false,false);
        eq(again.tick(stale,14000),NONE,"old receipt must disappear");
        eq(again.tick(stale,14500),NONE,"do not reopen an ad under an old receipt");
        eq(again.pieces,1,"old success label cannot be credited to a new attempt");
        eq(again.tick(EngineTest.page(),15000),OPEN_AD,"old receipt gone");
        r=restore(saved,15000);
        for(long t=15500;t<=19500;t+=500)eq(r.tick(EngineTest.page(),t),NONE,"recheck without receipt");
        eq(r.pieces,0,"no fabricated puzzle");eq(r.tick(EngineTest.page(),22000),OPEN_AD,"resume remaining rounds");
        eq(r.rounds,2,"new round counted");
        r=restore(start(false,1).progress(),12000);
        for(long t=13000;t<17000;t+=500)eq(r.tick(EngineTest.page(),t),NONE,"last round review");
        eq(r.tick(EngineTest.page(),17000),STOP,"never exceed user's cap");
        e=MinutesTest.begin(4,"00分00秒");e.tick(MinutesTest.panel(30,true),2000);
        e.tick(ext(JD),2400);e.tick(MinutesTest.panel(60,true),3000);
        r=restore(e.progress(),9000);
        eq(r.tick(MinutesTest.panel(60,true),9500),NONE,"one fresh reading");
        eq(r.earnedMinutes,0,"unconfirmed candidate discarded");
        eq(r.tick(MinutesTest.panel(60,true),10200),NONE,"second reading");
        eq(r.earnedMinutes,30,"real change accepted");eq(r.state,MINUTE_PANEL,"next stage");
        eq(r.tick(MinutesTest.panel(60,true),11000),OPEN_MINUTE_CARD,"open second card");
        Engine last=restore(r.progress(),16000);
        eq(last.earnedMinutes,30,"30 not lost");
        String popup="恭喜获得60分钟免费听 升级90分钟免费听";
        Engine.Screen paid=MinutesTest.page("无法读取",false,true,popup);
        eq(last.tick(paid,16500),NONE,"one 60 receipt");
        eq(last.tick(paid,17400),DISMISS_MINUTE_UPGRADE,"confirmed second stage");
        eq(last.earnedMinutes,90,"correct cumulative minutes");
        eq(last.minuteClaims,2,"two claims");
    }
    public static void main(String[] args){
        redirects();optionalProtection();recovery();
        System.out.println("PASS: "+checks+" JD, browser, interruption and manual resume assertions");
    }
}
