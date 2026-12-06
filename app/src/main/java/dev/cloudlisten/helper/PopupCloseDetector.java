package dev.cloudlisten.helper;

/** Detect the actual close glyph beside a recognized receipt title.
 * No fixed model coordinates: search a bounded title-relative region.
 * A candidate must show a round, darker disc and four light diagonal
 * arms; a plain dot, button, text or unrelated lower ad close is rejected.
 */
final class PopupCloseDetector {
    interface Pixels {int get(int x,int y);}
    static final class Hit {
        final int x,y,radius;
        Hit(int x,int y,int radius){this.x=x;this.y=y;this.radius=radius;}
    }
    private static int lum(int c){return (((c>>16)&255)*3+((c>>8)&255)*6+(c&255))/10;}
    private static int at(Pixels p,int x,int y,int r,double dx,double dy){
        return lum(p.get(x+(int)Math.round(r*dx),y+(int)Math.round(r*dy)));
    }
    static Hit find(int w,int h,int l,int t,int right,int b,Pixels p){
        int th=b-t,ty=(t+b)/2;
        if(w<=0||h<=0||th<8||right<=l||right-l<w*.25||right>w*.91||ty<h*.20||ty>h*.87)return null;
        int minR=Math.max(5,(int)(th*.43)),maxR=Math.min((int)(w*.065),(int)(th*1.0));
        int step=Math.max(2,th/10);double best=0;Hit hit=null;
        for(int r=minR;r<=maxR;r+=Math.max(2,th/12)){
            int x0=Math.max(right+r/3,(int)(w*.68)),x1=Math.min(w-r*2,(int)(w*.95));
            int y0=Math.max(r*2,ty-th),y1=Math.min(h-r*2,ty+th);
            for(int x=x0;x<=x1;x+=step)for(int y=y0;y<=y1;y+=step){
                double disk=0,outer=0;int edges=0;
                for(int i=0;i<8;i++){
                    double a=i*Math.PI/4,dx=Math.cos(a),dy=Math.sin(a);
                    int inner=at(p,x,y,r,.72*dx,.72*dy),out=at(p,x,y,r,1.28*dx,1.28*dy);
                    disk+=inner;outer+=out;if(out-inner>=12)edges++;
                }
                disk/=8;outer/=8;
                if(edges<6||outer-disk<17)continue;
                int arms=0;double diag=0,axis=0;
                for(int sx:new int[]{-1,1})for(int sy:new int[]{-1,1}){
                    int value=0;
                    for(double d:new double[]{.22,.30,.38,.46})value=Math.max(value,at(p,x,y,r,sx*d,sy*d));
                    if(value-disk>=25)arms++;diag+=value;
                }
                for(int i=0;i<4;i++){
                    double a=i*Math.PI/2;axis+=at(p,x,y,r,.36*Math.cos(a),.36*Math.sin(a));
                }
                if(arms!=4||diag/4-axis/4<21||at(p,x,y,r,0,0)-disk<15)continue;
                double score=(outer-disk)+(diag-axis)/4.0+edges*3;
                if(score>best){best=score;hit=new Hit(x,y,r);}
            }
        }
        return hit;
    }
}
