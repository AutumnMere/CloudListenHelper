package dev.cloudlisten.helper;

/** A single local, user-resumable run. Contains no text, package history or images. */
final class Progress {
    final long begun,roundStart;
    final Engine.Mode mode,kind;
    final int max,rounds,pieces,claims,minutes,stage,baseline,group;
    final boolean pending;

    Progress(long begun,Engine.Mode mode,Engine.Mode kind,int max,int rounds,int pieces,
             int claims,int minutes,boolean pending,int stage,int baseline,int group,long roundStart){
        this.begun=begun;this.mode=mode;this.kind=kind;this.max=max;this.rounds=rounds;
        this.pieces=pieces;this.claims=claims;this.minutes=minutes;
        this.pending=pending;this.stage=stage;this.baseline=baseline;this.group=group;this.roundStart=roundStart;
    }
    boolean validAt(long now){
        if(begun<0||now<begun||now-begun>=Engine.LIMIT_MS||max<1||max>12||rounds<1||rounds>max)return false;
        if(pieces<0||pieces>rounds||claims<0||claims>rounds||pieces+claims+(pending?1:0)>rounds)return false;
        if(minutes<30*claims||minutes>60*claims||minutes%30!=0)return false;
        if(kind==Engine.Mode.AUTO||mode!=Engine.Mode.AUTO&&kind!=mode)return false;
        if(stage!=0&&stage!=30&&stage!=60||group<0||group>90||group%30!=0)return false;
        if(pending&&kind==Engine.Mode.MINUTES&&(stage==0||baseline<0||roundStart<begun||roundStart>now))return false;
        return pending||rounds<max;
    }
    String encode(long boot){
        return "1/"+boot+"/"+begun+"/"+mode+"/"+kind+"/"+max+"/"+rounds+"/"+pieces+"/"+claims+"/"
                +minutes+"/"+(pending?1:0)+"/"+stage+"/"+baseline+"/"+group+"/"+roundStart;
    }
    static Progress decode(String value,long boot,long now){
        if(value==null||value.length()>240||boot<0)return null;
        try{
            String[] a=value.split("/",-1);
            if(a.length!=15||!"1".equals(a[0])||Long.parseLong(a[1])!=boot
                    ||!("0".equals(a[10])||"1".equals(a[10])))return null;
            Progress p=new Progress(Long.parseLong(a[2]),Engine.Mode.valueOf(a[3]),Engine.Mode.valueOf(a[4]),
                    Integer.parseInt(a[5]),Integer.parseInt(a[6]),Integer.parseInt(a[7]),Integer.parseInt(a[8]),
                    Integer.parseInt(a[9]),"1".equals(a[10]),Integer.parseInt(a[11]),
                    Integer.parseInt(a[12]),Integer.parseInt(a[13]),Long.parseLong(a[14]));
            return p.validAt(now)?p:null;
        }catch(IllegalArgumentException e){return null;}
    }
}
