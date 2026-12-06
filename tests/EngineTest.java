package dev.cloudlisten.helper;

import static dev.cloudlisten.helper.Engine.Action.*;
import static dev.cloudlisten.helper.Engine.State.*;

public final class EngineTest {
    static final String MUSIC=Rules.MUSIC, TAO="com.taobao.taobao", SYS="com.android.systemui";
    static final String PAGE="免费听时长剩余 00分00秒 拼图得24小时免费听 每日可完成2次 看视频，点亮拼图";
    static final String AD="点击后停留8秒，领取权益 点击跳转APP停留8秒 可获得权益 进入落地页查看详情";
    static final String REWARD="恭喜您已成功解锁拼图";
    static int checks=0;
    static Engine.Screen music(String text,boolean tab,boolean entry,boolean jump,boolean close){return new Engine.Screen(MUSIC,text,tab,entry,jump,close);}
    static Engine.Screen ext(String pkg){return new Engine.Screen(pkg,"",false,false,false,false);}
    static Engine.Screen page(){return music(PAGE,true,true,false,false);}
    static Engine.Screen ad(){return music(AD,false,false,true,true);}
    static Engine.Screen returned(){return music("广告 了解更多 ×",false,false,false,true);}
    static void eq(Object got,Object expected){checks++;if(!got.equals(expected))throw new AssertionError("got "+got+", expected "+expected);}
    static Engine start(int max){Engine e=new Engine(max);e.start(1000);eq(e.tick(page(),1500),OPEN_AD);eq(e.state,LOAD_AD);return e;}
    static Engine jump(int max){Engine e=start(max);eq(e.tick(ad(),2000),JUMP);eq(e.tick(ext(TAO),2500),NONE);eq(e.state,EXTERNAL);return e;}
    static void dwell(Engine e,long first,long last){for(long t=first;t<last;t+=500)eq(e.tick(ext(TAO),t),NONE);eq(e.tick(ext(TAO),last),RETURN_MUSIC);}
    public static void main(String[] args){
        eq(Rules.dwellSeconds(Rules.norm(AD)),8);eq(Rules.dwellSeconds(Rules.norm("点击跳转APP停留15秒，可获得权益")),15);eq(Rules.dwellSeconds(Rules.norm("点击后停留12秒，领取权益")),12);eq(Rules.dwellSeconds(Rules.norm("点击后停留2秒，领取权益")),0);eq(Rules.dwellSeconds(Rules.norm("点击后停留150秒，领取权益")),0);eq(Rules.dwellSeconds(Rules.norm("点击后停留8秒")),0);
        eq(Rules.goal(Rules.norm(PAGE)),false);eq(Rules.goal(Rules.norm(PAGE.replace("00分00秒","23小时59分"))),true);eq(Rules.goal(Rules.norm("每日可完成2次")),false);eq(Rules.goal(Rules.norm("已获得24小时免费听")),true);eq(Rules.pieceReward(Rules.norm(REWARD)),true);eq(Rules.pieceReward(Rules.norm("获得权益")),false);
        Engine e=jump(8);dwell(e,3000,12500);eq(e.state,RETURN_AD);eq(e.tick(returned(),13000),NONE);eq(e.tick(returned(),15000),CLOSE_AD);e.toast(MUSIC,REWARD,15500);e.toast(MUSIC,REWARD,15550);eq(e.pieces,1);eq(e.tick(page(),16000),NONE);eq(e.state,WAIT_REWARD);eq(e.tick(page(),16500),NONE);eq(e.state,NEXT);eq(e.tick(page(),19000),OPEN_AD);eq(e.rounds,2);
        e=jump(8);eq(e.tick(ext(TAO),3000),NONE);eq(e.tick(page(),3500),STOP);eq(e.state,PAUSED);eq(e.pieces,0);
        e=jump(8);eq(e.tick(ext(TAO),3000),NONE);eq(e.tick(ext(SYS),3500),NONE);eq(e.tick(ext(TAO),4000),NONE);for(long t=4500;t<14000;t+=500)eq(e.tick(ext(TAO),t),NONE);eq(e.tick(ext(TAO),14000),RETURN_MUSIC);
        e=jump(8);eq(e.tick(ext(TAO),20000),NONE);eq(e.state,EXTERNAL); // long scheduling pause resets timer
        e=jump(8);eq(e.tick(ext("com.other.app"),3000),NONE);eq(e.state,EXTERNAL);eq(e.tick(ext("com.other.app"),3500),NONE);
        e=start(8);eq(e.tick(ext(TAO),2000),NONE);eq(e.tick(ext(TAO),4500),RETURN_MUSIC);eq(e.state,RETURN_AD);
        e=start(8);eq(e.tick(music("广告 正在播放 还剩15秒",false,false,false,true),2000),NONE);eq(e.tick(music("广告 奖励已获得 关闭",false,false,false,true),3000),CLOSE_AD);e.toast("com.other.app",REWARD,3500);eq(e.pieces,0);eq(e.tick(page(),4000),NONE);eq(e.tick(page(),20000),STOP);eq(e.pieces,0);
        e=start(1);e.toast(MUSIC,REWARD,3000);eq(e.tick(page(),3500),NONE);eq(e.state,NEXT);eq(e.tick(page(),6500),STOP);eq(e.rounds,1);
        e=start(8);eq(e.tick(music("免费听时长剩余 23小时59分 拼图得24小时免费听",false,false,false,false),3000),STOP);eq(e.state,DONE);
        e=new Engine(8);e.start(1000);eq(e.tick(music("首页 免费听",true,false,false,false),1500),OPEN_TAB);eq(e.tick(music("首页 免费听",true,false,false,false),2000),NONE);eq(e.tick(page(),3000),OPEN_AD);
        e=start(8);e.actionFailed(OPEN_AD,2000);eq(e.state,PAUSED);eq(e.tick(page(),3000),NONE);
        e=start(8);eq(e.tick(music("无法识别",false,false,false,false),110000),STOP);
        System.out.println("PASS: "+checks+" assertions (rules, navigation, video reward, dwell continuity, duplicate toast, stop conditions)");
    }
}
