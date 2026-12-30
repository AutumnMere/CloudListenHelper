package dev.cloudlisten.helper;

import java.util.ArrayList;
import java.util.List;
import static dev.cloudlisten.helper.Engine.Action.*;
import static dev.cloudlisten.helper.NavigationTest.*;

public final class StableNavigationTest {
    static int checks;
    static void check(boolean ok,String message){
        checks++;
        if(!ok)throw new AssertionError(message);
    }
    static NavigationProbe.Result scan(NavigationProbe p,List<NavGeometry.Token> labels,long epoch,long time,boolean ocr,long pairStart){
        return p.inspect(labels,576,1280,epoch,time,ocr,pairStart);
    }
    static Engine.Action step(Engine engine,NavigationProbe.Result result,long now){
        return engine.tick(nav("首页 推荐 音乐",result.tab>=0,false,result.home>=0,result.canSwipe,false,result.waiting),now);
    }
    static List<NavGeometry.Token> rowWith(String name,int x,int w,int h,boolean selected,boolean ocr){
        List<NavGeometry.Token> row=shifted();
        row.set(4,new NavGeometry.Token(name,x-w/2,109-h/2,x+w/2,109+h/2,selected,ocr));
        return row;
    }
    public static void main(String[] args){
        for(String label:new String[]{"免费听，按钮","免费听，标签，未选中","免费听，未选中，选项卡","免费听，标签页","免费听"}){
            List<NavGeometry.Token> row=rowWith(label,456,88,92,false,false);
            NavigationProbe p=new NavigationProbe();
            for(int width:new int[]{360,480,576,720,1080,1440}){
                int height=Math.round(width*20f/9);
                var labels=scale(row,width/576.,height/1280.);
                var first=p.inspect(labels,width,height,9,1000,true,-1);
                check(first.tab==4&&first.waiting,"wait for layout "+label+" "+width);
                var next=p.inspect(labels,width,height,9,1450,true,-1);
                check(next.tab==4&&!next.waiting,"use visible tree target "+label+" "+width);
            }
        }
        for(String name:new String[]{"免费听推荐","今日免费听","免费听时长剩余","免费听2天","免费听广告按钮","免费听，按钮，推荐","免"}){
            check(!NavGeometry.knownNavWord(name),"not a tab "+name);
        }
        var rec=recommended();
        rec.set(7,t("首页，标签，未选中",72,1201,112,90));
        check(NavGeometry.home(rec,576,1280).equals(List.of(7)),"full bottom button");
        var left=new ArrayList<>(List.of(t("免费听，按钮",102,109,78,35),t("听书",230,109,45,25),t("音乐",340,109,45,25)));
        check(NavGeometry.top(left,576,1280).targets.equals(List.of(0)),"tab before both anchors");
        check(NavGeometry.top(rowWith("免费听",470,12,26,false,false),576,1280).targets.isEmpty(),"side sliver");
        check(NavGeometry.top(rowWith("免费听",518,70,26,false,false),576,1280).targets.isEmpty(),"search area");
        var duplicate=rowWith("免费听，按钮",456,90,84,false,false);
        duplicate.add(new NavGeometry.Token("免费听",422,95,490,121,false,true));
        NavigationProbe probe=new NavigationProbe();
        check(scan(probe,duplicate,1,1000,true,700).tab==4,"prefer node to OCR at same center");
        duplicate.add(t("免费听",146,109,54,26));
        var conflict=scan(probe,duplicate,1,1500,true,800);
        check(conflict.waiting&&conflict.tab<0&&!conflict.canSwipe,"conflicting centers");
        probe=new NavigationProbe();
        Engine engine=new Engine(2);engine.start(1000);
        check(step(engine,scan(probe,rec,1,1400,true,-1),1400)==NONE,"no immediate movement");
        check(step(engine,scan(probe,rec,1,2000,true,1000),2000)==NONE,"old OCR pair");
        var target=rowWith("免费听",456,72,26,false,true);
        check(step(engine,scan(probe,target,1,2900,true,1410),2900)==NONE,"newly visible");
        check(step(engine,scan(probe,target,1,3350,true,1410),3350)==OPEN_TAB,"OCR completes before swipe");
        for(long t=3800;t<12000;t+=550){
            check(engine.tick(nav("免费听时长剩余",false,false,true,true,false,false),t)==NONE,"partial page "+t);
        }
        check(engine.tick(EngineTest.page(),12200)==OPEN_AD,"late verified entry opens");
        probe=new NavigationProbe();
        for(boolean useOcr:new boolean[]{true,false}){
            long epoch=useOcr?1:2;
            check(scan(probe,rec,epoch,1000,useOcr,-1).waiting,"new window");
            check(scan(probe,rec,epoch,1450,useOcr,-1).waiting==useOcr,"OCR opt out");
            check(scan(probe,rec,epoch,2600,useOcr,-1).waiting==useOcr,"OCR unavailable");
            check(!scan(probe,rec,epoch,4100,useOcr,-1).waiting,"bounded timeout");
        }
        probe=new NavigationProbe();
        engine.start(500);
        for(int i=0;i<3;i++){
            long time=1000+2000*i;
            var layout=scan(probe,rec,i+1,time,false,-1);
            check(step(engine,layout,time)==NONE,"settle after swipe "+i);
            layout=scan(probe,rec,i+1,time+450,false,-1);
            check(step(engine,layout,time+450)==(i<2?REVEAL_TAB:OPEN_HOME),"edge recovery "+i);
            if(i<2)probe.afterSwipe(layout.row,i+2);
        }
        check(step(engine,scan(probe,target,4,7000,false,-1),7000)==NONE,"recenter settling");
        check(step(engine,scan(probe,target,4,7450,false,-1),7450)==OPEN_TAB,"found after home");
        check(engine.tick(EngineTest.page(),8200)==OPEN_AD,"confirmed after recovery");
        for(boolean selected:new boolean[]{true,false}){
            var selectedTab=rowWith(selected?"免费听":"免费听，已选中，标签",456,80,26,selected,false);
            probe=new NavigationProbe();
            for(long time=1000;time<9000;time+=500){
                check(scan(probe,selectedTab,2,time,false,-1).waiting,"selected tab loading");
            }
            check(!scan(probe,selectedTab,2,9100,false,-1).waiting,"bounded selection wait");
        }
        probe=new NavigationProbe();
        check(scan(probe,shifted(),7,1000,false,-1).waiting,"first frame");
        check(scan(probe,rowWith("免费听",432,72,26,false,false),7,1450,false,-1).waiting,"tab moving");
        check(!scan(probe,rowWith("免费听",430,72,26,false,false),7,1900,false,-1).waiting,"jitter tolerated");
        check(scan(probe,rowWith("免费听",430,72,26,false,false),8,2350,false,-1).waiting,"window changed");
        engine.start(500);
        var tab=nav("免费听",true,false,true,true,false,false);
        for(int i=0;i<3;i++){
            check(engine.tick(tab,1000+4000*i)==OPEN_TAB,"check tap "+i);
            check(engine.retryingTab()==(i!=0),"switch strategy after missed click "+i);
        }
        check(engine.tick(tab,13000)==OPEN_HOME,"recenter after missed taps");
        check(!engine.retryingTab(),"never redirect the tab retry to home");
        check(engine.tick(tab,15000)==OPEN_TAB,"one last retry after home");
        for(long t=19500;t<69000;t+=2000)check(engine.tick(tab,t)==NONE,"retry budget "+t);
        check(engine.tick(tab,71000)==STOP,"hard bound");
        engine.start(1000);
        check(engine.tick(tab,1500)==OPEN_TAB,"open before loading");
        check(engine.tick(nav("推荐 音乐",false,false,true,true,false,false),5500)==NONE,"no swipe mid-transition");
        check(engine.tick(nav("推荐 音乐",false,false,true,true,false,false),8500)==REVEAL_TAB,"resume after transition");
        engine.start(1000);
        var spinner=nav("加载中",true,false,true,true,false,false);
        check(engine.tick(spinner,1500)==NONE,"spinner grace");
        check(engine.tick(spinner,6500)==OPEN_TAB,"unrelated spinner does not block forever");
        check(engine.tick(nav("拼图得24小时免费听",false,true,true,true,false,false),8000)==NONE,"single marker cannot start");
        check(engine.tick(nav("拼图得24小时免费听",false,true,true,true,false,false),20000)==NONE,"do not swipe on partial content");
        check(engine.tick(EngineTest.page(),21000)==OPEN_AD,"real page later");
        engine.start(1000);
        long frameTime=1500;
        for(String cover:new String[]{"广告 跳过4","点击或扭动手机","摇一摇 跳过"}){
            check(engine.tick(nav(cover+" 推荐 音乐",true,false,true,true,false,false),frameTime+=500)==NONE,"obscured tab");
            check(engine.tick(nav(cover+EngineTest.PAGE,true,true,true,true,false,false),frameTime+=500)==NONE,"obscured task");
            check(engine.rounds==0,"no round spent");
        }
        check(engine.tick(EngineTest.page(),7000)==OPEN_AD,"resume after splash");
        engine.start(1000);
        check(engine.tick(EngineTest.page(),73000)==STOP,"late page cannot beat timeout");
        System.out.println("PASS: "+checks+" stable navigation, delayed OCR, partial page and retry assertions");
    }
}
