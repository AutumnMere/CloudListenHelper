package dev.cloudlisten.helper;

import java.util.List;

/** The task title and card button share text. Pair a dwell label with its
 * local reward badge and button, never click a heading or unrelated content. */
final class MinuteGeometry {
    static final class Card {
        final int amount,dwell,button;
        Card(int amount,int dwell,int button){this.amount=amount;this.dwell=dwell;this.button=button;}
    }
    static Card choose(List<NavGeometry.Token> tokens,int w,int h){
        if(w<=0||h<=0)return new Card(0,0,-1);
        int head=-1,dwell=0,amount=0;
        for(int i=0;i<tokens.size();i++){
            var t=tokens.get(i);int d=Rules.cardDwell(t.text);
            if(d==0||t.y()<h*.16||t.y()>h*.94||t.x()>w*.8)continue;
            int value=Rules.cardAmount(t.text);
            if(value==0)for(var badge:tokens){
                int n=Rules.cardAmount(badge.text);
                if(n>0&&badge.x()>t.x()+w*.12&&Math.abs(badge.y()-t.y())<=Math.max(h*.015,w*.028)){
                    if(value!=0&&value!=n){value=0;break;}value=n;
                }
            }
            if(value==0)continue;
            if(head<0||t.y()<tokens.get(head).y()){
                head=i;amount=value;dwell=d;
            }
        }
        if(head<0)return new Card(0,0,-1);
        var first=tokens.get(head);
        int bottom=h;
        for(var t:tokens)if(Rules.cardDwell(t.text)>0&&t.y()>first.y()+h*.055)bottom=Math.min(bottom,t.t);
        int button=-1;
        for(int i=0;i<tokens.size();i++){
            var t=tokens.get(i);
            if(!Rules.exact(t.text,Rules.MINUTE_CARD_BUTTON)||t.y()<=first.y()+Math.max(h*.035,first.h())||
                t.y()>=bottom||t.y()>h*.97||t.x()<w*.15||t.x()>w*.85)continue;
            if(button<0||t.y()<tokens.get(button).y())button=i;
        }
        return new Card(amount,dwell,button);
    }
    static int upgradeClose(List<NavGeometry.Token> tokens,int w,int h){
        for(var title:tokens)if(Rules.any(title.text,"恭喜获得60分钟免费听","恭喜获得60分免费听")){
            int index=-1;double best=Double.MAX_VALUE;
            for(int i=0;i<tokens.size();i++){
                var t=tokens.get(i);
                if(!Rules.exact(t.text,Rules.CLOSE)||t.x()<=Math.max(title.r,title.x()+w*.14)||
                    Math.abs(t.y()-title.y())>Math.min(h*.05,w*.10)||t.x()<w*.68)continue;
                double distance=Math.abs(t.y()-title.y());
                if(distance<best){best=distance;index=i;}
            }
            if(index>=0)return index;
        }
        return -1;
    }
}
