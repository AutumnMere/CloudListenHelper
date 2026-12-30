package dev.cloudlisten.helper;

import static dev.cloudlisten.helper.Engine.Action.*;
import java.io.File;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;

/** Local regressions for false positives, window changes, and data minimization. */
public final class SafetyTest {
    static int checks;
    static void check(boolean b,String why){
        checks++;if(!b)throw new AssertionError(why);
    }
    static String attr(Element e,String key){
        return e.getAttributeNS("http://schemas.android.com/apk/res/android",key);
    }
    static Element xml(String name)throws Exception{
        DocumentBuilderFactory f=DocumentBuilderFactory.newInstance();f.setNamespaceAware(true);
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);
        return f.newDocumentBuilder().parse(new File("app/src/main/"+name)).getDocumentElement();
    }
    public static void main(String[] args)throws Exception{
        Element manifest=xml("AndroidManifest.xml");
        Element app=(Element)manifest.getElementsByTagName("application").item(0);
        Element service=(Element)manifest.getElementsByTagName("service").item(0);
        check("false".equals(attr(app,"allowBackup")),"no backup");
        check("false".equals(attr(app,"usesCleartextTraffic")),"no cleartext");
        check("android.permission.BIND_ACCESSIBILITY_SERVICE".equals(attr(service,"permission")),"system binding only");
        check(manifest.getElementsByTagName("receiver").getLength()==0,"no auto-start receivers");
        var permissions=manifest.getElementsByTagName("uses-permission");
        for(int i=0;i<permissions.getLength();i++){
            Element p=(Element)permissions.item(i);
            check("remove".equals(p.getAttributeNS("http://schemas.android.com/tools","node")),"no new requested permissions");
        }
        Element config=xml("res/xml/listen_service.xml");
        check(Rules.MUSIC.equals(attr(config,"packageNames")),"events restricted to NetEase");
        check("typeNotificationStateChanged".equals(attr(config,"accessibilityEventTypes")),"no global window feed");
        check(!attr(config,"accessibilityFlags").contains("flagRetrieveInteractiveWindows"),"no multiwindow scanning");
        check("false".equals(attr(config,"isAccessibilityTool")),"transparent service classification");
        for(String s:new String[]{"如果已成功解锁拼图，可在活动页查看","若您已成功解锁拼图","您是否已成功解锁拼图",
            "已成功解锁拼图？","示例：恭喜您已成功解锁拼图","无法确认已成功解锁拼图","已成功解锁拼图即可继续"}){
            check(!Rules.pieceReward(Rules.norm(s)),s);
            Engine e=EngineTest.start(1);e.toast(Rules.MUSIC,s,2000);
            check(e.pieces==0,"conditional notification");
        }
        for(String s:new String[]{"不可关闭广告","观看结束后可关闭广告","观看后即可关闭广告","还有10秒可关闭广告",
                "任务未完成，奖励未到账","若已获得奖励","示例：奖励已发放"}){
            check(!Rules.adReward(Rules.norm(s)),s);
            Engine e=EngineTest.start(1);
            check(e.tick(EngineTest.music(s,false,false,false,true),2000)==NONE,"no early close");
        }
        check(!Rules.minuteUpgradePopup("示例：恭喜获得60分钟免费听，可升级90分钟免费听"),"example receipt");
        check(Rules.adReward("奖励已获得可关闭广告"),"positive ad completion");
        check(Rules.pieceReward("恭喜您已成功解锁拼图"),"positive puzzle confirmation");
        Engine pending=EngineTest.start(2);
        pending.toast(Rules.MUSIC,"我的消息 恭喜您已成功解锁拼图",2500);
        check(pending.pieces==0,"unrelated notification text does not qualify");
        pending.tick(EngineTest.music("广告 恭喜您已成功解锁拼图",false,false,false,true),3000);
        check(pending.pieces==0,"text shown only inside an ad is not proof of a receipt");
        String pkg=Rules.MUSIC;
        check(Rules.sameWindow(pkg,42,pkg,42),"stable window");
        check(!Rules.sameWindow(pkg,42,pkg,43),"window changed within same application");
        check(!Rules.sameWindow(pkg,42,"com.vivo.browser",42),"browser appeared");
        check(!Rules.sameWindow(pkg,-1,pkg,-1),"missing id");
        check(!Rules.sameWindow(pkg,42,null,42),"missing package");
        check(Rules.ocrPair(3500,7,7,1000,7,2200),"fresh separate frames");
        check(!Rules.ocrPair(3500,7,7,2200,7,2200),"same image twice");
        check(!Rules.ocrPair(4000,7,7,1000,7,2200),"old image");
        check(!Rules.ocrPair(3500,7,6,1000,7,2200),"previous window");
        check(!Rules.ocrPair(3500,7,7,1000,6,2200),"late callback");
        String prompt=Rules.norm("网易云音乐想要打开京东 仅打开一次 取消");
        check(!Rules.autoOpen("com.android.systemui",prompt),"no clicks in notifications");
        check(!Rules.autoOpen("com.vivo.appfilter","其他应用发来消息"+prompt),"must identify actual requester");
        check(!Rules.autoOpen("com.android.permissioncontroller",prompt+"同意关闭无障碍"),"do not change accessibility");
        check(!Rules.autoOpen("com.unknown",prompt),"unknown host");
        check(!Rules.autoOpen("com.vivo.appfilter",prompt+"允许悬浮窗"),"mixed request");
        check(Rules.autoOpen("com.vivo.appfilter","应用跳转提示"+prompt),"explicit system flow");
        String old="12-06 10:20:00 | 状态变化 | com.example.privateapp | EXTERNAL | 系统设置已启用 | 1轮/0块/0分";
        String redacted=DiagnosticPrivacy.history(old);
        check(!redacted.contains("privateapp")&&redacted.contains("其他应用"),"pre-upgrade history redacted");
        check(redacted.equals(DiagnosticPrivacy.history(redacted)),"redaction stable");
        check(DiagnosticPrivacy.history("bad | com.example.privateapp").isEmpty(),"discard malformed lines");
        check("京东".equals(DiagnosticPrivacy.label("com.jingdong.app.mall")),"JD category");
        check("浏览器".equals(DiagnosticPrivacy.label("com.vivo.browser")),"browser category");
        check("其他应用".equals(DiagnosticPrivacy.label("com.example.privateapp")),"unrelated apps hidden");
        System.out.println("PASS: "+checks+" authorization, privacy, OCR and reward safety assertions");
    }
}
