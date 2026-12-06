package dev.cloudlisten.helper;

import static dev.cloudlisten.helper.Engine.Action.*;
import static dev.cloudlisten.helper.Engine.State.*;
public final class MinutesTest {
    static int checks;
    static void eq(Object got,Object expected,String name){checks++;if(!expected.equals(got))throw new AssertionError(name+": expected="+expected+" actual="+got);}
    static Engine.Screen page(String timer,boolean puzzle,boolean minutes,String extra){
        String text="免费听时长剩余 "+timer+" 拼图得24小时免费听 每日可完成2次 "+(minutes?"领30分钟 ":"")+(puzzle?"看视频点亮拼图 ":"")+extra;
        return new Engine.Screen(Rules.MUSIC,text,true,puzzle,false,false,true,true,false,false,false,false,minutes,Rules.remainingSeconds(text));
    }
    static Engine.Screen videoDone(){return EngineTest.music("广告 奖励已获得 关闭",false,false,false,true);}
    static Engine minutes(){Engine e=new Engine(8,Engine.Mode.MINUTES);e.start(1000);eq(e.tick(page("00分00秒",true,true,""),1500),OPEN_MINUTES,"select 30 minute task");return e;}
    public static void main(String[] args){
        eq(Rules.remainingSeconds("免费听时长剩余 00分00秒"),0,"zero");
        eq(Rules.remainingSeconds("免费听时长剩余 30分00秒"),1800,"30 min");
        eq(Rules.remainingSeconds("免费听时长剩余 1小时29分42秒"),5382,"hours");
        eq(Rules.remainingSeconds("免费听时长剩余 领30分钟"),-1,"not button");
        eq(Rules.remainingSeconds("免费听时长剩余 00分99秒"),-1,"invalid");
        eq(Rules.puzzleDailyLimit(Rules.norm("每日可完成2次")),false,"description not cap");
        eq(Rules.puzzleDailyLimit(Rules.norm("今日拼图次数已用完")),true,"explicit cap");
        Engine e=minutes();
        e.toast(Rules.MUSIC,EngineTest.REWARD,2000);eq(e.pieces,0,"unrelated piece receipt");
        eq(e.tick(videoDone(),2500),CLOSE_AD,"normal video complete");
        eq(e.tick(page("00分00秒",true,true,""),3500),NONE,"no new minutes");
        eq(e.minuteClaims,0,"not reward");
        eq(e.tick(page("30分00秒",true,true,""),4500),NONE,"first observation");
        eq(e.minuteClaims,0,"not counted once");
        eq(e.tick(page("29分59秒",true,true,""),5500),NONE,"second observation");
        eq(e.minuteClaims,1,"confirmed actual balance");
        eq(e.state,NEXT,"next");
        eq(e.tick(page("29分56秒",true,true,""),9000),OPEN_MINUTES,"another round if available");
        eq(e.tick(videoDone(),10000),CLOSE_AD,"second video");
        eq(e.tick(page("29分56秒",true,true,""),11000),NONE,"unchanged balance");
        eq(e.minuteClaims,1,"unchanged not counted");
        eq(e.tick(page("59分50秒",true,true,""),12000),NONE,"new balance");
        eq(e.tick(page("59分49秒",true,true,""),13000),NONE,"confirm second");
        eq(e.minuteClaims,2,"second");
        e=minutes();eq(e.tick(videoDone(),2500),CLOSE_AD,"video");
        eq(e.tick(page("99分00秒",true,true,""),4000),NONE,"implausible reading");
        eq(e.tick(page("99分00秒",true,true,""),5000),NONE,"implausible repeated");
        eq(e.minuteClaims,0,"false positive blocked");
        eq(e.tick(page("00分00秒",true,true,""),20000),STOP,"unconfirmed reward stops");
        e=new Engine(8,Engine.Mode.AUTO);e.start(1000);
        eq(e.tick(page("00分00秒",true,true,""),1500),OPEN_AD,"auto prefers puzzle");
        e=new Engine(8,Engine.Mode.AUTO);e.start(1000);
        eq(e.tick(page("00分00秒",false,true,"今日拼图次数已用完"),1500),OPEN_MINUTES,"explicit limit fallback");
        e=new Engine(8,Engine.Mode.MINUTES);e.start(1000);
        eq(e.tick(page("无法读取",true,true,""),1500),NONE,"no timer no launch");
        eq(e.tick(page("00分00秒",true,false,"30分钟领取次数已用完"),2500),STOP,"minute cap");
        e=new Engine(8,Engine.Mode.MINUTES);e.start(1000);
        eq(e.tick(page("23小时59分",true,true,""),1500),OPEN_MINUTES,"manual 30 min selection independent of puzzle goal");
        System.out.println("PASS: "+checks+" 30-minute reward and task mode assertions");
    }
}
