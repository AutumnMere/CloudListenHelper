package dev.cloudlisten.helper;

/** Pure Java state machine; all timing uses monotonic milliseconds supplied by the caller. */
final class Engine {
    enum Mode { PUZZLE, MINUTES, AUTO }
    enum State { IDLE, NAVIGATE, MINUTE_PANEL, LOAD_AD, WAIT_JUMP, EXTERNAL, RETURN_AD, WAIT_REWARD, CANCELLED_JD, RECHECK, NEXT, DONE, PAUSED }
    enum Action { NONE, OPEN_HOME, OPEN_TAB, REVEAL_TAB, NAV_BACK, OPEN_AD, OPEN_MINUTES, OPEN_MINUTE_CARD, DISMISS_MINUTE_UPGRADE, JUMP, CONFIRM_LAUNCH, CANCEL_LAUNCH, RETURN_MUSIC, CLOSE_AD, BACK, STOP }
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
    private long browserSince=-1, reviewPageSince=-1, lastWebReturn;
    private int webDetours;
    private final boolean avoidJD;
    private boolean jdCancelledOnce;
    private boolean cancelIssued;
    static final long LIMIT_MS=12*60_000L;
    private Mode kind=Mode.PUZZLE;
    private int baseline=-1,candidateValue=-1;
    private long roundStart,candidateAt,upgradeDismissAt;
    private int minuteStage,groupConfirmed,expectedStage;
    private boolean upgradeDismissed;
    private int upgradeAttempts;
    private long begun, entered, externalSince, rewardAt, lastClose;
    private boolean reward, usedBack, closeIssued, externalQualified;
    private long navActionAt, confirmAt, permissionSince, unknownExternalSince, retryAt;
    private Action lastNav=Action.NONE;
    private long partialSince=-1;
    private boolean recentered;
    private int tabAttempts, homeAttempts, revealAttempts, navBackAttempts, confirms, packageChanges, returnAttempts;
    private boolean launchPromptActive;
    private String externalPackage = "";
    private long lastTick;
    Engine(int maxRounds) {this(maxRounds,Mode.PUZZLE);}
    Engine(int maxRounds,Mode mode) {this(maxRounds,mode,false);}
    Engine(int maxRounds,Mode mode,boolean avoidJD) {
        this.avoidJD=avoidJD;
        this.maxRounds=Math.max(1,Math.min(12,maxRounds));
        this.mode=mode==null?Mode.PUZZLE:mode;
    }
    void start(long now) {
        begun=now;rewardAt=lastClose=0; pieces=minuteClaims=earnedMinutes=rounds=dwell=0; lastTick=now; reward=false;
        kind=mode==Mode.MINUTES?Mode.MINUTES:Mode.PUZZLE;baseline=candidateValue=-1;candidateAt=roundStart=0;minuteStage=groupConfirmed=expectedStage=0;upgradeDismissed=false;upgradeDismissAt=0;upgradeAttempts=0;
        lastNav=Action.NONE;partialSince=-1;recentered=false;
        navActionAt=confirmAt=permissionSince=unknownExternalSince=retryAt=0;
        tabAttempts=homeAttempts=revealAttempts=navBackAttempts=confirms=packageChanges=returnAttempts=0;
        resetAd();reviewPageSince=-1;jdCancelledOnce=false;
        go(State.NAVIGATE,now,"自动进入网易云免费听页面");
    }
    boolean expired(long now){return now-begun>=LIMIT_MS;}
    boolean active() { return state != State.IDLE && state != State.DONE && state != State.PAUSED; }
    void invalidateObservation(long now){
        // A gap in observation is not ad viewing time or a reward receipt.
        externalSince=0;browserSince=reviewPageSince=-1;lastTick=now;clearCandidate();
    }
    void stop(long now,String reason) { go(State.PAUSED,now,reason); }
    private void go(State s,long now,String m) { state=s; entered=now; message=m; }
    private Action halt(long now,String m) { stop(now,m); return Action.STOP; }
    private Action done(long now,String m) { go(State.DONE,now,m); return Action.STOP; }
    private void noteReward(long now) {
        if (kind==Mode.PUZZLE && !reward && rewardPhase()) {
            reward=true; pieces++; rewardAt=now;jdCancelledOnce=false;
        }
    }
    void toast(String pkg,String text,long now) {
        if(active()&&Rules.MUSIC.equals(pkg)&&Rules.exact(text,new String[]{
                "恭喜您已成功解锁拼图","恭喜你已成功解锁拼图","已成功解锁拼图"}))noteReward(now);
    }
    private boolean rewardPhase(){
        return state==State.RECHECK||state==State.LOAD_AD||state==State.RETURN_AD||state==State.WAIT_REWARD||state==State.WAIT_JUMP||state==State.EXTERNAL;
    }
    // Save counts and the information needed to check a pending receipt.
    // Do not restore window data, a grant, a verified dwell, or a pending click.
    Progress progress(){
        if(!active()||rounds==0)return null;
        return new Progress(begun,mode,kind,maxRounds,rounds,pieces,minuteClaims,earnedMinutes,
                rewardPhase()&&!reward,minuteStage,baseline,groupConfirmed,roundStart);
    }
    void resume(Progress p,long now){
        if(!p.validAt(now)||p.mode!=mode||p.max!=maxRounds)throw new IllegalArgumentException("invalid progress");
        start(now);
        begun=p.begun;kind=p.kind;rounds=p.rounds;pieces=p.pieces;
        minuteClaims=p.claims;earnedMinutes=p.minutes;
        if(p.pending){
            minuteStage=p.stage;baseline=p.baseline;groupConfirmed=p.group;roundStart=p.roundStart;
            go(State.RECHECK,now,"请回免费听页面，核对中断前的奖励");
        }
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
            reward=true;jdCancelledOnce=false;minuteClaims++;earnedMinutes+=minuteStage;groupConfirmed+=minuteStage;rewardAt=now;clearCandidate();
        }
    }
    private void resetAd(){
        reward=false;usedBack=false;closeIssued=false;externalQualified=false;externalSince=0;externalPackage="";dwell=0;
        browserSince=-1;webDetours=0;lastWebReturn=0;cancelIssued=false;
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
    // A web handoff is not continuous time in the app. Never click or send
    // global Back to the browser, even if it is factory-installed.
    private Action browser(long now){
        externalSince=0;clearCandidate();
        if(browserSince<0){
            browserSince=now;
            if(++webDetours>4)return halt(now,"网页反复跳转，请手动返回网易云");
        }
        message="网页中转，暂停计时，等待目标应用";
        long grace=state==State.EXTERNAL?4000:8000;
        if(now-browserSince<grace)return Action.NONE;
        if(lastWebReturn!=0&&now-lastWebReturn<5000)return Action.NONE;
        if(returnAttempts>=3)return halt(now,"网页未返回，请手动回到网易云");
        returnAttempts++;retryAt=now;
        if(state!=State.NEXT&&state!=State.WAIT_REWARD){
            externalQualified=false;
            go(State.RETURN_AD,now,"网页未自动返回，回网易云核对本轮");
        }else{
            message="网页打断结算，返回网易云核对";
        }
        lastWebReturn=now;
        return Action.RETURN_MUSIC;
    }
    private Action waitForChoice(long now,String why){
        externalSince=0;browserSince=reviewPageSince=-1;launchPromptActive=false;clearCandidate();
        if(permissionSince==0)permissionSince=now;
        if(now-permissionSince>90_000)return halt(now,"等待手动处理超时，未代为授权");
        message=why;return Action.NONE;
    }
    private Action cancelJD(long now,boolean dialog){
        externalQualified=false;externalSince=0;clearCandidate();
        go(State.CANCELLED_JD,now,"已避开京东跳转，等待返回免费听");
        return dialog?Action.CANCEL_LAUNCH:Action.NONE;
    }
    boolean overlayAllowed(String pkg,Action action){
        return active()&&Rules.MUSIC.equals(pkg)&&state!=State.WAIT_JUMP&&state!=State.EXTERNAL
            &&action!=Action.JUMP&&action!=Action.OPEN_AD&&action!=Action.OPEN_MINUTE_CARD
            &&action!=Action.CONFIRM_LAUNCH&&action!=Action.CANCEL_LAUNCH&&action!=Action.RETURN_MUSIC;
    }
    boolean retryingTab(){return lastNav==Action.OPEN_TAB&&tabAttempts>1;}
    private Action navigate(Action action,long now,String why){
        navActionAt=now;lastNav=action;message=why;partialSince=-1;
        return action;
    }
    private Action findFreeListen(Screen s,long now){
        long since=lastNav==Action.NONE?Long.MAX_VALUE:now-navActionAt;
        // The strip can be read before the contents below it. If the timer
        // or puzzle title is already arriving, do not leave the current page.
        boolean partial=Rules.any(s.text,"免费听时长剩余","拼图得24小时免费听");
        boolean loading=Rules.any(s.text,"正在加载","加载中");
        if(s.wrongDaily){
            if(since<1700)return Action.NONE;
            if(navBackAttempts>=2)return halt(now,"多次误入每日推荐，已停止避免循环");
            navBackAttempts++;
            return navigate(Action.NAV_BACK,now,"已进入每日推荐详情，返回后重新找标签");
        }
        if(partial||loading&&(s.tab||lastNav==Action.OPEN_TAB)){
            if(partialSince<0)partialSince=now;
            if(now-partialSince<(partial?10000:5000)){
                message="免费听页面加载中，等待内容显示";return Action.NONE;
            }
            if(partial&&!s.tab){
                message="已检测到免费听内容，请核对任务入口";return Action.NONE;
            }
        }else partialSince=-1;
        if(s.navLoading){
            message="等待导航栏稳定或免费听内容加载";return Action.NONE;
        }
        // Verify the outcome before another gesture. A visible tab after
        // scrolling needs much less time than a page change after a tap.
        long wait=lastNav==Action.OPEN_TAB?(s.tab?3800:6500):
                lastNav==Action.REVEAL_TAB?(s.tab?1050:1800):1700;
        if(since<wait)return Action.NONE;
        if(s.tab&&tabAttempts<(recentered?4:3)){
            tabAttempts++;
            return navigate(Action.OPEN_TAB,now,tabAttempts==1?"打开顶部的免费听标签":"上次未切页，重新打开免费听");
        }
        if(!s.tab&&s.strip&&revealAttempts<(recentered?5:4)){
            revealAttempts++;
            return navigate(Action.REVEAL_TAB,now,"向左滑动顶部标签栏，查找免费听");
        }
        if(!partial&&s.home&&homeAttempts<2){
            boolean retry=tabAttempts>0||revealAttempts>0;
            if(!retry||!recentered){
                if(retry)recentered=true;
                homeAttempts++;
                return navigate(Action.OPEN_HOME,now,retry?"导航没有变化，回首页重新定位":"先回到网易云首页");
            }
        }
        message=tabAttempts>0||revealAttempts>0?"请手动切到顶部免费听标签，识别后继续":"等待识别首页导航栏";
        return Action.NONE;
    }
    Action tick(Screen s,long now) {
        if (!active()) return Action.NONE;
        if (expired(now)) return halt(now,"任务达到12分钟上限，已暂停");
        // Never count an interval during which the screen could not be observed.
        if (now-lastTick>2500)invalidateObservation(now);
        lastTick=now;
        boolean music=Rules.MUSIC.equals(s.pkg);
        boolean puzzle=music && Rules.puzzlePage(s.text);
        boolean panel=music&&Rules.minutePanel(s.text);
        boolean upgrade=music&&Rules.minuteUpgradePopup(s.text);
        boolean page=music && !panel && (puzzle||Rules.freeListenPage(s.text));
        // A confirmation from a secondary app is outside the scope of a
        // NetEase launch. Only an explicit Cancel is allowed for a web hop.
        if(s.permissionPrompt)return waitForChoice(now,"系统请求权限，请手动选择");
        if(s.launchConfirm&&state==State.RECHECK)return waitForChoice(now,"请手动处理外跳并返回免费听页面");
        if(state==State.MINUTE_PANEL&&avoidJD&&music&&panel&&s.cardAvailable&&Rules.mentionsJD(s.text))
            return waitForChoice(now,"当前卡片指向京东，请手动选择其他广告");
        if(s.launchConfirm){
            if(state==State.CANCELLED_JD)return waitForChoice(now,"请手动取消京东跳转");
            if(avoidJD&&Rules.mentionsJD(s.text)&&Rules.fromMusic(s.pkg,s.text)){
                if((state==State.WAIT_JUMP||state==State.LOAD_AD)&&!reward
                        &&Rules.launchPrompt(s.pkg,s.text)&&Rules.any(s.text,Rules.CANCEL_LAUNCH))
                    return cancelJD(now,true);
                return waitForChoice(now,"未自动打开京东，请手动处理");
            }
            if(state==State.EXTERNAL&&Rules.jdPackage(externalPackage)&&!cancelIssued&&!reward
                    &&Rules.jdWebPrompt(s.pkg,s.text)&&Rules.any(s.text,Rules.CANCEL_LAUNCH)){
                externalSince=0;browserSince=-1;clearCandidate();cancelIssued=true;
                message="取消京东二次网页跳转，等待原应用恢复";
                return Action.CANCEL_LAUNCH;
            }
            if(!Rules.autoOpen(s.pkg,s.text))
                return waitForChoice(now,"未自动打开，请手动处理外部跳转");
        }else cancelIssued=false;
        if (permissionSince!=0) {
            entered += Math.max(0,now-permissionSince);
            permissionSince=0;externalSince=0;
        }
        if (s.launchConfirm) {
            externalSince=0;browserSince=-1;clearCandidate();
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
        if(Rules.browserPackage(s.pkg)&&(state==State.WAIT_JUMP||state==State.EXTERNAL
                ||state==State.LOAD_AD||state==State.WAIT_REWARD||state==State.NEXT))return browser(now);
        browserSince=-1;
        if (page && Rules.pieceReward(s.text)) noteReward(now);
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
        if(music&&state==State.NAVIGATE){
            if(now-entered>70_000)return halt(now,"未能确认免费听入口，请手动打开免费听页面后再试");
            if(Rules.startupAd(s.text)){
                message="等待网易云开屏广告结束";return Action.NONE;
            }
        }
        if (music && mode==Mode.PUZZLE && Rules.goal(s.text)) return done(now,"页面显示拼图目标已完成或剩余时长接近24小时，请核对");
        if (page && (state==State.NAVIGATE||state==State.NEXT)) {
            if(choose(s)==Mode.MINUTES&&Rules.minuteDailyLimit(s.text))return done(now,"30分钟任务显示已达领取上限");
            // Auto mode switches only on an actual puzzle-limit message, not a large remaining balance.
        }
        if (s.pkg.isEmpty()) {
            reviewPageSince=-1;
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
                        navBackAttempts++;return navigate(Action.NAV_BACK,now,"关闭已有面板，重新读取剩余时长");
                    }
                    return Action.NONE;
                }
                if(rounds>0&&page&&Rules.pieceReward(s.text)){
                    if(now-entered>16_000)return halt(now,"上一轮提示仍显示，请核对后继续");
                    message="等待上一轮奖励提示消失";return Action.NONE;
                }
                if (page && ready(s)) return launch(now,s);
                if(page){
                    message=choose(s)==Mode.MINUTES&&s.remaining<0?"等待识别免费听剩余时长":"已打开免费听，等待任务入口加载";
                    return Action.NONE;
                }
                return findFreeListen(s,now);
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
                    if(avoidJD&&Rules.mentionsJD(s.text))return cancelJD(now,false);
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
            case CANCELLED_JD:
                // Opt-in fallback. One bounded retry from the original entry,
                // charging each real attempt and granting no local credit.
                if(now-entered>25_000)return halt(now,"未返回免费听，请手动关闭这条广告");
                if(!music)return Action.NONE;
                if(page||panel&&kind==Mode.MINUTES){
                    if(rounds>=maxRounds||jdCancelledOnce)return halt(now,"已避开京东，本轮未计奖励，停止重复尝试");
                    if(now-entered<2000)return Action.NONE;
                    jdCancelledOnce=true;
                    go(panel?State.MINUTE_PANEL:State.NEXT,now,"本轮未计奖励，核对下一条入口");
                    return Action.NONE;
                }
                if(!closeIssued&&s.close&&Rules.adContext(s.text)&&now-entered>=1000){
                    closeIssued=true;return Action.CLOSE_AD;
                }
                message="已阻止外跳，请关闭当前广告后回到免费听";
                return Action.NONE;
            case RECHECK:
                // The user explicitly chose to spend the remaining attempts.
                // Reconcile visible evidence before advancing. No automatic
                // click on the interrupted ad, grant dialog or external page.
                if(now-entered>60_000)return halt(now,"未回到免费听页面，请核对中断前的奖励");
                if(!music||(!page&&!(panel&&kind==Mode.MINUTES))){
                    reviewPageSince=-1;message="请手动回到网易云免费听页面核对本轮";return Action.NONE;
                }
                if(reward&&page){go(State.NEXT,now,confirmedMessage());return Action.NONE;}
                if(reviewPageSince<0)reviewPageSince=now;
                if(now-reviewPageSince<4000)return Action.NONE;
                if(rounds>=maxRounds)return halt(now,"中断的广告未确认到账，已用完本次轮数");
                if(panel){
                    go(State.MINUTE_PANEL,now,"重新读取卡片，中断的广告仍占一轮");
                }else{
                    go(State.NEXT,now,"未确认中断的奖励，继续剩余轮次");
                }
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
        if(action==Action.CANCEL_LAUNCH){message="未能取消外跳，请手动取消";return;}
        if (action==Action.OPEN_HOME || action==Action.OPEN_TAB || action==Action.REVEAL_TAB || action==Action.NAV_BACK || action==Action.RETURN_MUSIC || action==Action.DISMISS_MINUTE_UPGRADE || action==Action.CONFIRM_LAUNCH) {
            message="操作尚未成功，等待界面更新后重试";return;
        }
        stop(now,"无法安全执行 "+action+"，请手动处理后重新启动");
    }
}
