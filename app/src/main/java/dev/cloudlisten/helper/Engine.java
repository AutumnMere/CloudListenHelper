package dev.cloudlisten.helper;

/** Pure Java state machine; all timing uses monotonic milliseconds supplied by the caller. */
final class Engine {
    enum Mode { PUZZLE, MINUTES, AUTO }
    enum State { IDLE, NAVIGATE, MINUTE_PANEL, LOAD_AD, WAIT_JUMP, EXTERNAL, RETURN_AD, WAIT_REWARD, NEXT, DONE, PAUSED }
    enum Action { NONE, OPEN_HOME, OPEN_TAB, REVEAL_TAB, NAV_BACK, OPEN_AD, OPEN_MINUTES, OPEN_MINUTE_CARD, DISMISS_MINUTE_UPGRADE, JUMP, CONFIRM_LAUNCH, RETURN_MUSIC, CLOSE_AD, BACK, STOP }
    static final class Screen {
        final String pkg, text;
        final boolean tab, entry, jump, close, home, strip, launchConfirm, permissionPrompt, wrongDaily, navLoading, minuteEntry;
        final int remaining,cardAmount,cardDwell;
        final boolean cardAvailable;
        Screen(String pkg, String text, boolean tab, boolean entry, boolean jump, boolean close) {
            this(pkg,text,tab,entry,jump,close,false,false,false,false);
        }
        Screen(String pkg, String text, boolean tab, boolean entry, boolean jump, boolean close,
               boolean home, boolean strip, boolean launchConfirm, boolean permissionPrompt) {
            this(pkg,text,tab,entry,jump,close,home,strip,launchConfirm,permissionPrompt,false,false);
        }
        Screen(String pkg,String text,boolean tab,boolean entry,boolean jump,boolean close,
               boolean home,boolean strip,boolean launchConfirm,boolean permissionPrompt,boolean wrongDaily,boolean navLoading) {
            this(pkg,text,tab,entry,jump,close,home,strip,launchConfirm,permissionPrompt,wrongDaily,navLoading,false,Rules.remainingSeconds(text));
        }
        Screen(String pkg,String text,boolean tab,boolean entry,boolean jump,boolean close,
               boolean home,boolean strip,boolean launchConfirm,boolean permissionPrompt,boolean wrongDaily,boolean navLoading,
               boolean minuteEntry,int remaining) {
            this(pkg,text,tab,entry,jump,close,home,strip,launchConfirm,permissionPrompt,wrongDaily,navLoading,minuteEntry,remaining,0,0,false);
        }
        Screen(String pkg,String text,boolean tab,boolean entry,boolean jump,boolean close,
               boolean home,boolean strip,boolean launchConfirm,boolean permissionPrompt,boolean wrongDaily,boolean navLoading,
               boolean minuteEntry,int remaining,int cardAmount,int cardDwell,boolean cardAvailable) {
            this.pkg=pkg==null?"":pkg; this.text=Rules.norm(text); this.tab=tab; this.entry=entry; this.jump=jump; this.close=close;
            this.home=home;this.strip=strip;this.launchConfirm=launchConfirm;this.permissionPrompt=permissionPrompt;
            this.wrongDaily=wrongDaily;this.navLoading=navLoading;this.minuteEntry=minuteEntry;this.remaining=remaining;this.cardAmount=cardAmount;this.cardDwell=cardDwell;this.cardAvailable=cardAvailable;
        }
    }
    State state = State.IDLE;
    String message = "等待启动";
    int pieces, minuteClaims, earnedMinutes, rounds, dwell;
    private final int maxRounds;
    private final Mode mode;
    private Mode kind=Mode.PUZZLE;
    private int baseline=-1,candidateValue=-1;
    private long roundStart,candidateAt,upgradeDismissAt;
    private int minuteStage,groupConfirmed,expectedStage;
    private boolean upgradeDismissed;
    private int upgradeAttempts;
    private long begun, entered, externalSince, rewardAt, lastClose;
    private boolean reward, usedBack, closeIssued, externalQualified;
    private long navActionAt, confirmAt, permissionSince, unknownExternalSince, retryAt;
    private int tabAttempts, homeAttempts, revealAttempts, navBackAttempts, confirms, packageChanges, returnAttempts;
    private boolean launchPromptActive;
    private String externalPackage = "";
    private long lastTick;
    Engine(int maxRounds) {this(maxRounds,Mode.PUZZLE);}
    Engine(int maxRounds,Mode mode) {this.maxRounds=Math.max(1,Math.min(12,maxRounds));this.mode=mode==null?Mode.PUZZLE:mode;}
    void start(long now) {
        begun=now; pieces=minuteClaims=earnedMinutes=rounds=dwell=0; lastTick=now; reward=false;
        kind=mode==Mode.MINUTES?Mode.MINUTES:Mode.PUZZLE;baseline=candidateValue=-1;candidateAt=roundStart=0;minuteStage=groupConfirmed=expectedStage=0;upgradeDismissed=false;upgradeDismissAt=0;upgradeAttempts=0;
        navActionAt=confirmAt=permissionSince=unknownExternalSince=retryAt=0;
        tabAttempts=homeAttempts=revealAttempts=navBackAttempts=confirms=packageChanges=returnAttempts=0;
        launchPromptActive=false;go(State.NAVIGATE,now,"自动进入网易云免费听页面");
    }
    boolean active() { return state != State.IDLE && state != State.DONE && state != State.PAUSED; }
    void invalidateObservation(long now){
        // A gap in observation is not ad viewing time or a reward receipt.
        externalSince=0;lastTick=now;clearCandidate();
    }
    void stop(long now,String reason) { go(State.PAUSED,now,reason); }
    private void go(State s,long now,String m) { state=s; entered=now; message=m; }
    private Action halt(long now,String m) { stop(now,m); return Action.STOP; }
    private Action done(long now,String m) { go(State.DONE,now,m); return Action.STOP; }
    private void noteReward(long now) {
        if (kind==Mode.PUZZLE && !reward && (state==State.LOAD_AD || state==State.RETURN_AD || state==State.WAIT_REWARD || state==State.WAIT_JUMP || state==State.EXTERNAL)) {
            reward=true; pieces++; rewardAt=now;
        }
    }
    void toast(String pkg,String text,long now) {
        if (active() && Rules.MUSIC.equals(pkg) && Rules.pieceReward(Rules.norm(text))) noteReward(now);
    }
    private boolean rewardPhase(){
        return state==State.LOAD_AD||state==State.RETURN_AD||state==State.WAIT_REWARD||state==State.WAIT_JUMP||state==State.EXTERNAL;
    }
    private Mode choose(Screen s){
        return mode==Mode.MINUTES||(mode==Mode.AUTO&&Rules.puzzleDailyLimit(s.text))?Mode.MINUTES:Mode.PUZZLE;
    }
    private boolean ready(Screen s){
        Mode next=choose(s);
        return next==Mode.MINUTES?s.minuteEntry&&s.remaining>=0&&!Rules.minuteDailyLimit(s.text):s.entry&&!Rules.puzzleDailyLimit(s.text);
    }
    private String confirmedMessage(){return kind==Mode.MINUTES?"已确认"+minuteStage+"分钟免费听到账":"已确认一块拼图";}
    private void clearCandidate(){candidateAt=0;candidateValue=-1;}
    private void observeMinutes(Screen s,long now){
        if(kind!=Mode.MINUTES||reward||!rewardPhase()||baseline<0||minuteStage==0||!Rules.MUSIC.equals(s.pkg)){
            clearCandidate();return;
        }
        boolean panel=Rules.minutePanel(s.text);
        // The first receipt is independently evidenced by the panel switching
        // from its +30 card to the +60 card after the user-started ad.
        int evidence=-1;
        if(minuteStage==30&&panel&&s.cardAmount==60)evidence=-60;
        // A visible, explicit 60-minute receipt from NetEase is evidence
        // even if the modal covers the underlying balance or the timer is stale.
        if(minuteStage==60&&Rules.minuteUpgradePopup(s.text))evidence=-600;
        if(evidence==-1&&!panel&&Rules.freeListenPage(s.text)&&s.remaining>=0){
            int total=groupConfirmed+minuteStage;
            long elapsed=Math.max(0,(now-roundStart)/1000);
            long expected=baseline+total*60L;
            // The real UI has minute-only precision when days/hours are shown.
            // Allow rounding and elapsed playback, not a different reward amount.
            long minimum=Math.max(0,baseline-elapsed)+total*60L-120;
            if(s.remaining>=minimum&&s.remaining<=expected+120)evidence=s.remaining;
        }
        if(evidence==-1){clearCandidate();return;}
        if(candidateAt==0||((evidence<0||candidateValue<0)?evidence!=candidateValue:Math.abs(evidence-candidateValue)>65)){
            candidateAt=now;candidateValue=evidence;return;
        }
        if(now-candidateAt>=500){
            reward=true;minuteClaims++;earnedMinutes+=minuteStage;groupConfirmed+=minuteStage;rewardAt=now;clearCandidate();
        }
    }
    private void resetAd(){
        reward=false;usedBack=false;closeIssued=false;externalQualified=false;externalSince=0;externalPackage="";dwell=0;
        confirms=packageChanges=returnAttempts=0;confirmAt=permissionSince=unknownExternalSince=retryAt=0;launchPromptActive=false;clearCandidate();
    }
    private Action startMinuteCard(Screen s,long now){
        if(rounds>=maxRounds)return halt(now,"已达到本次广告次数上限");
        if(!s.cardAvailable||s.cardDwell<=0||(s.cardAmount!=30&&s.cardAmount!=60))return Action.NONE;
        if(expectedStage!=0&&s.cardAmount!=expectedStage)return Action.NONE;
        resetAd();minuteStage=s.cardAmount;dwell=s.cardDwell;rounds++;
        go(State.WAIT_JUMP,now,"第 "+rounds+" 个广告 · +"+minuteStage+"分钟 · 停留 "+dwell+"秒");
        return Action.OPEN_MINUTE_CARD;
    }
    Action tick(Screen s,long now) {
        if (!active()) return Action.NONE;
        if (now-begun>12*60_000L) return halt(now,"任务达到12分钟上限，已暂停");
        // Never count an interval during which the screen could not be observed.
        if (now-lastTick>2500 && state==State.EXTERNAL) externalSince=0;
        lastTick=now;
        boolean music=Rules.MUSIC.equals(s.pkg);
        boolean puzzle=music && Rules.puzzlePage(s.text);
        boolean panel=music&&Rules.minutePanel(s.text);
        boolean upgrade=music&&Rules.minuteUpgradePopup(s.text);
        boolean page=music && !panel && (puzzle||Rules.freeListenPage(s.text));
        // A system dialog is never time spent in the advertised app.
        if (s.permissionPrompt) {
            externalSince=0;launchPromptActive=false;
            if (permissionSince==0) permissionSince=now;
            if (now-permissionSince>90_000) return halt(now,"等待权限选择超时，未自动授权");
            message="应用请求系统权限，请手动选择；完成后自动继续";return Action.NONE;
        }
        if (permissionSince!=0) {
            entered += Math.max(0,now-permissionSince);
            permissionSince=0;externalSince=0;
        }
        if (s.launchConfirm) {
            externalSince=0;
            boolean recovering=(state==State.RETURN_AD||state==State.WAIT_REWARD)&&!reward&&dwell>0;
            if (state!=State.LOAD_AD && state!=State.WAIT_JUMP && state!=State.EXTERNAL && !recovering) {
                return halt(now,"当前不是已启动的广告跳转任务，请手动确认打开应用");
            }
            if(recovering||state==State.EXTERNAL){
                externalQualified=false;externalPackage="";externalSince=0;
                go(State.WAIT_JUMP,now,"识别到迟到的跨应用打开确认，重新等待真实跳转");
            }
            launchPromptActive=true;
            if (confirmAt!=0 && now-confirmAt<2500) return Action.NONE;
            if (confirms>=3) return halt(now,"打开应用的确认弹窗重复出现，已暂停");
            confirms++;confirmAt=now;message="确认仅本次打开其他应用（不授予系统权限）";
            return Action.CONFIRM_LAUNCH;
        }
        if (launchPromptActive) {launchPromptActive=false;externalSince=0;}
        if (music && Rules.pieceReward(s.text)) noteReward(now);
        observeMinutes(s,now);
        if(kind==Mode.MINUTES&&music&&reward&&rewardPhase()){
            if(upgrade){
                if(upgradeAttempts>=3&&now-upgradeDismissAt>=3500)return halt(now,"升级活动弹窗未关闭，请手动关闭");
                if(upgradeAttempts==0||now-upgradeDismissAt>=3500){
                    upgradeDismissed=true;upgradeDismissAt=now;upgradeAttempts++;
                    message="60分钟已到账，关闭可选90分钟升级活动";
                    return Action.DISMISS_MINUTE_UPGRADE;
                }
                return Action.NONE;
            }
            if(panel&&minuteStage==30&&s.cardAmount==60){
                if(rounds>=maxRounds)return halt(now,"已确认30分钟到账，达到本次广告次数上限");
                expectedStage=60;minuteStage=0;reward=false;
                go(State.MINUTE_PANEL,now,"第一条广告已到账30分钟，等待第二条+60分钟");
                return Action.NONE;
            }
            if(page){go(State.NEXT,now,confirmedMessage());return Action.NONE;}
        }
        if (music && mode==Mode.PUZZLE && Rules.goal(s.text)) return done(now,"页面显示拼图目标已完成或剩余时长接近24小时，请核对");
        if (page && (state==State.NAVIGATE||state==State.NEXT)) {
            if(choose(s)==Mode.MINUTES&&Rules.minuteDailyLimit(s.text))return done(now,"30分钟任务显示已达领取上限");
            // Auto mode switches only on an actual puzzle-limit message, not a large remaining balance.
        }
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
                if (upgrade){
                    if(upgradeAttempts>=3&&now-upgradeDismissAt>=3500)return halt(now,"已有奖励弹窗未关闭，请手动处理");
                    if(upgradeAttempts==0||now-upgradeDismissAt>=3500){
                        upgradeAttempts++;upgradeDismissAt=now;message="关闭已有奖励弹窗";return Action.DISMISS_MINUTE_UPGRADE;
                    }
                    return Action.NONE;
                }
                if (panel && (mode==Mode.MINUTES||mode==Mode.AUTO)) {
                    if(navActionAt==0||now-navActionAt>=3500){
                        if(navBackAttempts>=2)return halt(now,"无法从已有30分钟面板返回首页读取时长");
                        navBackAttempts++;navActionAt=now;return Action.NAV_BACK;
                    }
                    return Action.NONE;
                }
                if (page && ready(s)) return launch(now,s);
                if (now-entered>70_000) return halt(now,"自动寻找免费听入口超时，请检查网易云版本或活动是否开放");
                // A selected tab may still be loading its content. Never navigate away
                // from the puzzle page while waiting for its action button.
                if (page || s.navLoading) {message=page&&choose(s)==Mode.MINUTES&&s.remaining<0?"等待识别免费听剩余时长":"等待免费听任务入口加载";return Action.NONE;}
                if (navActionAt!=0 && now-navActionAt<3500) return Action.NONE;
                if (s.wrongDaily) {
                    if (navBackAttempts>=2) return halt(now,"多次误入每日推荐，已停止避免循环");
                    navBackAttempts++;navActionAt=now;message="识别到每日推荐详情，返回后重新寻找导航栏";return Action.NAV_BACK;
                }
                if (s.tab && tabAttempts<3) {
                    tabAttempts++;navActionAt=now;message="点击经相邻标签验证的免费听入口";return Action.OPEN_TAB;
                }
                if (!s.tab && s.strip && revealAttempts<4) {
                    revealAttempts++;navActionAt=now;message="仅向左滑动已确认的顶部标签栏";return Action.REVEAL_TAB;
                }
                if (!s.strip && !s.tab && s.home && homeAttempts<2) {
                    homeAttempts++;navActionAt=now;message="先回到网易云首页";return Action.OPEN_HOME;
                }
                message="等待识别可靠的首页导航栏";return Action.NONE;
            case MINUTE_PANEL:
                if(!music){
                    if(now-entered>18000)return halt(now,"30分钟面板未打开");
                    return Action.NONE;
                }
                if(panel){
                    if(now-entered>25000)return halt(now,"未识别到符合当前进度的广告卡片");
                    if(expectedStage!=0&&s.cardAmount!=expectedStage){message="等待第二条广告卡片更新";return Action.NONE;}
                    return startMinuteCard(s,now);
                }
                if(now-entered>20000)return halt(now,"30分钟任务面板未加载，请核对");
                return Action.NONE;
            case LOAD_AD:
                if (!music) {
                    if (Rules.blockedPackage(s.pkg)) return Action.NONE;
                    if (unknownExternalSince==0) unknownExternalSince=now;
                    if (now-unknownExternalSince<2500) return Action.NONE;
                    go(State.RETURN_AD,now,"广告意外跳转，返回网易云核对任务");returnAttempts=1;retryAt=now;return Action.RETURN_MUSIC;
                }
                unknownExternalSince=0;
                if (reward && page) {go(State.NEXT,now,confirmedMessage()); return Action.NONE;}
                int required=Rules.dwellSeconds(s.text);
                if (required>0 && s.jump && !page) {
                    dwell=required; go(State.WAIT_JUMP,now,"已识别停留要求："+dwell+"秒"); return Action.JUMP;
                }
                if (!page && Rules.adReward(s.text) && s.close) {
                    closeIssued=true; lastClose=now; go(State.WAIT_REWARD,now,"广告显示已完成，等待实际权益到账");return Action.CLOSE_AD;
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
                if (reward && page) {go(State.NEXT,now,confirmedMessage());return Action.NONE;}
                if(kind==Mode.MINUTES&&(panel||page||upgrade)&&now-entered>16000)return halt(now,"广告未跳转或未确认完成，请手动核对");
                if (now-entered>16_000) return halt(now,"未检测到广告目标应用打开，请手动处理");
                return Action.NONE;
            case EXTERNAL:
                if (music) {
                    if (kind!=Mode.MINUTES&&!externalQualified && !reward) return halt(now,"提前返回网易云，未确认满足停留要求");
                    go(State.RETURN_AD,now,"已返回网易云，等待广告结算");return Action.NONE;
                }
                if (!s.pkg.equals(externalPackage)) {
                    externalSince=0;
                    if (now-entered>150_000) return halt(now,"应用跳转过多或系统界面阻断停留计时");
                    if (Rules.blockedPackage(s.pkg)) return Action.NONE;
                    // Restart the entire duration in each new app. Never combine packages.
                    if (++packageChanges>6) return halt(now,"广告连续跳转过多，已暂停");
                    externalPackage=s.pkg;externalSince=now;message="广告切换到新的应用，重新计时";
                    return Action.NONE;
                }
                if (externalSince==0) externalSince=now;
                long elapsed=now-externalSince;
                long need=(dwell+2L)*1000L; // 2-second margin, never shorten the advertised duration.
                message="目标应用停留："+Math.min(need/1000,elapsed/1000)+" / "+need/1000+" 秒";
                if (elapsed>=need) {externalQualified=true;go(State.RETURN_AD,now,"停留完成，返回网易云");returnAttempts=1;retryAt=now;return Action.RETURN_MUSIC;}
                if (now-entered>150_000) return halt(now,"停留未连续完成，已暂停");
                return Action.NONE;
            case RETURN_AD:
                if (!music) {
                    if (now-entered>24_000) return halt(now,"无法自动回到网易云，请手动返回");
                    if (!Rules.blockedPackage(s.pkg) && returnAttempts<3 && now-retryAt>=5000) {
                        returnAttempts++;retryAt=now;message="重新返回网易云";return Action.RETURN_MUSIC;
                    }
                    return Action.NONE;
                }
                if (page || kind==Mode.MINUTES&&(panel||upgrade)) {go(State.WAIT_REWARD,now,"等待网易云确认任务奖励");return Action.NONE;}
                if (now-entered<2200) return Action.NONE;
                if (!closeIssued && (externalQualified || Rules.adReward(s.text)) && s.close && Rules.adContext(s.text)) {
                    closeIssued=true; lastClose=now;return Action.CLOSE_AD;
                }
                if (externalQualified && !usedBack && Rules.adContext(s.text) && now-entered>6000 && (!closeIssued || now-lastClose>3500)) {
                    usedBack=true;go(State.WAIT_REWARD,now,"已尝试关闭广告，等待网易云确认");return Action.BACK;
                }
                if (now-entered>28_000) return halt(now,"广告返回页未能确认关闭，请手动处理");
                return Action.NONE;
            case WAIT_REWARD:
                if (!music) return halt(now,"奖励确认时离开网易云，已暂停");
                if (reward && page) {go(State.NEXT,now,confirmedMessage());return Action.NONE;}
                if (!page && !panel && !upgrade && externalQualified && !usedBack && s.close && Rules.adContext(s.text) && now-lastClose>2500) {
                    usedBack=true;return Action.CLOSE_AD;
                }
                if (now-entered>16_000) return halt(now,"未确认本轮权益到账；不重复观看，请核对");
                return Action.NONE;
            case NEXT:
                if (!music) return halt(now,"已离开网易云，暂停下一轮");
                if (rounds>=maxRounds) return halt(now,"达到本次广告次数上限：拼图 "+pieces+" 块，免费听 "+earnedMinutes+" 分钟");
                if (page && !upgrade && ready(s) && now-rewardAt>=3000 && now-entered>=1200 && !Rules.pieceReward(s.text)) return launch(now,s);
                if (now-entered>16_000) return halt(now,"未发现下一轮可用任务入口，或活动已达上限");
                return Action.NONE;
            default:return Action.NONE;
        }
    }
    private Action launch(long now,Screen s) {
        if (rounds>=maxRounds) return halt(now,"达到本次次数上限");
        kind=choose(s);resetAd();baseline=kind==Mode.MINUTES?s.remaining:-1;roundStart=now;
        minuteStage=groupConfirmed=expectedStage=0;upgradeDismissed=false;upgradeDismissAt=0;upgradeAttempts=0;
        if(kind==Mode.MINUTES){
            go(State.MINUTE_PANEL,now,"打开独立领时长面板，读取本组广告");
            return Action.OPEN_MINUTES;
        }
        rounds++;go(State.LOAD_AD,now,"第 "+rounds+" 轮：点亮拼图，等待广告");
        return Action.OPEN_AD;
    }
    void actionFailed(Action action,long now) {
        if (!active()) return;
        if (action==Action.OPEN_HOME || action==Action.OPEN_TAB || action==Action.REVEAL_TAB || action==Action.NAV_BACK || action==Action.RETURN_MUSIC || action==Action.DISMISS_MINUTE_UPGRADE || action==Action.CONFIRM_LAUNCH) {
            message="操作尚未成功，等待界面更新后重试";return;
        }
        stop(now,"无法安全执行 "+action+"，请手动处理后重新启动");
    }
}
