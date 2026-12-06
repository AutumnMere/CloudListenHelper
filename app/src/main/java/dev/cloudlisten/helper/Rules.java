package dev.cloudlisten.helper;

import java.util.Collection;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Conservative, locally evaluated rules. A page title is never proof of a reward. */
final class Rules {
    static final String MUSIC = "com.netease.cloudmusic";
    static final String SELF = "dev.cloudlisten.helper";
    static final String[] ENTRY = {"看视频，点亮拼图", "看视频点亮拼图"};
    static final String[] JUMP = {"进入落地页查看详情", "点击跳转APP停留8秒", "点击跳转APP", "前往APP"};
    static final String[] CLOSE = {"关闭广告", "关闭", "×", "✕", "✖", "✗", "x"};
    static final Pattern DWELL = Pattern.compile("(?:点击(?:后|跳转(?:app|应用)?)?|跳转(?:app|应用)|前往(?:app|应用)|停留)[^秒]{0,25}?停留(\\d{1,3})秒|(?:点击(?:后|跳转(?:app|应用)?)?|跳转(?:app|应用)|前往(?:app|应用))[^秒]{0,15}?(\\d{1,3})秒");
    private static final Pattern DURATION = Pattern.compile("免费听时长剩余(\\d{1,3})小时");

    static String norm(String s) {
        if (s == null) return "";
        return s.toLowerCase(Locale.ROOT).replaceAll("[\\s\\p{Z}，,。:：！!、]", "").trim();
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
    static boolean puzzlePage(String joined) { return any(joined,"拼图得24小时免费听","免费听时长剩余") && any(joined,"点亮拼图","拼图得24小时免费听"); }
    static boolean pieceReward(String joined) {
        // A negative or conditional phrase containing the same substring is not evidence of an award.
        if (any(joined,"未成功解锁拼图","没有成功解锁拼图","无法成功解锁拼图","不能成功解锁拼图","如果成功解锁拼图","若成功解锁拼图","成功解锁拼图后")) return false;
        return any(joined,"恭喜您已成功解锁拼图","恭喜你已成功解锁拼图","已成功解锁拼图");
    }
    static boolean goal(String joined) {
        if (any(joined,"已获得24小时免费听","已领取24小时免费听","已解锁24小时免费听","拼图已全部完成","拼图全部解锁","今日拼图已完成","今日拼图次数已用完")) return true;
        Matcher m = DURATION.matcher(joined);
        return puzzlePage(joined) && m.find() && Integer.parseInt(m.group(1)) >= 23;
    }
    static boolean adReward(String joined) { return any(joined,"奖励已获得","已获得奖励","奖励已发放","已获得权益","权益已到账","任务已完成","可关闭广告"); }
    static boolean adContext(String joined) { return dwellSeconds(joined)>0 || any(joined,"领取权益","观看视频","获得权益","广告","了解更多","奖励已获得","可关闭广告"); }
    static boolean blockedPackage(String p) {
        if (p == null || p.isEmpty() || p.equals(SELF) || p.equals("android")) return true;
        String s = p.toLowerCase(Locale.ROOT);
        return s.contains("systemui") || s.contains("launcher") || s.contains("permissioncontroller") || s.contains("packageinstaller") || s.contains("inputmethod") || s.equals("com.android.settings") || s.equals("com.android.intentresolver") || s.contains("securitycenter") || s.contains("keyguard");
    }
}
