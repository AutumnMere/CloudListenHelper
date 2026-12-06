package dev.cloudlisten.helper;
import java.util.ArrayList;
import java.util.List;
import static dev.cloudlisten.helper.Engine.Action.*;

public final class NavigationTest {
    private static int checks;
    static void eq(Object got,Object expected,String name){checks++;if(!expected.equals(got))throw new AssertionError(name+": expected="+expected+" actual="+got);}
    static NavGeometry.Token t(String s,int x,int y,int w,int h){return new NavGeometry.Token(s,x-w/2,y-h/2,x+w/2,y+h/2);}
    // Manually transcribed centers/bounds from the 576x1280 recording.
    // This tests geometry with annotated labels, NOT ML Kit OCR accuracy.
    static List<NavGeometry.Token> recommended(){
        return new ArrayList<>(List.of(t("心动",110,109,46,25),t("推荐",188,109,46,25),
            t("音乐",264,109,46,25),t("梵克雅宝",362,109,97,25),t("播客",460,109,48,25),
            t("免费听",67,194,50,18),t("每日推荐",86,393,98,27),
            t("首页",72,1201,50,26),t("搜索",217,1201,50,26),t("笔记",360,1201,50,26),t("我的",505,1201,50,26)));
    }
    static List<NavGeometry.Token> shifted(){
        return new ArrayList<>(List.of(t("音乐",99,109,46,25),t("梵克雅宝",196,109,97,25),
            t("播客",292,109,48,25),t("听书",368,109,48,25),t("免费听",456,109,73,26),
            t("免费听",67,194,50,18)));
    }
    static List<NavGeometry.Token> scale(List<NavGeometry.Token> input,double x,double y){
        List<NavGeometry.Token> out=new ArrayList<>();for(var q:input)out.add(new NavGeometry.Token(q.text,(int)(q.l*x),(int)(q.t*y),(int)(q.r*x),(int)(q.b*y)));return out;
    }
    static Engine.Screen nav(String text,boolean tab,boolean entry,boolean home,boolean strip,boolean wrong,boolean loading){
        return new Engine.Screen(Rules.MUSIC,text,tab,entry,false,false,home,strip,false,false,wrong,loading);
    }
    public static void main(String[] args){
        for(int width:new int[]{360,576,720,1080,1440}){
            int height=(int)Math.round(width*1280.0/576);
            double sx=width/576.0,sy=height/1280.0;
            var rec=NavGeometry.top(scale(recommended(),sx,sy),width,height);
            eq(rec!=null,true,"recommend row "+width);eq(rec.targets.size(),0,"card badge rejected "+width);
            eq(rec.y<height*.145,true,"swipe bounded to top");
            eq(NavGeometry.home(scale(recommended(),sx,sy),width,height).size(),1,"home anchored");
            var free=NavGeometry.top(scale(shifted(),sx,sy),width,height);
            eq(free!=null,true,"shifted row");eq(free.targets,List.of(4),"only real tab selected");
        }
        eq(NavGeometry.top(List.of(t("免费听",70,194,50,18)),576,1280)==null,true,"lone badge");
        eq(NavGeometry.top(List.of(t("推荐",70,194,45,22),t("音乐",180,194,45,22),t("免费听",320,194,70,22)),576,1280)==null,true,"content labels cannot define header");
        eq(NavGeometry.top(List.of(t("音乐",110,109,45,25),t("免费听",300,109,60,25)),576,1280)==null,true,"one anchor insufficient");
        var partial=shifted();partial.set(4,t("免",490,109,20,25));
        eq(NavGeometry.top(partial,576,1280).targets.size(),0,"clipped text not tapped");
        var mixed=shifted();mixed.set(4,t("免费听",455,150,70,22));
        eq(NavGeometry.top(mixed,576,1280).targets.size(),0,"unaligned free label");
        eq(NavGeometry.home(List.of(t("首页",72,1200,50,25)),576,1280).size(),0,"unconfirmed bottom home");
        eq(Rules.wrongDailyPage(Rules.norm("默认推荐 风格推荐 播放全部")),true,"detail page");
        eq(Rules.wrongDailyPage(Rules.norm("每日推荐 推荐 音乐 免费听")),false,"home card not detail");
        eq(Rules.puzzlePage(Rules.norm("拼图得24小时免费听")),false,"single marker cannot launch");
        eq(Rules.puzzlePage(Rules.norm("免费听时长剩余 拼图得24小时免费听")),true,"both markers");
        Engine e=new Engine(8);e.start(1000);
        eq(e.tick(nav("网易云音乐 广告 跳过3",false,false,false,false,false,false),1500),NONE,"wait splash");
        eq(e.tick(nav("推荐 免费听",false,false,true,true,false,false),6000),REVEAL_TAB,"swipe anchored header");
        eq(e.tick(nav("免费听",true,false,true,true,false,false),10000),OPEN_TAB,"verified tab");
        eq(e.tick(nav("免费听 加载中",true,false,true,true,false,true),14000),NONE,"loading");
        eq(e.tick(nav("免费听时长剩余 拼图得24小时免费听",true,false,true,true,false,false),18000),NONE,"wait for entry");
        eq(e.tick(EngineTest.page(),19000),OPEN_AD,"confirmed puzzle");
        e=new Engine(8);e.start(1000);eq(e.tick(nav("默认推荐 风格推荐",false,false,false,false,true,false),2000),NAV_BACK,"recover wrong detail");
        eq(e.tick(nav("推荐 音乐",false,false,true,true,false,false),6000),REVEAL_TAB,"different strategy");
        eq(e.tick(nav("默认推荐 风格推荐",false,false,false,false,true,false),10000),NAV_BACK,"bounded recovery");
        eq(e.tick(nav("默认推荐 风格推荐",false,false,false,false,true,false),14000),STOP,"no navigation loop");
        e=new Engine(8);e.start(1000);eq(e.tick(EngineTest.page(),1500),OPEN_AD,"hot launch on puzzle");
        System.out.println("PASS: "+checks+" navigation geometry, annotated recording and recovery assertions");
    }
}
