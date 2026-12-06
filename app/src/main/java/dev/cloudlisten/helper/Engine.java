package dev.cloudlisten.helper;

/** Pure Java state machine; all timing uses monotonic milliseconds supplied by the caller. */
final class Engine {
    enum State { IDLE, NAVIGATE, LOAD_AD, WAIT_JUMP, EXTERNAL, RETURN_AD, WAIT_REWARD, NEXT, DONE, PAUSED }
    enum Action { NONE, OPEN_TAB, OPEN_AD, JUMP, RETURN_MUSIC, CLOSE_AD, BACK, STOP }
    static final class Screen {
        final String pkg, text;
        final boolean tab, entry, jump, close;
        Screen(String pkg, String text, boolean tab, boolean entry, boolean jump, boolean close) {
            this.pkg=pkg==null?"":pkg; this.text=Rules.norm(text); this.tab=tab; this.entry=entry; this.jump=jump; this.close=close;
        }
    }
    State state = State.IDLE;
    String message = "等待启动";
    int pieces, rounds, dwell;
    private final int maxRounds;
    private long begun, entered, externalSince, rewardAt, lastClose;
    private boolean reward, usedBack, closeIssued, tabIssued, externalQualified;
    private String externalPackage = "";
    private long lastTick;
    Engine(int maxRounds) { this.maxRounds=Math.max(1,Math.min(12,maxRounds)); }
    void start(long now) { begun=now; pieces=rounds=dwell=0; lastTick=now; reward=false; tabIssued=false; go(State.NAVIGATE,now,"进入网易云免费听页面"); }
    boolean active() { return state != State.IDLE && state != State.DONE && state != State.PAUSED; }
    void stop(long now,String reason) { go(State.PAUSED,now,reason); }
    private void go(State s,long now,String m) { state=s; entered=now; message=m; }
    private Action halt(long now,String m) { stop(now,m); return Action.STOP; }
    private Action done(long now,String m) { go(State.DONE,now,m); return Action.STOP; }
    private void noteReward(long now) {
        if (!reward && (state==State.LOAD_AD || state==State.RETURN_AD || state==State.WAIT_REWARD || state==State.WAIT_JUMP || state==State.EXTERNAL)) {
            reward=true; pieces++; rewardAt=now;
        }
    }
    void toast(String pkg,String text,long now) {
        if (active() && Rules.MUSIC.equals(pkg) && Rules.pieceReward(Rules.norm(text))) noteReward(now);
    }
    Action tick(Screen s,long now) {
        if (!active()) return Action.NONE;
        if (now-begun>12*60_000L) return halt(now,"任务达到12分钟上限，已暂停");
        // Never count an interval during which the screen could not be observed.
        if (now-lastTick>2500 && state==State.EXTERNAL) externalSince=0;
        lastTick=now;
        boolean music=Rules.MUSIC.equals(s.pkg);
        boolean puzzle=music && Rules.puzzlePage(s.text);
        if (music && Rules.pieceReward(s.text)) noteReward(now);
        if (music && Rules.goal(s.text)) return done(now,"页面显示目标已完成或剩余时长接近24小时，请核对");
        if (s.pkg.isEmpty()) {
            if (state==State.EXTERNAL) externalSince=0;
            if (now-entered>150_000) return halt(now,"无法读取前台窗口，请手动检查");
            return Action.NONE;
        }
        switch(state) {
            case NAVIGATE:
                if (!music) {
                    if (now-entered>15_000) return halt(now,"未进入网易云音乐，请手动打开");
                    return Action.NONE;
                }
                if (puzzle && s.entry) return launch(now);
                if (s.tab && !tabIssued) {tabIssued=true; return Action.OPEN_TAB;}
                if (now-entered>22_000) return halt(now,"未识别免费听拼图入口，请手动进入并重新启动");
                return Action.NONE;
            case LOAD_AD:
                if (!music) return halt(now,"广告未声明跳转要求，检测到其他应用，已暂停");
                if (reward && puzzle) {go(State.NEXT,now,"已确认一块拼图"); return Action.NONE;}
                int required=Rules.dwellSeconds(s.text);
                if (required>0 && s.jump && !puzzle) {
                    dwell=required; go(State.WAIT_JUMP,now,"已识别停留要求："+dwell+"秒"); return Action.JUMP;
                }
                if (!puzzle && Rules.adReward(s.text) && s.close) {
                    closeIssued=true; lastClose=now; go(State.WAIT_REWARD,now,"广告显示已完成，等待拼图到账");return Action.CLOSE_AD;
                }
                if (now-entered>105_000) return halt(now,"广告类型未识别或未确认完成，请手动处理");
                message="等待广告加载或真实播放完成";return Action.NONE;
            case WAIT_JUMP:
                if (!music) {
                    if (Rules.blockedPackage(s.pkg)) {
                        if (now-entered>15_000) return halt(now,"跳转被系统页面阻挡，请手动处理");
                        return Action.NONE;
                    }
                    externalPackage=s.pkg; externalSince=now;go(State.EXTERNAL,now,"等待真实停留 "+dwell+" 秒");return Action.NONE;
                }
                if (reward && puzzle) {go(State.NEXT,now,"已确认一块拼图");return Action.NONE;}
                if (now-entered>16_000) return halt(now,"未检测到广告目标应用打开，请手动处理");
                return Action.NONE;
            case EXTERNAL:
                if (music) {
                    if (!externalQualified && !reward) return halt(now,"提前返回网易云，未确认满足停留要求");
                    go(State.RETURN_AD,now,"已返回网易云，等待广告结算");return Action.NONE;
                }
                if (!s.pkg.equals(externalPackage)) {
                    externalSince=0;
                    if (!Rules.blockedPackage(s.pkg)) return halt(now,"前台应用再次变化，已暂停，避免误操作");
                    if (now-entered>150_000) return halt(now,"系统界面阻断停留计时");
                    return Action.NONE;
                }
                if (externalSince==0) externalSince=now;
                long elapsed=now-externalSince;
                long need=(dwell+2L)*1000L; // 2-second margin, never shorten the advertised duration.
                message="目标应用停留："+Math.min(need/1000,elapsed/1000)+" / "+need/1000+" 秒";
                if (elapsed>=need) {externalQualified=true; go(State.RETURN_AD,now,"停留完成，返回网易云");return Action.RETURN_MUSIC;}
                if (now-entered>150_000) return halt(now,"停留未连续完成，已暂停");
                return Action.NONE;
            case RETURN_AD:
                if (!music) {
                    if (now-entered>15_000) return halt(now,"无法自动回到网易云，请手动返回");
                    return Action.NONE;
                }
                if (puzzle) {go(State.WAIT_REWARD,now,"等待拼图奖励确认");return Action.NONE;}
                if (now-entered<2200) return Action.NONE;
                if (!closeIssued && externalQualified && s.close && Rules.adContext(s.text)) {
                    closeIssued=true; lastClose=now;return Action.CLOSE_AD;
                }
                if (externalQualified && !usedBack && Rules.adContext(s.text) && now-entered>6000 && (!closeIssued || now-lastClose>3500)) {
                    usedBack=true;go(State.WAIT_REWARD,now,"已尝试关闭广告，等待网易云确认");return Action.BACK;
                }
                if (now-entered>28_000) return halt(now,"广告返回页未能确认关闭，请手动处理");
                return Action.NONE;
            case WAIT_REWARD:
                if (!music) return halt(now,"奖励确认时离开网易云，已暂停");
                if (reward && puzzle) {go(State.NEXT,now,"已确认一块拼图");return Action.NONE;}
                if (!puzzle && externalQualified && !usedBack && s.close && Rules.adContext(s.text) && now-lastClose>2500) {
                    usedBack=true;return Action.CLOSE_AD;
                }
                if (now-entered>16_000) return halt(now,"未收到明确拼图到账提示；不重复观看，请核对");
                return Action.NONE;
            case NEXT:
                if (!music) return halt(now,"已离开网易云，暂停下一轮");
                if (rounds>=maxRounds) return halt(now,"已达到本次广告次数上限，已确认拼图 "+pieces+" 块");
                if (puzzle && s.entry && now-rewardAt>=3000 && now-entered>=1200 && !Rules.pieceReward(s.text)) return launch(now);
                if (now-entered>16_000) return halt(now,"未发现下一轮入口，请检查是否已完成全天拼图");
                return Action.NONE;
            default:return Action.NONE;
        }
    }
    private Action launch(long now) {
        if (rounds>=maxRounds) return halt(now,"达到本次次数上限");
        rounds++; reward=false; usedBack=false; closeIssued=false; externalQualified=false; externalSince=0; externalPackage="";dwell=0;
        go(State.LOAD_AD,now,"第 "+rounds+" 轮：等待广告"); return Action.OPEN_AD;
    }
    void actionFailed(Action action,long now) { if (active()) stop(now,"无法安全执行 "+action+"，请手动处理后重新启动"); }
}
