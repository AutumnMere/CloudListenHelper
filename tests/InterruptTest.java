package dev.cloudlisten.helper;
import static dev.cloudlisten.helper.InterruptGuard.Decision.*;
import static dev.cloudlisten.helper.Engine.Action.NONE;
import static dev.cloudlisten.helper.Engine.Action.RETURN_MUSIC;

public final class InterruptTest {
    static int checks;
    static void eq(Object got,Object expected,String name){
        checks++;if(!expected.equals(got))throw new AssertionError(name+" expected="+expected+" actual="+got);
    }
    public static void main(String[] args){
        InterruptGuard g=new InterruptGuard();
        eq(g.check(1000,true,1,"music:1"),READY,"normal");
        eq(g.interrupt(2000),true,"first interrupt");
        eq(g.check(2100,true,1,"external:2"),WAIT,"no early actions");
        eq(g.check(3900,true,-1,"external:2"),WAIT,"unknown permission not grant");
        eq(g.check(4000,true,1,"external:2"),WAIT,"first fresh observation");
        eq(g.check(4400,true,1,"external:3"),WAIT,"window changed");
        eq(g.check(5000,true,1,"external:3"),WAIT,"not yet stable");
        eq(g.check(5200,true,1,"external:3"),RECOVERED,"authorized stable window");
        eq(g.check(5300,true,0,"external:3"),STOP,"real authorization revoked");
        eq(g.check(5400,false,1,"external:3"),STOP,"service disconnected");
        g.reset();g.interrupt(2000);
        eq(g.check(13999,true,1,""),WAIT,"blocked root");
        eq(g.check(14000,true,1,""),STOP,"blocked root timeout");
        g.reset();eq(g.interrupt(1000),true,"first");
        eq(g.interrupt(2000),true,"second");
        eq(g.interrupt(3000),false,"third consecutive interruption");
        g.reset();eq(g.interrupt(1000),true,"initial");
        eq(g.interrupt(17000),true,"not consecutive");
        Engine e=EngineTest.jump(8);
        eq(e.tick(EngineTest.ext(EngineTest.TAO),3000),NONE,"external observed");
        for(long t=3500;t<=11000;t+=500)eq(e.tick(EngineTest.ext(EngineTest.TAO),t),NONE,"before interrupted dwell");
        e.invalidateObservation(11100);
        // Even a short observation gap, below the old 2.5s threshold,
        // must not carry over the previous advertising time.
        eq(e.tick(EngineTest.ext(EngineTest.TAO),11500),NONE,"restart dwell");
        for(long t=12000;t<21500;t+=500)eq(e.tick(EngineTest.ext(EngineTest.TAO),t),NONE,"no premature return");
        eq(e.tick(EngineTest.ext(EngineTest.TAO),21500),RETURN_MUSIC,"actual new dwell complete");
        eq(e.pieces,0,"interruption cannot manufacture reward");
        System.out.println("PASS: "+checks+" accessibility interruption, revocation and timing assertions");
    }
}
