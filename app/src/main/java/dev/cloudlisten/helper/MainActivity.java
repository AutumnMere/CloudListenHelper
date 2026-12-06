package dev.cloudlisten.helper;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

public final class MainActivity extends Activity {
    private static final int PAPER=0xfff5f4f1, INK=0xff242322, SECOND=0xff77716e, RED=0xffc72f3d, BORDER=0xffe5e1dd, WHITE=0xffffffff;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private TextView serviceState, runState, count, limitValue, goalTitle, diagnosticState;
    private long lastDiagnosticRefresh=0;
    private android.widget.RadioGroup modeGroup;
    private static final int MODE_PUZZLE=401,MODE_MINUTES=402,MODE_AUTO=403;
    private Button start, settings, stop;
    private SeekBar rounds;
    private CheckBox ocr, consent;
    private LinearLayout content;
    private final Runnable refresh=new Runnable(){public void run(){update();handler.postDelayed(this,450);}};
    @Override public void onCreate(Bundle saved){super.onCreate(saved);getWindow().setStatusBarColor(PAPER);getWindow().setNavigationBarColor(PAPER);
        if(Build.VERSION.SDK_INT>=26)getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        ScrollView sc=new ScrollView(this);sc.setFillViewport(true);sc.setBackgroundColor(PAPER);sc.setClipToPadding(false);
        content=new LinearLayout(this);content.setOrientation(LinearLayout.VERTICAL);content.setPadding(dp(22),dp(22),dp(22),dp(28));sc.addView(content,new ScrollView.LayoutParams(-1,-2));setContentView(sc);
        if(Build.VERSION.SDK_INT>=35)sc.setOnApplyWindowInsetsListener((v,insets)->{android.graphics.Insets i=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());v.setPadding(i.left,i.top,i.right,i.bottom);return insets;});
        TextView eyebrow=text("CLOUD LISTEN  /  0.1.7",11,RED,true);content.addView(eyebrow);space(content,8);
        content.addView(text("云听助手",34,INK,true));space(content,5);content.addView(text("免费听 · 拼图 / 30分钟任务辅助",15,SECOND,false));space(content,24);
        LinearLayout hero=panel();content.addView(hero);hero.addView(text("本次目标",12,SECOND,false));space(hero,5);goalTitle=text("24 小时免费听",27,INK,true);hero.addView(goalTitle);space(hero,16);
        count=text("拼图 0 · 时长 0 分钟",18,RED,true);hero.addView(count);space(hero,5);runState=text("尚未启动",13,SECOND,false);hero.addView(runState);space(content,14);
        LinearLayout permission=panel();content.addView(permission);permission.addView(text("01  ·  服务权限",14,INK,true));space(permission,8);serviceState=text("等待检查",14,SECOND,false);permission.addView(serviceState);space(permission,12);
        settings=button("打开无障碍设置",false);permission.addView(settings);settings.setOnClickListener(v->startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));space(permission,12);
        diagnosticState=text("暂无中断记录",12,SECOND,false);permission.addView(diagnosticState);space(permission,8);
        Button copyDiagnostic=button("复制中断诊断",false);permission.addView(copyDiagnostic);
        copyDiagnostic.setOnClickListener(v->{
            android.content.ClipboardManager cm=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
            if(cm!=null){cm.setPrimaryClip(android.content.ClipData.newPlainText("云听助手诊断",AccessDiagnostics.report(this,ListenService.current()!=null)));
                android.widget.Toast.makeText(this,"诊断已复制，可手动发送",android.widget.Toast.LENGTH_SHORT).show();}
        });space(content,14);
        LinearLayout options=panel();content.addView(options);options.addView(text("02  ·  任务设置",14,INK,true));space(options,12);
        modeGroup=new android.widget.RadioGroup(this);modeGroup.setOrientation(LinearLayout.VERTICAL);
        addMode("拼图得24小时",MODE_PUZZLE);addMode("领时长（30+60分钟）",MODE_MINUTES);addMode("拼图优先，明确达到每日上限后切换",MODE_AUTO);
        options.addView(modeGroup);space(options,8);
        LinearLayout line=new LinearLayout(this);line.setGravity(Gravity.CENTER_VERTICAL);TextView limit=text("本次最多广告轮数",14,INK,false);line.addView(limit,new LinearLayout.LayoutParams(0,-2,1));limitValue=text("8 轮",14,RED,true);line.addView(limitValue);options.addView(line);
        rounds=new SeekBar(this);rounds.setMax(11);rounds.setProgress(7);options.addView(rounds,new LinearLayout.LayoutParams(-1,dp(46)));rounds.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onStartTrackingTouch(SeekBar s){}public void onStopTrackingTouch(SeekBar s){}public void onProgressChanged(SeekBar s,int n,boolean u){limitValue.setText((n+1)+" 轮");}});
        ocr=new CheckBox(this);ocr.setText("本地 OCR 补充识别（Android 11+）");ocr.setTextColor(INK);ocr.setTextSize(13);ocr.setChecked(Build.VERSION.SDK_INT>=30);ocr.setEnabled(Build.VERSION.SDK_INT>=30);options.addView(ocr);space(options,5);
        options.addView(text("自动寻找免费听标签；跨应用打开确认自动处理。仅识别网易云页面及系统跳转弹窗，外部广告应用只检查包名。",12,SECOND,false));space(content,18);
        android.content.SharedPreferences prefs=getSharedPreferences("settings",MODE_PRIVATE);
        int savedMode=prefs.getInt("mode",MODE_PUZZLE);
        modeGroup.check(savedMode==MODE_MINUTES||savedMode==MODE_AUTO?savedMode:MODE_PUZZLE);
        modeGroup.setOnCheckedChangeListener((group,id)->{prefs.edit().putInt("mode",id).apply();updateGoal();});
        updateGoal();
        rounds.setProgress(Math.max(0,Math.min(11,prefs.getInt("rounds",8)-1)));
        ocr.setChecked(Build.VERSION.SDK_INT>=30&&prefs.getBoolean("ocr",true));
        consent=new CheckBox(this);consent.setText("我同意在本机运行前台辅助、自动打开广告所需的外部应用。真实隐私权限仍由我本人决定。自动化可能违反活动规则。");consent.setTextSize(13);consent.setTextColor(INK);consent.setChecked(prefs.getBoolean("consent",false));content.addView(consent);space(content,14);
        start=button("开始任务",true);content.addView(start);start.setOnClickListener(v->{
            ListenService s=ListenService.current();if(s!=null&&consent.isChecked()){
                prefs.edit().putBoolean("consent",true).putInt("rounds",rounds.getProgress()+1).putBoolean("ocr",ocr.isChecked()).apply();
                s.startRun(rounds.getProgress()+1,ocr.isChecked(),selectedMode());
            }update();
        });space(content,8);
        stop=button("停止当前任务",false);content.addView(stop);stop.setOnClickListener(v->{ListenService s=ListenService.current();if(s!=null)s.stop("已手动停止");update();});
        consent.setOnCheckedChangeListener((v,checked)->{prefs.edit().putBoolean("consent",checked).apply();update();});space(content,16);
        content.addView(text("使用说明：先在无障碍设置启用服务，再手动启动任务。保持屏幕点亮；锁屏、无法识别的广告或奖励未确认时会暂停。Android 13+ 侧载安装可能需要在系统应用详情中允许受限设置（是否提供此选项由系统决定）。",12,SECOND,false));space(content,12);
        content.addView(text("开发预览版 · 非网易云官方应用",11,SECOND,false));update();
    }
    @Override public void onResume(){super.onResume();lastDiagnosticRefresh=-2000;handler.removeCallbacks(refresh);handler.post(refresh);}
    @Override public void onPause(){handler.removeCallbacks(refresh);super.onPause();}
    private void update(){if(start==null)return;ListenService s=ListenService.current();boolean available=s!=null, active=available&&s.running();
        int configured=AccessDiagnostics.configured(this);
        serviceState.setText(available&&configured!=0?"已连接，可以启动任务":
            configured==1?"系统设置已启用，但服务未连接":"未连接，请检查系统无障碍授权");
        serviceState.setTextColor(available&&configured!=0?0xff36734d:SECOND);
        long t=android.os.SystemClock.elapsedRealtime();
        if(diagnosticState!=null&&t-lastDiagnosticRefresh>=1500){lastDiagnosticRefresh=t;diagnosticState.setText(AccessDiagnostics.latest(this));}
        runState.setText(available?s.status():"服务未连接，任务不会自行恢复");
        count.setText(available&&active?"拼图 "+s.confirmed()+" · 时长 "+s.earnedMinutes()+" 分钟 / "+s.attempts()+" 轮":
            "上次 · 拼图 "+AccessDiagnostics.pieces(this)+" · 时长 "+AccessDiagnostics.minutes(this)+" 分钟 / "+AccessDiagnostics.rounds(this)+" 轮");for(int i=0;i<modeGroup.getChildCount();i++)modeGroup.getChildAt(i).setEnabled(!active);start.setEnabled(available&&configured!=0&&!active&&consent.isChecked());start.setAlpha(start.isEnabled()?1f:.45f);stop.setEnabled(active);stop.setAlpha(active?1f:.45f);rounds.setEnabled(!active);ocr.setEnabled(!active&&Build.VERSION.SDK_INT>=30);}
    private void addMode(String title,int id){android.widget.RadioButton b=new android.widget.RadioButton(this);b.setId(id);b.setText(title);b.setTextColor(INK);b.setTextSize(14);modeGroup.addView(b);}
    private Engine.Mode selectedMode(){int id=modeGroup.getCheckedRadioButtonId();return id==MODE_MINUTES?Engine.Mode.MINUTES:id==MODE_AUTO?Engine.Mode.AUTO:Engine.Mode.PUZZLE;}
    private void updateGoal(){goalTitle.setText(selectedMode()==Engine.Mode.MINUTES?"领时长（30+60分钟）":selectedMode()==Engine.Mode.AUTO?"拼图优先 · 自动切换":"24 小时免费听");}
    private int dp(float v){return (int)(v*getResources().getDisplayMetrics().density+.5f);}
    private TextView text(String value,float size,int color,boolean bold){TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(color);if(bold)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));t.setLineSpacing(dp(2),1f);return t;}
    private GradientDrawable bg(int color,int radius,boolean border){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));if(border)d.setStroke(dp(1),BORDER);return d;}
    private LinearLayout panel(){LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(17),dp(17),dp(17),dp(17));box.setBackground(bg(WHITE,18,true));box.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));return box;}
    private Button button(String label,boolean primary){Button b=new Button(this);b.setText(label);b.setTextSize(15);b.setAllCaps(false);b.setTextColor(primary?Color.WHITE:INK);b.setBackground(bg(primary?RED:WHITE,14,!primary));b.setLayoutParams(new LinearLayout.LayoutParams(-1,dp(50)));return b;}
    private void space(LinearLayout parent,int h){parent.addView(new View(this),new LinearLayout.LayoutParams(1,dp(h)));}
}
