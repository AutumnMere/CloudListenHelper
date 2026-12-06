package dev.cloudlisten.helper;

import static dev.cloudlisten.helper.Engine.Action.*;
import static dev.cloudlisten.helper.Engine.State.*;

/** Manual transcription of the user-provided 27.421s screen recording, NOT an OCR/device test.
 * Screen package names are inferred from visible app identity. Button flags are manually annotated.
 * The recorded user's taps and delays are not produced by the engine; this is an open-loop replay. */
public final class RecordingReplayTest {
    static int checks;
    static void eq(Object expected, Object got, String context) {
        checks++;
        if (!expected.equals(got)) throw new AssertionError(context+": expected="+expected+", actual="+got);
    }
    static Engine.Screen m(String s,boolean entry,boolean jump,boolean close){return new Engine.Screen(Rules.MUSIC,s,false,entry,jump,close);}
    static final Engine.Screen PAGE=m("免费听时长剩余 00分00秒 拼图得24小时免费听 每日可完成2次 看视频，点亮拼图",true,false,false);
    static final Engine.Screen AD=m("点击后停留8秒，领取权益 点击跳转APP停留8秒 可获得权益 进入落地页查看详情",false,true,true);
    static final Engine.Screen TAO=new Engine.Screen("com.taobao.taobao","",false,false,false,false);
    static final Engine.Screen SYS=new Engine.Screen("com.android.systemui","",false,false,false,false);
    static final Engine.Screen PROMPT=m("淘宝 了解更多 活动专享",false,false,true);
    static final Engine.Screen REWARD=m("免费听时长剩余 00分00秒 拼图得24小时免费听 看视频，点亮拼图 恭喜您已成功解锁拼图",true,false,false);
    static void step(Engine e,int sec,Engine.Screen s,Engine.Action expected) {
        Engine.Action a=e.tick(s,1000+sec*1000L);
        eq(expected,a,"t="+sec+"s");
        System.out.printf("%02ds %-14s %-14s pieces=%d%n",sec,e.state,a,e.pieces);
    }
    static void replay(boolean secondPopup) {
        Engine e=new Engine(8);e.start(1000);
        step(e,0,PAGE,OPEN_AD);step(e,1,PAGE,NONE);step(e,2,PAGE,NONE);
        step(e,3,m("正在加载",false,false,false),NONE);
        step(e,4,AD,JUMP);step(e,5,AD,NONE);
        for(int t=6;t<=21;t++)step(e,t,TAO,(t==16||t==21)?RETURN_MUSIC:NONE);
        step(e,22,SYS,NONE);
        step(e,23,secondPopup?PROMPT:AD,CLOSE_AD);
        step(e,24,PAGE,NONE);
        step(e,25,REWARD,NONE);eq(1,e.pieces,"first confirmed piece");
        step(e,26,REWARD,NONE);step(e,27,REWARD,NONE);eq(1,e.pieces,"duplicate reward text");
        eq(NEXT,e.state,"final recording state");
    }
    public static void main(String[] args){
        replay(false);replay(true);
        // The following is a synthetic negative case, not present in the recording.
        eq(false,Rules.pieceReward(Rules.norm("未成功解锁拼图，请重试")),"negative reward text");
        eq(false,Rules.pieceReward(Rules.norm("尚未成功解锁拼图")),"negative reward text 2");
        eq(false,Rules.pieceReward(Rules.norm("如果成功解锁拼图即可免费听")),"conditional reward");
        eq(false,Rules.pieceReward(Rules.norm("成功解锁拼图后可领取奖励")),"instruction not a reward");
        eq(true,Rules.pieceReward(Rules.norm("恭喜您已成功解锁拼图")),"actual recorded text");
        Engine e=new Engine(1);e.start(1000);e.tick(PAGE,1000);
        e.toast(Rules.MUSIC,"未成功解锁拼图，请重试",2000);
        eq(0,e.pieces,"negative toast cannot increase count");
        eq(LOAD_AD,e.state,"negative toast cannot advance task");
        System.out.println("PASS: "+checks+" replay/regression assertions");
    }
}
