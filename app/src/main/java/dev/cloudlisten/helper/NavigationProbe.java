package dev.cloudlisten.helper;

import java.util.List;

/** Turns observations in one Music window into a stable navigation target.
 * No screen text, screenshot or node is kept between polls. */
final class NavigationProbe {
    static final class Result {
        final NavGeometry.Row row;
        final int tab,home;
        final boolean waiting,canSwipe;
        Result(NavGeometry.Row row,int tab,int home,boolean waiting,boolean canSwipe){
            this.row=row;this.tab=tab;this.home=home;this.waiting=waiting;this.canSwipe=canSwipe;
        }
    }
    private long generation=-1,first,last,selectionSince=-1;
    private int width,height,kind,x,y;
    private int swipesAtEdge,edgeLeft,edgeRight,edgeY;
    private long swipeGeneration=-1;

    // Co-located tree text, content description and OCR are the same
    // target. Conflicting coordinates must not cause a click or swipe.
    private static int unique(List<NavGeometry.Token> tokens,List<Integer> indices,int w,int h){
        int found=-1;
        for(int i:indices){
            NavGeometry.Token next=tokens.get(i);
            if(found>=0){
                NavGeometry.Token old=tokens.get(found);
                if(Math.abs(next.x()-old.x())>w*.04||Math.abs(next.y()-old.y())>h*.018)return -2;
                if(!old.ocr&&next.ocr||old.ocr==next.ocr&&!next.selected)continue;
            }
            found=i;
        }
        return found;
    }
    private boolean sameEdge(NavGeometry.Row row){
        return row!=null&&Math.abs(row.left-edgeLeft)<=width*.035&&Math.abs(row.right-edgeRight)<=width*.035
                &&Math.abs(row.y-edgeY)<=height*.012;
    }
    void afterSwipe(NavGeometry.Row row,long nextGeneration){
        swipesAtEdge=sameEdge(row)?swipesAtEdge+1:1;
        edgeLeft=row.left;edgeRight=row.right;edgeY=row.y;
        swipeGeneration=nextGeneration;
    }
    Result inspect(List<NavGeometry.Token> tokens,int w,int h,long epoch,long now,boolean useOcr,long firstOfPair){
        NavGeometry.Row row=NavGeometry.top(tokens,w,h);
        int tab=row==null?-1:unique(tokens,row.targets,w,h);
        int home=unique(tokens,NavGeometry.home(tokens,w,h),w,h);
        boolean ambiguous=tab==-2||tab<0&&row==null&&home==-2;
        boolean newWindow=epoch!=generation||w!=width||h!=height||now-last>2000||now<last;
        if(epoch!=swipeGeneration||w!=width||h!=height)swipesAtEdge=0;
        int type=tab>=0?1:row!=null?2:home>=0?3:0;
        NavGeometry.Token point=tab>=0?tokens.get(tab):home>=0&&row==null?tokens.get(home):null;
        int cx=point!=null?point.x():row!=null?(row.left+row.right)/2:0;
        int cy=point!=null?point.y():row!=null?row.y:0;
        if(newWindow||type!=kind||Math.abs(cx-x)>w*.025||Math.abs(cy-y)>h*.01||ambiguous){
            first=now;kind=type;x=cx;y=cy;
        }
        if(tab<0||!tokens.get(tab).selected)selectionSince=-1;
        else if(newWindow||selectionSince<0)selectionSince=now;
        generation=epoch;last=now;width=w;height=h;
        boolean stalled=swipesAtEdge>=2&&sameEdge(row);
        // Never swipe away a target before OCR can see it. A failed
        // screenshot must not permanently block a verified tree-only row.
        boolean pendingOcr=tab<0&&useOcr&&firstOfPair<first&&now-first<3000;
        boolean waiting=ambiguous||type!=0&&(now-first<300||pendingOcr||
                selectionSince>=0&&now-selectionSince<8000);
        return new Result(row,tab,home,waiting,row!=null&&!stalled&&!ambiguous);
    }
}
