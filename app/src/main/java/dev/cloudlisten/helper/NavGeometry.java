package dev.cloudlisten.helper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Pure geometry. The free-listening navigation label and the recommendation
 * card badge can contain identical text; only a corroborated navigation row
 * is eligible. Screen positions are normalized to the current display.
 */
final class NavGeometry {
    static final class Token {
        final String text,key; final int l,t,r,b;
        final boolean selected,ocr;
        Token(String text,int l,int t,int r,int b){this(text,l,t,r,b,false,false);}
        Token(String text,int l,int t,int r,int b,boolean selected,boolean ocr){
            this.text=Rules.norm(text);this.l=l;this.t=t;this.r=r;this.b=b;
            this.key=base(this.text);this.ocr=ocr;
            this.selected=!this.text.contains("未选中")&&(selected||this.text.contains("已选中")||this.text.endsWith("选中"));
        }
        int x(){return (l+r)/2;} int y(){return (t+b)/2;}
        int w(){return r-l;} int h(){return b-t;}
    }
    static final class Row {
        final int y,left,right,tolerance; final List<Integer> targets; final int anchors;
        Row(int y,int left,int right,int tolerance,List<Integer> targets,int anchors){
            this.y=y;this.left=left;this.right=right;this.tolerance=tolerance;this.targets=targets;this.anchors=anchors;
        }
    }
    // Strip only complete accessibility role/state descriptions. A feed
    // title such as “免费听推荐” must never resolve to a tab.
    private static final Pattern ROLE=Pattern.compile("(?:未选中|已选中|选中|标签页|标签|选项卡|按钮){1,4}$");
    private static String base(String t){
        if(t.length()>32)return "";
        return ROLE.matcher(t).replaceFirst("");
    }
    static boolean knownNavWord(String text){
        String s=base(Rules.norm(text));
        return is(s,Rules.STRIP)||is(s,Rules.TAB)||is(s,Rules.HOME)||is(s,Rules.HOME_PEERS);
    }
    private static boolean is(String key,String[] names){
        for(String name:names)if(key.equals(name))return true;
        return false;
    }
    private static boolean valid(Token t,int w,int h) {
        return t.l>=0&&t.r<=w&&t.t>=0&&t.b<=h&&t.w()>0&&t.h()>0&&
            t.w()<=w*.35&&t.h()<=(t.ocr?Math.min(h*.065,w*.12):Math.min(h*.10,w*.22));
    }
    private static boolean header(Token t,int w,int h){
        // Accessibility may give the entire touch area rather than the
        // small text box. Do not extend the header down into the feed.
        return valid(t,w,h)&&t.y()>=h*.025&&t.y()<=h*(t.h()>w*.12?.125:.145)&&t.x()>=w*.085&&t.x()<=w*.915;
    }
    private static boolean anchor(Token t){return is(t.key,Rules.STRIP);}
    private static boolean strong(Token t){return "音乐".equals(t.key)||"播客".equals(t.key)||"听书".equals(t.key)||"梵克雅宝".equals(t.key);}
    static Row top(List<Token> tokens,int w,int h) {
        if(w<=0||h<=0)return null;
        int tol=Math.max(4,(int)Math.min(h*.013,w*.026));
        Row best=null;
        for(Token seed:tokens){
            if(!header(seed,w,h)||!anchor(seed))continue;
            Map<String,Token> peers=new LinkedHashMap<>();
            for(Token t:tokens)if(header(t,w,h)&&anchor(t)&&Math.abs(t.y()-seed.y())<=tol){
                String key=t.key;Token old=peers.get(key);
                if(old==null||Math.abs(t.y()-seed.y())<Math.abs(old.y()-seed.y()))peers.put(key,t);
            }
            if(peers.size()<2||peers.values().stream().noneMatch(NavGeometry::strong))continue;
            int left=w,right=0,lo=w,hi=0,sum=0;
            for(Token t:peers.values()){left=Math.min(left,t.l);right=Math.max(right,t.r);lo=Math.min(lo,t.x());hi=Math.max(hi,t.x());sum+=t.y();}
            if(hi-lo<w*.10||right-left<w*.16)continue;
            int y=sum/peers.size();List<Integer> targets=new ArrayList<>();
            // Require the target to share the anchor baseline. No isolated
            // "免费听" in a card, status banner, playlist or song description.
            for(int i=0;i<tokens.size();i++){
                Token t=tokens.get(i);
                if(!header(t,w,h)||Math.abs(t.y()-y)>tol||!is(t.key,Rules.TAB))continue;
                // A clipped side label can retain its full accessibility name.
                // Keep clear of the menu and search affordances at both ends.
                if(t.x()<w*.12||t.x()>w*.88||t.w()<w*.055||t.w()<t.h()*(t.ocr?.8:.60))continue;
                boolean overlaps=false;
                for(Token q:peers.values())if(Math.abs(q.x()-t.x())<w*.065){overlaps=true;break;}
                if(!overlaps)targets.add(i);
            }
            Row row=new Row(y,Math.max((int)(w*.10),left-(int)(w*.025)),Math.min((int)(w*.90),right+(int)(w*.025)),tol,targets,peers.size());
            if(best==null||row.anchors>best.anchors||row.anchors==best.anchors&&row.y<best.y)best=row;
        }
        return best;
    }
    static List<Integer> home(List<Token> tokens,int w,int h){
        List<Integer> found=new ArrayList<>();
        if(w<=0||h<=0)return found;
        int tol=Math.max(4,(int)Math.min(h*.014,w*.03));
        for(int i=0;i<tokens.size();i++){
            Token t=tokens.get(i);
            if(!valid(t,w,h)||t.y()<h*.82||t.y()>h*.98||t.x()<w*.055||t.x()>w*.35||t.w()<w*.04||!is(t.key,Rules.HOME))continue;
            Map<String,Token> peers=new LinkedHashMap<>();
            for(Token q:tokens)if(valid(q,w,h)&&Math.abs(q.y()-t.y())<=tol&&q.x()>t.x()+w*.12&&is(q.key,Rules.HOME_PEERS))peers.put(q.key,q);
            int left=w,right=0;
            for(Token peer:peers.values()){left=Math.min(left,peer.x());right=Math.max(right,peer.x());}
            if(right-left>=w*.10)found.add(i);
        }
        return found;
    }
}
