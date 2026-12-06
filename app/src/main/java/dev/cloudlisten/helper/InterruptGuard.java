package dev.cloudlisten.helper;

/** A feedback interruption is not necessarily service revocation.
 * No operation is allowed until a fresh, stable, authorized window is observed.
 * Revocation or repeated interruption ends the task; never reopen permissions.
 */
final class InterruptGuard {
    enum Decision { READY, WAIT, RECOVERED, STOP }
    private long since=-1, lastInterrupt=-1, stableSince=-1;
    private int repeat;
    private String stableWindow="";
    void reset(){since=lastInterrupt=stableSince=-1;repeat=0;stableWindow="";}
    boolean pending(){return since>=0;}
    boolean interrupt(long now){
        repeat=lastInterrupt>=0&&now-lastInterrupt<15000?repeat+1:1;
        lastInterrupt=now;since=now;stableSince=-1;stableWindow="";
        return repeat<3;
    }
    Decision check(long now,boolean connected,int authorization,String window){
        // -1 means the OS did not expose a readable setting; do not treat
        // that as a grant when recovering from an interruption.
        if(!connected||authorization==0)return Decision.STOP;
        if(!pending())return Decision.READY;
        if(now-since>=12000)return Decision.STOP;
        if(authorization!=1||window==null||window.isEmpty()||now-since<1800){
            stableSince=-1;stableWindow="";return Decision.WAIT;
        }
        if(!window.equals(stableWindow)){stableWindow=window;stableSince=now;return Decision.WAIT;}
        if(now-stableSince<700)return Decision.WAIT;
        since=-1;stableSince=-1;stableWindow="";return Decision.RECOVERED;
    }
}
