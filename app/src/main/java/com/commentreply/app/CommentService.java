package com.commentreply.app;

import android.accessibilityservice.AccessibilityService;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.*;
import android.view.*;
import android.view.accessibility.*;
import android.widget.*;
import android.content.*;
import android.text.TextUtils;
import org.json.JSONObject;
import java.util.*;
import java.util.regex.Pattern;

/** Fail-closed: no coordinate taps, no login, no network, no retry of uncertain submissions. */
public class CommentService extends AccessibilityService {
    static volatile boolean busy=false;
    static final String IG="com.instagram.android";
    final Handler handler=new Handler(Looper.getMainLooper());
    Store store; WindowManager wm; LinearLayout overlay,actions,recovery; TextView status,counter; Button start,pause,cancel,yes,no,sendReview;
    boolean running=false, connected=false, minimized=false; String state="idle", targetKey="", scrollSignature=""; String messageId="", draft=""; int wait=0; WindowManager.LayoutParams params;
    final Runnable tick=new Runnable(){public void run(){if(!connected)return;try{step();}catch(RuntimeException e){stop("خطای داخلی؛ عملیات متوقف شد.");if(store!=null)store.log("خطا: "+e.getClass().getSimpleName());}finally{if(connected)handler.postDelayed(this,running?store.p.getInt("step_ms",850):1100);}}};
    @Override protected void onServiceConnected(){super.onServiceConnected();store=new Store(this);wm=(WindowManager)getSystemService(WINDOW_SERVICE);connected=true;makeOverlay();handler.removeCallbacks(tick);handler.post(tick);}
    @Override public void onAccessibilityEvent(AccessibilityEvent event){}
    @Override public void onInterrupt(){stop("دسترسی قطع شد.");}
    @Override public void onDestroy(){connected=false;running=false;busy=false;handler.removeCallbacksAndMessages(null);if(overlay!=null&&wm!=null)try{wm.removeView(overlay);}catch(Exception ignored){}super.onDestroy();}
    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    TextView label(String t,int size){TextView v=new TextView(this);v.setText(t);v.setTextColor(MainActivity.FG);v.setTextSize(size);v.setGravity(Gravity.RIGHT);return v;}
    Button button(String text,int color,Runnable r){Button b=new Button(this);b.setText(text);b.setTextSize(13);b.setAllCaps(false);b.setTextColor(MainActivity.FG);b.setBackground(MainActivity.bg(color,dp(9)));b.setMinHeight(0);b.setMinimumHeight(0);b.setPadding(dp(6),0,dp(6),0);b.setOnClickListener(v->{try{r.run();}catch(RuntimeException e){stop("خطای داخلی؛ عملیات متوقف شد.");}});return b;}
    void add(LinearLayout l,Button b){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(39),1);lp.setMargins(dp(2),dp(3),dp(2),dp(3));l.addView(b,lp);}
    void makeOverlay(){overlay=new LinearLayout(this);overlay.setOrientation(1);overlay.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);overlay.setBackground(MainActivity.bg(0xf020253a,dp(15)));overlay.setPadding(dp(9),dp(5),dp(9),dp(5));TextView head=label("Comment Reply  ◈  تست ۱.۰.۴",15);overlay.addView(head);counter=label("",12);overlay.addView(counter);status=label("صفحه کامنت را باز کنید.",12);status.setMaxLines(5);overlay.addView(status);actions=new LinearLayout(this);overlay.addView(actions);start=button("شروع",MainActivity.ACCENT,this::begin);pause=button("توقف",0xff535d75,()->stop("توقف دستی؛ برای ادامه صفحه را بررسی کنید."));cancel=button("لغو",0xff8e354a,()->{stop("عملیات لغو شد؛ اطلاعات محفوظ است.");state="idle";});add(actions,start);add(actions,pause);add(actions,cancel);recovery=new LinearLayout(this);overlay.addView(recovery);yes=button("ثبت شده",0xff197958,()->resolve(true));no=button("ثبت نشده",0xff8e354a,()->resolve(false));add(recovery,yes);add(recovery,no);recovery.setVisibility(View.GONE);sendReview=button("تأیید و ارسال همین پاسخ",0xff197958,this::sendReviewed);overlay.addView(sendReview,new LinearLayout.LayoutParams(-1,dp(39)));sendReview.setVisibility(View.GONE);Button diag=button("عیب‌یابی صفحه",0xff353d58,this::diagnose);overlay.addView(diag,new LinearLayout.LayoutParams(-1,dp(34)));params=new WindowManager.LayoutParams(dp(276),-2,WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,PixelFormat.TRANSLUCENT);params.gravity=Gravity.TOP|Gravity.START;params.x=dp(12);params.y=dp(64);overlay.setVisibility(View.GONE);wm.addView(overlay,params);head.setOnTouchListener(new View.OnTouchListener(){float x,y;int ox,oy;boolean moved;public boolean onTouch(View v,android.view.MotionEvent e){switch(e.getActionMasked()){case MotionEvent.ACTION_DOWN:x=e.getRawX();y=e.getRawY();ox=params.x;oy=params.y;moved=false;return true;case MotionEvent.ACTION_MOVE:float dx=e.getRawX()-x,dy=e.getRawY()-y;if(Math.abs(dx)+Math.abs(dy)>dp(8))moved=true;if(moved){params.x=Math.max(0,Math.min(getResources().getDisplayMetrics().widthPixels-dp(276),ox+(int)dx));params.y=Math.max(0,Math.min(getResources().getDisplayMetrics().heightPixels-dp(180),oy+(int)dy));wm.updateViewLayout(overlay,params);}return true;case MotionEvent.ACTION_UP:if(!moved){minimized=!minimized;counter.setVisibility(minimized?View.GONE:View.VISIBLE);status.setVisibility(minimized?View.GONE:View.VISIBLE);actions.setVisibility(minimized?View.GONE:View.VISIBLE);diag.setVisibility(minimized?View.GONE:View.VISIBLE);refresh();}return true;}return false;}});}
    // Diagnostic build: logs structural information only; never logs comments or usernames.
    void diagnose(){
        if(running)stop("برای عیب‌یابی متوقف شد.");
        AccessibilityNodeInfo root=getRootInActiveWindow();
        if(!instagram(root)){stop("فقط در صفحه اینستاگرام عیب‌یابی کنید.");return;}
        StringBuilder b=new StringBuilder("عیب‌یابی نسخه ۱.۰.۴ (بدون متن شخصی):\n");
        b.append("sheet=").append(sheetScreen(root)).append(" screen=").append(commentScreen(root)).append("\n");
        b.append(rowReport(root));
        AccessibilityNodeInfo e=editNode(root);
        b.append("composer=").append(e==null?"none":str(e.getViewIdResourceName())).append(" hint=").append(e!=null&&e.isShowingHintText()).append("\n");
        if(e!=null){
            b.append("composer_length=").append(editText(e).length()).append("\n");
            int targetMatches=0;
            for(Row r:rows(root))if(!r.partial&&!r.user.isEmpty()&&replyingTo(root,e,r.user))targetMatches++;
            b.append("visible_reply_target_matches=").append(targetMatches).append("\n");
            AccessibilityNodeInfo parent=e.getParent();
            if(parent!=null)diagnosticTree(parent,b,"composer",0,new int[]{0});
        }

        store.log(b.toString());
        status.setText("گزارش جدید ذخیره شد؛ در بخش گزارش عملیات آن را کپی کنید.");
    }
    static String labelFlags(AccessibilityNodeInfo n){
        String s=lower(txt(n)+" "+desc(n));
        ArrayList<String> tags=new ArrayList<>();
        for(String word:new String[]{"like","unlike","liked","unliked","reply","replies","replying","comment","comments","hide","post","send","selected","not selected","checked","unchecked","remove like","double tap","reel","view","more"}){
            if(Pattern.compile("(?<![a-z])"+Pattern.quote(word)+"(?![a-z])").matcher(s).find())tags.add(word.replace(' ','_'));
        }
        return String.join(",",tags);
    }
    void diagnosticTree(AccessibilityNodeInfo n,StringBuilder b,String path,int depth,int[] count){
        if(n==null||depth>32||!n.isVisibleToUser()||count[0]>=260||b.length()>34000)return;
        count[0]++;
        Rect r=bounds(n);String cls=str(n.getClassName());int dot=cls.lastIndexOf('.');if(dot>=0)cls=cls.substring(dot+1);
        String id=str(n.getViewIdResourceName());int slash=id.lastIndexOf('/');if(slash>=0)id=id.substring(slash+1);
        b.append(path).append(' ').append(cls).append(' ').append(id).append(" t=").append(txt(n).length()).append(" d=").append(desc(n).length())
         .append(" flags=").append(labelFlags(n)).append(" click=").append(n.isClickable()?1:0).append(" sel=").append(n.isSelected()?1:0)
         .append(" check=").append(n.isCheckable()?1:0).append('/').append(n.isChecked()?1:0).append(" edit=").append(n.isEditable()?1:0)
         .append(" scroll=").append(n.isScrollable()?1:0).append(" enabled=").append(n.isEnabled()?1:0)
         .append(" box=").append(r.left).append(',').append(r.top).append(',').append(r.right).append(',').append(r.bottom).append(" actions=");
        for(AccessibilityNodeInfo.AccessibilityAction action:n.getActionList())b.append(action.getId()).append(',');
        b.append('\n');
        for(int i=0;i<n.getChildCount();i++)diagnosticTree(n.getChild(i),b,path+"."+i,depth+1,count);
    }
    void refresh(){if(overlay==null)return;counter.setText("پاسخ ثبت‌شده: "+store.used()+"  |  باقی‌مانده: "+store.remaining());start.setText(running?"در حال اجرا":"شروع / ادامه");start.setEnabled(!running);pause.setEnabled(running);boolean uncertain=!diagnosticOnly()&&store.pending().optString("state").equals("sending")&&!running;recovery.setVisibility(uncertain&&!minimized?View.VISIBLE:View.GONE);sendReview.setVisibility(running&&state.equals("review")&&!minimized?View.VISIBLE:View.GONE);}
    void stop(String reason){resumeLikeConfirmed=false;running=false;busy=false;state="idle";if(status!=null)status.setText(reason);if(store!=null)refresh();}
    void begin(){
        if(running)return;
        AccessibilityNodeInfo root=getRootInActiveWindow();
        if(!sheetScreen(root)){stop("ابتدا صفحه کامنت اینستاگرام را باز کنید.");return;}
        String pending=store.pending().optString("state");
        if(pending.equals("sending")){stop("ابتدا ثبت شدن یا نشدن پاسخ قبلی را مشخص کنید.");return;}
        if(pending.equals("sent")){
            ArrayList<Row> a=rows(root);Row r=find(a,store.pending().optString("key"));
            AccessibilityNodeInfo e=editNode(root);
            if(r==null||r.heart==null||e==null||!editText(e).isEmpty()){stop("پاسخ تأیید شده است؛ همان کامنت را کامل نمایش دهید و کادر پاسخ را خالی کنید.");return;}
            if(r.liked==2){store.clear();stop("پاسخ و لایک تأیید شد؛ تست یک کامنت تمام شد.");return;}
            if(r.liked!=1){stop("وضعیت قلب مشخص نیست؛ بررسی دستی لازم است.");return;}
            targetKey=r.key;state="likewait";wait=0;running=true;busy=true;
            if(!tap(r.heart)){stop("لایک تأیید نشد؛ وضعیت قلب را بررسی کنید.");return;}
            status.setText("در حال بررسی لایک همین کامنت…");refresh();return;
        }
        AccessibilityNodeInfo e=editNode(root);
        if(e==null||!editText(e).isEmpty()||!e.isShowingHintText()){stop("پیش از شروع، پاسخ قبلی را ببندید و کادر را خالی کنید.");return;}
        if(store.remaining()<=0){stop("سهمیه پیام‌ها تمام شد.");return;}
        ArrayList<Row> a=rows(root);
        for(Row r:a){
            if(r.liked==2)continue;
            if(r.partial||r.liked!=1||r.reply==null||r.user.isEmpty()){stop("ردیف ناقص یا نامشخص است؛ صفحه را کمی جابه‌جا کنید.");return;}
            if(!r.valid||!Core.matches(r.comment,store.keywords())){stop("کامنت خارج از فهرست یا متن نامشخص است؛ دستی بررسی کنید.");return;}
            if(find(a,r.key)==null||!uniqueUser(a,r.user)){stop("هویت کامنت در صفحه یکتا نیست؛ دستی بررسی کنید.");return;}
            Store.Msg m=store.next();if(m==null){stop("سهمیه تمام شد.");return;}
            targetKey=r.key;messageId=m.id;draft=m.text;wait=0;state="compose";running=true;busy=true;
            if(!tap(r.reply)){stop("باز کردن پاسخ ممکن نیست؛ دستی بررسی کنید.");return;}
            status.setText("اگر کیبورد باز شد، فقط آن را ببندید؛ متن را دستی تغییر ندهید.");refresh();return;
        }
        stop("کامنت لایک‌نشده کامل در صفحه نیست؛ صفحه را دستی به بالا جابه‌جا کنید.");
    }
    static boolean uniqueUser(ArrayList<Row> a,String user){int n=0;for(Row r:a)if(r.user.equalsIgnoreCase(user))n++;return n==1;}
    Row reviewedTarget(AccessibilityNodeInfo root,ArrayList<Row> a,AccessibilityNodeInfo e){
        Row r=find(a,targetKey);if(r==null||r.liked!=1||!uniqueUser(a,r.user)||e==null||!replyingTo(root,e,r.user))return null;
        return r;
    }
    void sendReviewed(){
        if(!running||!state.equals("review"))return;
        AccessibilityNodeInfo root=getRootInActiveWindow();if(!sheetScreen(root)){stop("صفحه تغییر کرده است؛ ارسال انجام نشد.");return;}
        AccessibilityNodeInfo e=editNode(root);Row r=reviewedTarget(root,rows(root),e);Store.Msg m=store.next();
        if(r==null||m==null||!m.id.equals(messageId)||!m.text.equals(draft)||!editText(e).equals("@"+r.user+" "+draft)){stop("متن یا مقصد تغییر کرده است؛ ارسال انجام نشد.");return;}
        AccessibilityNodeInfo send=sendNode(e);if(send==null){stop("دکمه ارسال قطعی نیست؛ ارسال انجام نشد.");return;}
        if(store.pending().has("state")){stop("ابتدا وضعیت پاسخ قبلی را مشخص کنید.");return;}
        store.setPending(targetKey,m);confirmChoice="";
        boolean clicked=tap(send);
        store.log(clicked?"درخواست ارسال با تأیید کاربر؛ منتظر بررسی ثبت واقعی.":"نتیجه درخواست ارسال نامطمئن؛ بررسی دستی.");
        stop("پاسخ را زیر همان کامنت بررسی کنید؛ سپس ثبت شده یا ثبت نشده را بزنید.");
    }
    void resolve(boolean sent){if(running||!store.pending().optString("state").equals("sending"))return;
        if(!confirmChoice.equals(sent?"yes":"no")){confirmChoice=sent?"yes":"no";status.setText(sent?"اگر پاسخ زیر همان کامنت ثبت شده، دوباره «ثبت شده» را بزنید.":"اگر پاسخ ارسال نشده و پیش‌نویس پاک شده، دوباره «ثبت نشده» را بزنید.");return;}confirmChoice="";if(sent){store.confirm();store.log("ثبت پاسخ با تأیید کاربر؛ لایک در انتظار.");stop("پاسخ تأیید شد؛ همان کامنت را باز کنید و ادامه را بزنید.");}else{store.clear();store.log("عدم ارسال با تأیید کاربر.");stop("وضعیت ارسال پاک شد؛ صفحه را بررسی و ادامه را بزنید.");}}
    String confirmChoice=""; boolean resumeLikeConfirmed=false;
    boolean instagram(AccessibilityNodeInfo n){return n!=null&&IG.contentEquals(n.getPackageName()==null?"":n.getPackageName());}
    static String str(CharSequence s){return s==null?"":s.toString().trim();}
    static String txt(AccessibilityNodeInfo n){return str(n.getText());}
    static String desc(AccessibilityNodeInfo n){return str(n.getContentDescription());}
    static boolean exact(AccessibilityNodeInfo n,String s){return txt(n).equalsIgnoreCase(s)||desc(n).equalsIgnoreCase(s);}
    static String lower(String s){return s.toLowerCase(Locale.ROOT);}
    static boolean reply(AccessibilityNodeInfo n){String t=lower(txt(n)),d=lower(desc(n));return t.equals("reply")||d.equals("reply")||d.equals("reply to comment");}
    // Use the actionable parent, not the decorative Like image.
    static int like(AccessibilityNodeInfo n){
        if(!n.isClickable()||!n.isEnabled()||!str(n.getClassName()).endsWith("Button"))return 0;
        String d=lower(desc(n));
        boolean un=Pattern.compile("(?<![a-z])unlike(?![a-z])").matcher(d).find();
        boolean li=Pattern.compile("(?<![a-z])like(?![a-z])").matcher(d).find();
        if(un==li||!Pattern.compile("(?<![a-z])comment(?![a-z])").matcher(d).find())return 0;
        int images=0;boolean selected=false;
        for(AccessibilityNodeInfo child:nodes(n))if(child!=n&&str(child.getClassName()).endsWith("ImageView")&&exact(child,"Like")){images++;selected=child.isSelected();}
        if(images!=1||selected!=un)return 0;
        return un?2:1;
    }
    static ArrayList<AccessibilityNodeInfo> nodes(AccessibilityNodeInfo n){ArrayList<AccessibilityNodeInfo>a=new ArrayList<>();walk(n,a,0);return a;}
    static void walk(AccessibilityNodeInfo n,ArrayList<AccessibilityNodeInfo>a,int depth){if(n==null||depth>60||a.size()>3000||!n.isVisibleToUser())return;a.add(n);for(int i=0;i<n.getChildCount();i++)walk(n.getChild(i),a,depth+1);}
    boolean sheetScreen(AccessibilityNodeInfo n){
        if(!instagram(n))return false;
        boolean sheet=false,list=false,hasReply=false;
        for(AccessibilityNodeInfo a:nodes(n)){
            String id=str(a.getViewIdResourceName());
            if(id.equals(IG+":id/bottom_sheet_container"))sheet=true;
            if(id.equals(IG+":id/sticky_header_list"))list=true;
            if(reply(a))hasReply=true;
        }
        return sheet&&list&&hasReply;
    }
    boolean commentScreen(AccessibilityNodeInfo n){if(!instagram(n))return false;if(sheetScreen(n))return true;for(AccessibilityNodeInfo a:nodes(n))if(exact(a,"Comments")||exact(a,"Replies"))return true;return false;}
    boolean tap(AccessibilityNodeInfo n){if(n==null||!n.isVisibleToUser())return false;if(n.isEnabled()&&n.isClickable())return n.performAction(AccessibilityNodeInfo.ACTION_CLICK);AccessibilityNodeInfo p=n.getParent();if(p!=null&&p.isClickable()&&p.isEnabled()&&p.getChildCount()<=2&&p.isVisibleToUser())return p.performAction(AccessibilityNodeInfo.ACTION_CLICK);return false;}
    static Rect bounds(AccessibilityNodeInfo n){Rect r=new Rect();n.getBoundsInScreen(r);return r;}
    static class Row {AccessibilityNodeInfo container,reply,heart;String user="",comment="",key="",raw="",shape="";int liked=0,y;boolean valid=false,partial=false;}
    static boolean id(AccessibilityNodeInfo n,String name){return str(n.getViewIdResourceName()).equals(IG+":id/"+name);}
    static String value(AccessibilityNodeInfo n){String t=txt(n),d=desc(n);return !t.isEmpty()?t:d;}
    static String knownShape(String raw,String user,String keywords){
        String v=raw;
        if(!user.isEmpty())v=v.replace(user,"<USER>");
        for(String k:keywords.split("[,،\\n;؛]+")){k=k.trim();if(!k.isEmpty())v=v.replace(k,"<KEY>");}
        // Never expose arbitrary content. Preserve only structural labels and lengths.
        java.util.regex.Matcher m=Pattern.compile("<USER>|<KEY>|(?i:\\b(?:comment|commented|by|said|says|wrote|from|text|reply|replied|on|at)\\b)|[\\s:,.؛،!?؟()\\-]+|.",Pattern.DOTALL).matcher(v);
        StringBuilder b=new StringBuilder();int hidden=0;
        while(m.find()){String x=m.group();boolean safe=x.equals("<USER>")||x.equals("<KEY>")||x.matches("(?i)comment|commented|by|said|says|wrote|from|text|reply|replied|on|at")||x.matches("[\\s:,.؛،!?؟()\\-]+");
            if(safe){if(hidden>0){b.append("<TEXT:").append(hidden).append('>');hidden=0;}b.append(x.replace("\n","\\n"));}else hidden+=x.length();
        }
        if(hidden>0)b.append("<TEXT:").append(hidden).append('>');return b.toString();
    }
    static String plainComment(String raw,String user,String keywords){
        if(raw==null||user==null||keywords==null)return "";
        if(Core.matches(raw,keywords))return raw;
        if(!Core.username(user))return "";
        String q=Pattern.quote(user);
        String gap="[\\s\\p{Z}\\u200e\\u200f\\u061c\\u202a-\\u202e\\u2066-\\u2069]";
        String sep="(?:"+gap+"*[:：]"+gap+"*|"+gap+"+)";
        for(String prefix:new String[]{"(?i)^comment"+gap+"*[:：]"+gap+"*", "(?i)^"+q+gap+"*[:：]"+gap+"*", "(?i)^"+q+gap+"+(?:said|commented|wrote|says)"+sep, "(?i)^comment"+gap+"+by"+gap+"+"+q+gap+"*[:：]"+gap+"*"}){
            java.util.regex.Matcher m=Pattern.compile(prefix).matcher(raw);
            if(m.find()){String c=raw.substring(m.end()).trim();if(Core.matches(c,keywords))return c;}
        }
        return "";
    }
    ArrayList<Row> rows(AccessibilityNodeInfo root){
        ArrayList<Row> out=new ArrayList<>();AccessibilityNodeInfo list=null;
        for(AccessibilityNodeInfo n:nodes(root))if(id(n,"sticky_header_list")){if(list!=null)return out;list=n;}
        if(list==null)return out;Rect viewport=bounds(list);
        for(int i=0;i<list.getChildCount();i++){
            AccessibilityNodeInfo item=list.getChild(i);if(item==null||!item.isVisibleToUser())continue;
            ArrayList<AccessibilityNodeInfo> all=nodes(item),replies=new ArrayList<>(),hearts=new ArrayList<>();
            for(AccessibilityNodeInfo n:all){if(reply(n)&&n.isClickable()&&str(n.getClassName()).endsWith("Button"))replies.add(n);if(like(n)>0)hearts.add(n);}
            if(replies.isEmpty()&&hearts.isEmpty())continue; // View more replies / separator
            Row r=new Row();r.container=item;Rect br=bounds(item);r.y=br.centerY();r.partial=br.top<=viewport.top||br.bottom>=viewport.bottom;
            if(hearts.size()==1){r.heart=hearts.get(0);r.liked=like(r.heart);}
            if(replies.size()==1)r.reply=replies.get(0);
            if(r.reply!=null){Rect replyBounds=bounds(r.reply);AccessibilityNodeInfo group=r.reply.getParent();ArrayList<AccessibilityNodeInfo> names=new ArrayList<>();
                for(AccessibilityNodeInfo n:nodes(group))if(str(n.getClassName()).endsWith("TextView")&&!str(n.getClassName()).endsWith("EditText")&&Core.username(value(n))&&bounds(n).bottom<=replyBounds.top)names.add(n);
                if(names.size()==1){AccessibilityNodeInfo name=names.get(0);r.user=value(name);AccessibilityNodeInfo header=name.getParent();ArrayList<AccessibilityNodeInfo> candidates=new ArrayList<>();Rect nb=bounds(name);
                    if(header!=null)for(int j=0;j<header.getChildCount();j++){AccessibilityNodeInfo n=header.getChild(j);if(n==null||!n.isVisibleToUser())continue;Rect c=bounds(n);if(c.top>=nb.bottom&&c.bottom<=replyBounds.top&&!value(n).isEmpty()&&!n.isClickable()&&!n.isEditable())candidates.add(n);}
                    if(candidates.size()==1){r.raw=value(candidates.get(0));r.shape=knownShape(r.raw,r.user,store.keywords());r.comment=plainComment(r.raw,r.user,store.keywords());}
                }
            }
            if(r.reply!=null&&r.heart!=null&&!r.user.isEmpty()&&!r.comment.isEmpty()&&!r.partial){r.valid=true;r.key=Core.key(r.user,r.comment);}
            out.add(r);
        }
        out.sort((a,b)->Integer.compare(b.y,a.y));return out;
    }
    String rowReport(AccessibilityNodeInfo root){StringBuilder b=new StringBuilder();ArrayList<Row>a=rows(root);b.append("rows=").append(a.size()).append(" (bottom-to-top)\n");int i=0;for(Row r:a){b.append(++i).append(" heart=").append(r.liked==1?"WHITE":r.liked==2?"RED":"UNKNOWN").append(" partial=").append(r.partial).append(" reply=").append(r.reply!=null).append(" user=").append(!r.user.isEmpty()).append(" known=").append(!r.comment.isEmpty()).append(" ready=").append(r.valid).append(" shape=").append(r.shape).append('\n');}return b.toString();}
    static boolean metadata(String s){String t=lower(s);return t.matches("\\d+\\s*(s|m|h|d|w|y|sec|secs|min|mins|hr|hrs|day|days|week|weeks|likes?|replies)")||t.equals("edited")||t.equals("pinned")||t.equals("author")||t.equals("verified")||t.equals("just now")||t.equals("see translation")||t.matches("view (all )?\\d+ repl(y|ies)")||t.matches("\\d+");}
    Row find(ArrayList<Row> a,String key){Row found=null;for(Row r:a)if(r.valid&&r.key.equals(key)){if(found!=null)return null;found=r;}return found;}
    String signature(ArrayList<Row>a){StringBuilder b=new StringBuilder();for(Row r:a)b.append(r.key).append(':').append(r.liked).append('|');return b.toString();}
    boolean scrollBack(ArrayList<Row> a){if(a.isEmpty())return false;AccessibilityNodeInfo p=a.get(0).reply;for(int i=0;p!=null&&i<12;i++,p=p.getParent()){if(p.isScrollable()&&p.getActionList().stream().anyMatch(x->x.getId()==AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD))return p.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);}return false;}
    AccessibilityNodeInfo editNode(AccessibilityNodeInfo root){AccessibilityNodeInfo found=null;for(AccessibilityNodeInfo n:nodes(root))if(id(n,"layout_comment_thread_edittext_multiline")&&n.isEditable()&&n.isEnabled()){if(found!=null)return null;found=n;}return found;}
    static String editText(AccessibilityNodeInfo e){return e.isShowingHintText()?"":txt(e);}
    boolean replyingTo(AccessibilityNodeInfo root,AccessibilityNodeInfo e,String user){String mention="@"+lower(user);String val=lower(editText(e));if(val.equals(mention)||val.startsWith(mention+" "))return true;String name=lower(user);for(AccessibilityNodeInfo n:nodes(root)){for(String s:new String[]{lower(txt(n)),lower(desc(n))})if(s.equals("replying to "+name)||s.equals("replying to @"+name))return true;}return false;}
    AccessibilityNodeInfo sendNode(AccessibilityNodeInfo edit){
        if(edit==null)return null;AccessibilityNodeInfo p=edit.getParent();if(p==null||!id(p,"comment_composer_parent_updated"))return null;
        AccessibilityNodeInfo found=null;for(int i=0;i<p.getChildCount();i++){AccessibilityNodeInfo n=p.getChild(i);if(n!=null&&id(n,"layout_comment_thread_post_button_icon")&&exact(n,"Post")&&n.isVisibleToUser()&&n.isEnabled()&&n.isClickable()){if(found!=null)return null;found=n;}}
        return found;
    }
    static boolean diagnosticOnly(){return false;}
    void step(){
        AccessibilityNodeInfo root=getRootInActiveWindow();boolean ig=instagram(root);if(overlay==null)return;overlay.setVisibility(ig?View.VISIBLE:View.GONE);
        if(!ig){if(running)stop("از اینستاگرام خارج شدید؛ عملیات متوقف شد.");return;}refresh();if(!running)return;
        if(!sheetScreen(root)){stop("صفحه تغییر کرد؛ عملیات متوقف شد.");return;}
        ArrayList<Row> a=rows(root);
        if(state.equals("likewait")){
            Row r=find(a,targetKey);if(r!=null&&r.liked==2){store.clear();store.log("لایک همان کامنت تأیید شد؛ تست یک پاسخ پایان یافت.");stop("پاسخ و لایک تأیید شد؛ تست یک کامنت تمام شد.");return;}
            if(++wait>=5)stop("لایک قطعی نیست؛ همان کامنت را بررسی کنید. پاسخ دوباره ارسال نمی‌شود.");return;
        }
        if(store.pending().has("state")){stop("وضعیت پاسخ قبلی نیاز به بررسی دارد.");return;}
        AccessibilityNodeInfo e=editNode(root);Row r=reviewedTarget(root,a,e);
        if(r==null){if(state.equals("review")){stop("مقصد پاسخ دیگر قطعی نیست؛ ارسال انجام نشد.");return;}status.setText("کیبورد را ببندید تا همان کامنت و مقصد پاسخ کامل دیده شود. در صورت تغییر صفحه توقف بزنید.");return;}
        Store.Msg m=store.next();if(m==null||!m.id.equals(messageId)||!m.text.equals(draft)){stop("بانک پیام تغییر کرده است.");return;}
        String mention="@"+r.user;String current=editText(e);
        if(state.equals("compose")){
            if(!current.equals(mention)){stop("کادر باید فقط منشن خودکار همان کاربر را داشته باشد؛ بررسی دستی لازم است.");return;}
            Bundle args=new Bundle();args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,mention+" "+draft);
            if(!e.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,args)){stop("وارد کردن پیش‌نویس ممکن نیست.");return;}
            state="draft";wait=0;status.setText("در حال بررسی پیش‌نویس؛ هنوز چیزی ارسال نشده است.");return;
        }
        if(state.equals("draft")||state.equals("review")){
            if(!current.equals(mention+" "+draft)||sendNode(e)==null){if(state.equals("review")||++wait>=5)stop("پیش‌نویس یا دکمه ارسال قطعی نیست؛ ارسال انجام نشد.");return;}
            state="review";status.setText("مقصد و متن را در اینستاگرام بررسی کنید؛ فقط با تأیید شما همین یک پاسخ ارسال می‌شود.");refresh();return;
        }
        stop("وضعیت غیرمنتظره؛ عملیات متوقف شد.");
    }
}
