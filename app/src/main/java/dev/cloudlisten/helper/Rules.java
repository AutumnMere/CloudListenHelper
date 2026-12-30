package dev.cloudlisten.helper;

import java.util.Collection;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Conservative, locally evaluated rules. A page title is never proof of a reward. */
final class Rules {
    static final String MUSIC = "com.netease.cloudmusic";
    static final String SELF = "dev.cloudlisten.helper";
    static final String[] TAB = {"免费听"};
    static final String[] HOME = {"首页"};
    static final String[] STRIP = {"心动","推荐","音乐","梵克雅宝","播客","听书","发现"};
    static final String[] HOME_PEERS = {"搜索","笔记","我的"};
    static boolean startupAd(String text){
        return any(text,"点击或扭动手机","点击或摇动手机","摇动手机跳转","扭动手机跳转")||
                contains(text,"跳过")&&any(text,"广告","摇一摇","扭一扭","跳转至小程序");
    }
    static boolean wrongDailyPage(String joined) {
        return any(joined,"默认推荐") && any(joined,"风格推荐","历史日推","根据你的音乐口味生成");
    }
    static final String[] OPEN_ONCE = {"仅打开一次","只打开一次","仅本次打开","仅此次打开","打开一次","Just once","Open once","Only this time"};
    static final String[] LAUNCH_CONFIRM = {"仅打开一次","只打开一次","仅本次打开","仅此次打开","打开一次","Just once","Open once","Only this time","允许打开","继续打开","打开应用","打开","允许跳转","确认打开","Open"};
    static final String[] MINUTE_ENTRY = {"领30分钟","领取30分钟","领取30分钟免费听","领30分钟免费听"};
    static final String[] ENTRY = {"看视频，点亮拼图", "看视频点亮拼图"};
    static final String[] JUMP = {"进入落地页查看详情", "点击跳转APP停留8秒", "点击跳转APP", "前往APP"};
    static final String[] CLOSE = {"关闭广告", "关闭", "×", "✕", "✖", "✗", "x"};
    static final Pattern DWELL = Pattern.compile("(?:点击(?:后|跳转(?:app|应用)?)?|跳转(?:app|应用)|前往(?:app|应用)|停留)[^秒]{0,25}?停留(\\d{1,3})秒|(?:点击(?:后|跳转(?:app|应用)?)?|跳转(?:app|应用)|前往(?:app|应用))[^秒]{0,15}?(\\d{1,3})秒");
    private static final Pattern CLEAN=Pattern.compile("[\\s\\p{Z}，,。:：！!、]");
    private static final Pattern CONDITIONAL=Pattern.compile(
            "(?:如果|若|假如|示例|例如|假设|未确认|无法确认|是否|并非|尚未|没有|并未|并不代表|不代表|并不是|提示样例|文案)[^？?]{0,10}"+
            "(?:已成功解锁拼图|恭喜获得60分|已获得奖励|奖励已获得|已获得权益|奖励已发放|权益已到账|任务已完成|可关闭广告)");
    private static final Pattern DURATION = Pattern.compile("免费听时长剩余(\\d{1,3})小时");

    static String norm(String s) {
        if (s == null) return "";
        return CLEAN.matcher(s.toLowerCase(Locale.ROOT)).replaceAll("").trim();
    }
    static boolean exact(String value, String[] alternatives) {
        String n = norm(value);
        for (String v : alternatives) if (n.equals(norm(v))) return true;
        return false;
    }
    static String join(Collection<String> lines) {
        return norm(String.join("\n", lines));
    }
    static boolean contains(String joined, String value) { return joined.contains(norm(value)); }
    static boolean any(String joined, String... values) {
        for (String v: values) if (contains(joined,v)) return true;
        return false;
    }
    static int dwellSeconds(String joined) {
        // The exact prompt in the recording: 点击跳转APP停留8秒 / 点击后停留8秒，领取权益.
        if (!any(joined,"权益","奖励")) return 0;
        Matcher m = DWELL.matcher(joined);
        if (!m.find()) return 0;
        int n = Integer.parseInt(m.group(1) != null ? m.group(1) : m.group(2));
        return n >= 3 && n <= 120 ? n : 0;
    }
    static boolean puzzlePage(String joined) { return contains(joined,"免费听时长剩余") && contains(joined,"拼图得24小时免费听"); }
    private static final Pattern REMAINING = Pattern.compile("免费听时长剩余[?？]?(?:(\\d{1,3})天)?(?:(\\d{1,3})小时|(?:(\\d{1,3})时))?(?:(\\d{1,4})分(?:钟)?)?(?:(\\d{1,2})秒)?");
    static int remainingSeconds(String text) {
        Matcher m=REMAINING.matcher(norm(text));
        if(!m.find()||(m.group(1)==null&&m.group(2)==null&&m.group(3)==null&&m.group(4)==null&&m.group(5)==null))return -1;
        int d=m.group(1)==null?0:Integer.parseInt(m.group(1));
        String hour=m.group(2)!=null?m.group(2):m.group(3);
        int h=hour==null?0:Integer.parseInt(hour);
        int min=m.group(4)==null?0:Integer.parseInt(m.group(4));
        int sec=m.group(5)==null?0:Integer.parseInt(m.group(5));
        // A partial day/hour read must not be confused with a complete timer.
        if(m.group(1)!=null&&(hour==null||m.group(4)==null||h>=24))return -1;
        if(sec>=60||(hour!=null&&min>=60))return -1;
        return d*86400+h*3600+min*60+sec;
    }
    static final String[] MINUTE_CARD_BUTTON={"看广告免费听","看广告，免费听"};
    private static final Pattern CARD_DWELL=Pattern.compile("^点击后停留(\\d{1,3})秒(?:[+＋](?:30|60)分钟)?$");
    private static final Pattern CARD_AMOUNT=Pattern.compile("(?:^|秒)[+＋](30|60)分钟$");
    static int cardDwell(String text){
        Matcher m=CARD_DWELL.matcher(norm(text));
        if(!m.matches())return 0;
        int n=Integer.parseInt(m.group(1));return n>=3&&n<=120?n:0;
    }
    static int cardAmount(String text){
        Matcher m=CARD_AMOUNT.matcher(norm(text));return m.find()?Integer.parseInt(m.group(1)):0;
    }
    static boolean minutePanel(String text){
        String s=norm(text);
        return contains(s,"看广告免费听")&&contains(s,"看第1个广告")&&contains(s,"看第2个广告");
    }
    static boolean minuteUpgradePopup(String text){
        String s=norm(text);
        return !CONDITIONAL.matcher(s).find()&&any(s,"恭喜获得60分钟免费听","恭喜获得60分免费听")&&any(s,"升级90分钟免费听","看视频得更多");
    }
    static boolean puzzleDailyLimit(String s){
        return any(s,"今日拼图次数已用完","今日拼图次数已达上限","今日已完成2次拼图","今日拼图已完成2次",
            "拼图今日已达上限","今日拼图剩余0次","今日拼图已达上限","已全部点亮明天再来");
    }
    static boolean minuteDailyLimit(String s){
        return any(s,"30分钟领取次数已用完","30分钟免费听次数已达上限","今日30分钟领取已达上限",
            "30分钟领取次数已达上限","今日领30分钟次数已用完");
    }
    static boolean freeListenPage(String s){
        return contains(s,"免费听时长剩余")&&(contains(s,"拼图得24小时免费听")||any(s,MINUTE_ENTRY)||minuteDailyLimit(s));
    }
    static boolean pieceReward(String joined) {
        // A negative or conditional phrase containing the same substring is not evidence of an award.
        if (any(joined,"未成功解锁拼图","没有成功解锁拼图","无法成功解锁拼图","不能成功解锁拼图","如果成功解锁拼图","若成功解锁拼图","成功解锁拼图后")) return false;
        return contains(joined,"已成功解锁拼图")&&!CONDITIONAL.matcher(joined).find()
            &&!any(joined,"已成功解锁拼图吗","已成功解锁拼图？","已成功解锁拼图?","已成功解锁拼图即可");
    }
    static boolean goal(String joined) {
        if (puzzleDailyLimit(joined)||any(joined,"已获得24小时免费听","已领取24小时免费听","已解锁24小时免费听","拼图已全部完成","拼图全部解锁","今日拼图已完成","今日拼图次数已用完")) return true;
        Matcher m = DURATION.matcher(joined);
        return puzzlePage(joined) && m.find() && Integer.parseInt(m.group(1)) >= 23;
    }
    static boolean adReward(String joined) {
        if(CONDITIONAL.matcher(joined).find()||any(joined,"不可关闭","暂不能关闭","未获得奖励","奖励未到账","未获得权益",
                "任务未完成","后可关闭","后即可关闭","秒可关闭","才能关闭","方可关闭","可关闭广告后","尚未完成"))return false;
        return any(joined,"奖励已获得","已获得奖励","奖励已发放","已获得权益","权益已到账","任务已完成","可关闭广告");
    }
    static boolean adContext(String joined) { return dwellSeconds(joined)>0 || any(joined,"领取权益","观看视频","获得权益","广告","了解更多","奖励已获得","可关闭广告"); }
    static boolean systemDialogHost(String p) {
        if (p == null) return false;
        switch (p) {
            case "android": case "com.android.systemui": case "com.android.permissioncontroller":
            case "com.google.android.permissioncontroller": case "com.android.packageinstaller":
            case "com.google.android.packageinstaller": case "com.android.intentresolver":
            case "com.vivo.appfilter": case "com.vivo.permissionmanager": case "com.vivo.permissioncontroller": case "com.vivo.abe": case "com.vivo.appmanager": case "com.vivo.safecenter":
            case "com.iqoo.secure": case "com.miui.securitycenter":
            case "com.miui.permcenter": case "com.lbe.security.miui":
            case "com.coloros.safecenter": case "com.oplus.safecenter":
            case "com.oplus.securitypermission": case "com.coloros.securitypermission":
            case "com.huawei.systemmanager": case "com.hihonor.systemmanager":
            case "com.samsung.android.permissioncontroller": return true;
            default: return false;
        }
    }
    static boolean sensitiveRequest(String joined) {
        return any(joined,"通讯录","联系人","位置","定位","摄像头","相机","拍摄照片","拍照","麦克风","录制音频","录音",
            "短信","通话记录","拨打电话","读取手机状态","设备标识","照片和视频","照片与视频","媒体文件","文件访问",
            "访问文件","存储权限","所有文件","附近的设备","附近设备","蓝牙权限","身体传感器","健康数据","通知权限",
            "发送通知","显示在其他应用上层","悬浮窗","无障碍","辅助功能","受限设置","安全风险","风险提示","关闭服务","下载并安装","密码","验证码","安装未知应用","安装应用","屏幕录制","录制屏幕",
            "屏幕共享","设备管理","修改系统设置","忽略电池优化","支付","购买","付款","订阅",
            "contacts","location","camera","microphone","record audio","photos and videos","phone calls","call logs","sms",
            "nearby devices","notifications","storage","all files","screen recording","device admin","install unknown apps",
            "accessibility","payment","purchase","subscribe");
    }
    // Only recognize the explicit cross-app launch confirmation, not an
    // Android runtime permission. The user chose to open the ad application,
    // never to grant a persistent privilege.
    static boolean openOncePrompt(String text){
        String s=norm(text);
        return contains(s,"网易云音乐")&&any(s,"想要打开","请求打开","即将打开","是否允许打开")
            &&any(s,OPEN_ONCE)&&any(s,"始终打开","总是打开","Always open")&&any(s,"取消","Cancel")
            &&!sensitiveRequest(s);
    }
    static boolean launchPrompt(String pkg,String joined) {
        return launchPrompt(pkg,joined,systemDialogHost(pkg));
    }
    static boolean launchPrompt(String pkg,String joined,boolean trustedSystem) {
        if ((!MUSIC.equals(pkg) && !systemDialogHost(pkg) && !trustedSystem) || sensitiveRequest(joined)) return false;
        // A known host is not proof that a button is safe to press.
        if(openOncePrompt(joined))return true;
        if(!MUSIC.equals(pkg)&&!systemDialogHost(pkg))return false;
        return any(joined,"允许打开其他应用","允许打开第三方应用","允许打开外部应用","允许打开以下应用",
            "是否打开其他应用","是否允许打开","是否允许跳转","是否跳转至","即将打开","即将跳转到",
            "即将跳转至","即将启动其他应用","将要打开其他应用","即将离开网易云音乐",
            "请求打开其他应用","想要打开","是否允许网易云音乐打开","是否允许京东打开","尝试打开其他应用","尝试启动其他应用",
            "open another app","open external app","open in another app","wants to open");
    }
    static boolean permissionPrompt(String pkg,String joined) {
        return permissionPrompt(pkg,joined,systemDialogHost(pkg));
    }
    static boolean permissionPrompt(String pkg,String joined,boolean trustedSystem) {
        if (!systemDialogHost(pkg) && !MUSIC.equals(pkg) && !trustedSystem) return false;
        if (launchPrompt(pkg,joined,trustedSystem)) return false;
        return sensitiveRequest(joined) && any(joined,"允许","拒绝","授权","权限","访问","allow","deny","permission","access")
            || (systemDialogHost(pkg)||trustedSystem) && any(joined,"仅在使用中允许","仅在使用该应用时允许","仅此次允许","不允许","while using the app","only this time","don't allow","不再询问");
    }
    static boolean sameWindow(String pkg,int id,CharSequence seen,int seenId){
        return pkg!=null&&!pkg.isEmpty()&&id>=0&&seen!=null&&pkg.contentEquals(seen)&&id==seenId;
    }
    static boolean ocrPair(long now,long generation,long firstGen,long first,long secondGen,long second){
        return generation==firstGen&&generation==secondGen&&first<second&&second-first<=2800
                &&second<=now&&now-second<=1700;
    }
    static final String[] CANCEL_LAUNCH={"取消","Cancel"};

    static boolean browserPackage(String p) {
        if(p==null)return false;
        switch(p) {
            case "com.android.chrome": case "com.chrome.beta": case "com.chrome.dev":
            case "org.chromium.chrome": case "com.google.android.apps.chrome":
            case "com.android.browser": case "com.vivo.browser": case "com.vivo.browserlite":
            case "com.heytap.browser": case "com.coloros.browser": case "com.oppo.browser":
            case "com.huawei.browser": case "com.hihonor.browser": case "com.mi.globalbrowser":
            case "com.sec.android.app.sbrowser": case "com.microsoft.emmx": case "org.mozilla.firefox":
            case "com.tencent.mtt": case "com.tencent.mttlite": case "com.UCMobile":
            case "com.uc.browser": case "com.quark.browser": case "com.baidu.browser.apps":
            case "com.brave.browser": case "com.kiwibrowser.browser": case "mark.via":
            case "com.miui.browser": case "com.android.htmlviewer": return true;
            default: return p.endsWith(".browser");
        }
    }
    static boolean jdPackage(String pkg){
        return "com.jingdong.app.mall".equals(pkg)||"com.jd.jdlite".equals(pkg);
    }
    static boolean mentionsJD(String s){
        return any(s,"京东","京東","jd.com","openapp.jdmobile","com.jingdong.app.mall");
    }
    static boolean jdWebPrompt(String pkg,String s){
        if(!systemDialogHost(pkg)||"com.android.systemui".equals(pkg)||!webTarget(s)||!launchPrompt(pkg,s)||sensitiveRequest(s))return false;
        String t=norm(s).replaceAll("[“”‘’「」『』《》'\"()（）]","");
        return callerPrefix(t,"京东想要打开","京东请求打开","京东即将打开","京东极速版想要打开",
                "京东商城想要打开","是否允许京东打开");
    }
    static boolean webTarget(String s){
        return any(s,"浏览器","瀏覽器","打开网页","跳转到网页","打开链接","外部网页",
            "访问网页","https://","http://","chrome","firefox","microsoft edge","browser");
    }
    // For system dialogs require the caller to be NetEase, not just its name
    // somewhere in the target label. Never confirm a second app's request.
    static boolean fromMusic(String pkg,String s){
        if(MUSIC.equals(pkg))return true;
        if(!systemDialogHost(pkg)||"com.android.systemui".equals(pkg))return false;
        String t=norm(s).replaceAll("[“”‘’「」『』《》'\"()（）]","");
        return callerPrefix(t,"网易云音乐想要打开","网易云音乐请求打开","网易云音乐即将打开",
                "网易云音乐尝试打开","网易云音乐将要打开","是否允许网易云音乐打开",
                "允许网易云音乐打开","网易云音乐想要跳转","网易云音乐即将跳转",
                "neteasecloudmusicwantstoopen");
    }
    private static boolean callerPrefix(String s,String... prompts){
        for(String prefix:new String[]{"应用跳转提醒","应用跳转提示","跨应用跳转","打开其他应用","打开应用","应用跳转"}){
            if(s.startsWith(prefix)){s=s.substring(prefix.length());break;}
        }
        for(String p:prompts)if(s.startsWith(p))return true;
        return false;
    }
    static boolean autoOpen(String pkg,String s){
        return !"com.android.systemui".equals(pkg)&&(MUSIC.equals(pkg)||systemDialogHost(pkg))&&launchPrompt(pkg,s)
                &&fromMusic(pkg,s)&&!webTarget(s)
                &&!any(s,"始终允许","永久允许","不再询问","记住选择","始终使用","默认打开","始终同意");
    }
    static boolean blockedPackage(String p) {
        if (p == null || p.isEmpty() || p.equals(SELF) || systemDialogHost(p)) return true;
        String s = p.toLowerCase(Locale.ROOT);
        return s.contains("systemui") || s.contains("launcher") || s.contains("permissioncontroller") || s.contains("packageinstaller") || s.contains("inputmethod") || s.equals("com.android.settings") || s.equals("com.android.intentresolver") || s.contains("securitycenter") || s.contains("keyguard");
    }
}
