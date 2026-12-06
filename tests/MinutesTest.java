package dev.cloudlisten.helper;

import java.util.List;
import static dev.cloudlisten.helper.Engine.Action.*;
import static dev.cloudlisten.helper.Engine.State.*;
public final class MinutesTest {
    static int checks;
    static void eq(Object got,Object expected,String name){checks++;if(!expected.equals(got))throw new AssertionError(name+": expected="+expected+" actual="+got);}
    static Engine.Screen page(String timer,boolean puzzle,boolean minutes,String extra){
        String text="免费听时长剩余 "+timer+" 拼图得24小时免费听 每日可完成2次 "+(minutes?"领30分钟 ":"")+(puzzle?"看视频点亮拼图 ":"")+extra;
        return new Engine.Screen(Rules.MUSIC,text,true,puzzle,false,false,true,true,false,false,false,false,minutes,Rules.remainingSeconds(text));
    }
    static Engine.Screen panel(int amount,boolean available){
        String text="看广告 免费听 +30分钟 +60分钟 看第1个广告 看第2个广告 点击后停留8秒 +"+amount+"分钟 看广告 免费听";
        return new Engine.Screen(Rules.MUSIC,text,false,false,false,false,false,false,false,false,false,false,false,-1,amount,8,available);
    }
    static Engine.Screen external(){return EngineTest.ext("com.taobao.taobao");}
    static Engine begin(int max,String timer){
        Engine e=new Engine(max,Engine.Mode.MINUTES);e.start(1000);
        eq(e.tick(page(timer,true,true,""),1500),OPEN_MINUTES,"open panel");
        eq(e.rounds,0,"opening is not an ad");
        eq(e.state,MINUTE_PANEL,"panel state");return e;
    }
    static long watch(Engine e,long start){
        eq(e.tick(external(),start),NONE,"external starts");
        for(long n=start+500;n<start+10000;n+=500)eq(e.tick(external(),n),NONE,"real continuous dwell");
        eq(e.tick(external(),start+10000),RETURN_MUSIC,"return after dwell");
        return start+10000;
    }
    static NavGeometry.Token t(String s,int x,int y,int w,int h,double sx,double sy){
        return new NavGeometry.Token(s,(int)((x-w/2)*sx),(int)((y-h/2)*sy),(int)((x+w/2)*sx),(int)((y+h/2)*sy));
    }
    public static void main(String[] args){
        eq(Rules.remainingSeconds("免费听时长剩余 00分00秒"),0,"zero");
        eq(Rules.remainingSeconds("免费听时长剩余 30分00秒"),1800,"30 min");
        eq(Rules.remainingSeconds("免费听时长剩余 1小时29分42秒"),5382,"hours");
        eq(Rules.remainingSeconds("免费听时长剩余 01天22时44分"),168240,"recording baseline");
        eq(Rules.remainingSeconds("免费听时长剩余 02天00时13分"),173580,"recording final");
        eq(Rules.remainingSeconds("免费听时长剩余 01天22时"),-1,"incomplete day");
        eq(Rules.remainingSeconds("免费听时长剩余 领30分钟"),-1,"not button");
        eq(Rules.remainingSeconds("免费听时长剩余 00分99秒"),-1,"invalid");
        eq(Rules.puzzleDailyLimit(Rules.norm("每日可完成2次")),false,"description not cap");
        eq(Rules.puzzleDailyLimit(Rules.norm("已全部点亮，明天再来")),true,"observed cap");
        eq(Rules.cardDwell("点击后停留8秒"),8,"card dwell");
        eq(Rules.cardDwell("点击后停留8秒 +30分钟"),8,"merged card label");
        eq(Rules.minutePanel("看广告 免费听 看第1个广告 看第2个广告"),true,"panel");
        eq(Rules.minutePanel("广告 看广告免费听"),false,"not isolated title");
        Engine e=begin(8,"01天22时44分");
        eq(e.tick(panel(30,false),2500),NONE,"wait actual card button");
        eq(e.tick(panel(30,true),3000),OPEN_MINUTE_CARD,"first card");
        eq(e.rounds,1,"first ad");
        long n=watch(e,4000);
        eq(e.tick(panel(30,true),n+500),NONE,"stale original stage");
        eq(e.minuteClaims,0,"no receipt");
        eq(e.tick(panel(60,true),n+1500),NONE,"stage changes");
        eq(e.tick(panel(60,true),n+2500),NONE,"first confirmed");
        eq(e.minuteClaims,1,"one receipt");
        eq(e.earnedMinutes,30,"first 30");
        eq(e.state,MINUTE_PANEL,"stay in panel");
        eq(e.tick(panel(30,true),n+3000),NONE,"do not repeat stale first card");
        eq(e.tick(panel(60,true),n+3500),OPEN_MINUTE_CARD,"second card");
        eq(e.rounds,2,"second ad");
        n=watch(e,n+4500);
        String popup="恭喜获得60分钟免费听 看视频得更多 点击一下升级90分钟免费听";
        eq(e.tick(page("02天00时13分",false,true,popup),n+500),NONE,"first balance observation");
        eq(e.tick(page("02天00时13分",false,true,popup),n+1500),DISMISS_MINUTE_UPGRADE,"dismiss optional upsell");
        eq(e.earnedMinutes,90,"90 received");
        eq(e.minuteClaims,2,"two ads confirmed");
        eq(e.tick(page("02天00时13分",false,true,popup),n+2000),NONE,"do not double dismiss");
        eq(e.tick(page("02天00时13分",false,true,""),n+2500),NONE,"home");
        eq(e.state,NEXT,"next group");
        eq(e.tick(page("02天00时13分",false,true,""),n+5500),OPEN_MINUTES,"reopen after two ads");
        eq(e.rounds,2,"opening another group not counted");
        e=begin(1,"00分00秒");eq(e.tick(panel(30,true),2500),OPEN_MINUTE_CARD,"one ad limit");
        n=watch(e,3000);eq(e.tick(panel(60,true),n+500),NONE,"stage change");
        eq(e.tick(panel(60,true),n+1500),STOP,"stop after one ad");
        eq(e.earnedMinutes,30,"one earned");
        e=begin(8,"00分00秒");eq(e.tick(panel(60,true),2500),OPEN_MINUTE_CARD,"resume partially completed panel");
        n=watch(e,3000);eq(e.tick(page("60分00秒",true,true,""),n+500),NONE,"first check");
        eq(e.tick(page("59分59秒",true,true,""),n+1500),NONE,"second check");
        eq(e.earnedMinutes,60,"only current 60 counted");
        e=begin(8,"00分00秒");eq(e.tick(panel(30,true),2500),OPEN_MINUTE_CARD,"first");
        n=watch(e,3000);eq(e.tick(page("99分00秒",true,true,""),n+500),NONE,"implausible amount");
        eq(e.tick(page("99分00秒",true,true,""),n+1500),NONE,"implausible repeated");
        eq(e.earnedMinutes,0,"false positive blocked");
        eq(e.tick(page("99分00秒",true,true,""),n+18000),STOP,"unconfirmed reward stops");
        e=new Engine(8,Engine.Mode.AUTO);e.start(1000);
        eq(e.tick(page("01天22时44分",false,true,"已全部点亮，明天再来"),1500),OPEN_MINUTES,"observed puzzle limit fallback");
        e=new Engine(8,Engine.Mode.MINUTES);e.start(1000);
        eq(e.tick(page("无法读取",true,true,""),1500),NONE,"no timer no launch");
        eq(e.tick(page("00分00秒",true,false,"30分钟领取次数已用完"),2500),STOP,"minute cap");
        for(int[] size:new int[][]{{576,1280},{360,780},{720,1600},{1080,1920},{768,1024}}){
            double x=size[0]/576.0,y=size[1]/1280.0;
            var tokens=List.of(t("看广告免费听",204,146,365,55,x,y),
                t("点击后停留8秒",148,434,175,25,x,y),
                t("+30分钟",456,434,110,30,x,y),
                t("看广告免费听",288,930,164,28,x,y),
                t("点击后停留8秒",150,1065,175,25,x,y),t("+30分钟",456,1065,110,30,x,y));
            var card=MinuteGeometry.choose(tokens,size[0],size[1]);
            eq(card.amount,30,"card amount "+size[0]);eq(card.dwell,8,"dwell "+size[0]);eq(card.button,3,"title not button "+size[0]);
        }
        var falseButton=MinuteGeometry.choose(List.of(t("看广告免费听",204,146,365,55,1,1),t("点击后停留8秒",148,434,175,25,1,1),t("+30分钟",456,434,110,30,1,1)),576,1280);
        eq(falseButton.button,-1,"no click on title");
        // Screenshot regression: receipt exists without a visible balance or
        // "已到账" label, and lower advertising close icon is not the modal close.
        eq(Rules.minuteUpgradePopup("恭喜获得60分钟免费听 看视频得更多 点击一下 升级90分钟免费听"),true,"actual modal");
        eq(Rules.minuteUpgradePopup("看视频得更多 升级90分钟免费听"),false,"upsell alone");
        for(int[] size:new int[][]{{832,1850},{360,780},{1080,1920},{768,1024}}){
            double x=size[0]/576.0,y=size[1]/1280.0;
            var popupTokens=List.of(t("恭喜获得60分钟免费听",288,638,328,30,x,y),
                t("×",504,626,34,34,x,y),t("×",537,1108,21,21,x,y));
            eq(MinuteGeometry.upgradeClose(popupTokens,size[0],size[1]),1,"top right close "+size[0]);
        }
        e=begin(8,"02天04时54分");eq(e.tick(panel(60,true),2500),OPEN_MINUTE_CARD,"start second");
        n=watch(e,3000);
        var receipt=page("无法读取",false,true,popup);
        eq(e.tick(receipt,n+500),NONE,"receipt first observation");
        eq(e.tick(receipt,n+1500),DISMISS_MINUTE_UPGRADE,"receipt without balance");
        eq(e.earnedMinutes,60,"receipt counted once");
        eq(e.tick(receipt,n+2500),NONE,"dismiss debounce");
        eq(e.tick(receipt,n+5500),DISMISS_MINUTE_UPGRADE,"bounded close retry");
        eq(e.earnedMinutes,60,"retry never duplicates");
        eq(e.tick(page("02天05时54分",false,true,""),n+6500),NONE,"receipt closed");
        eq(e.state,NEXT,"resume after close");
        // Synthetic cross: dark circular disc with four bright diagonal arms.
        // The lower advertisement close is outside the search region.
        PopupCloseDetector.Pixels pixels=(x,y)->{
            int dx=x-805,dy=y-1000;
            if(dx*dx+dy*dy<=32*32){
                if(Math.abs(Math.abs(dx)-Math.abs(dy))<=3&&Math.abs(dx)<=14&&Math.abs(dy)<=14)return 0xfffefefe;
                return 0xffd0c4c4;
            }
            return 0xfffcecec;
        };
        var hit=PopupCloseDetector.find(921,2048,200,998,724,1045,pixels);
        eq(hit!=null,true,"visual close detected");
        eq(Math.abs(hit.x-805)<8&&Math.abs(hit.y-1000)<8,true,"visual center");
        eq(PopupCloseDetector.find(921,2048,200,998,724,1045,(x,y)->0xfffcecec)==null,true,"blank background never tapped");
        System.out.println("PASS: "+checks+" two-stage minute-panel and reward assertions");
    }
}
