package dev.cloudlisten.helper;

/** Do not store an inventory of unrelated apps. Also sanitize pre-upgrade logs on display. */
final class DiagnosticPrivacy {
    static String label(String pkg){
        if(pkg==null||pkg.isEmpty())return "未知";
        switch(pkg){
            case "网易云音乐": case "云听助手": case "京东": case "系统弹窗":
            case "其他应用": case "浏览器": case "未知": case "系统界面": return pkg;
            case Rules.MUSIC: return "网易云音乐";
            case Rules.SELF: return "云听助手";
            default:
                if(Rules.jdPackage(pkg))return "京东";
                if(Rules.browserPackage(pkg))return "浏览器";
                if(Rules.systemDialogHost(pkg))return "系统弹窗";
                return Rules.blockedPackage(pkg)?"系统界面":"其他应用";
        }
    }
    static String history(String input){
        if(input==null||input.isEmpty())return "";
        StringBuilder result=new StringBuilder();
        for(String line:input.split("\\n")){
            String[] columns=line.split(" \\| ",-1);
            if(columns.length!=6)continue;
            columns[2]=label(columns[2]);
            if(result.length()>0)result.append('\n');
            for(int i=0;i<columns.length;i++){
                if(i!=0)result.append(" | ");
                result.append(columns[i]);
            }
        }
        return result.toString();
    }
}
