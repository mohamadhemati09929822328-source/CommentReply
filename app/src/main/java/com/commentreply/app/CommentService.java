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
    Store store; WindowManager wm; LinearLayout overlay,actions,recovery; TextView status,counter; Button start,pause,cancel,yes,no;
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
    void makeOverlay(){overlay=new LinearLayout(this);overlay.setOrientation(1);overlay.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);overlay.setBackground(MainActivity.bg(0xf020253a,dp(15)));overlay.setPadding(dp(9),dp(5),dp(9),dp(5));TextView head=label("Comment Reply  ◈  تست ۱.۰.۱",15);overlay.addView(head);counter=label("",12);overlay.addView(counter);status=label("صفحه کامنت را باز کنید.",12);status.setMaxLines(5);overlay.addView(status);actions=new LinearLayout(this);overlay.addView(actions);start=button("شروع",MainActivity.ACCENT,this::begin);pause=button("توقف",0xff535d75,()->stop("توقف دستی؛ برای ادامه صفحه را بررسی کنید."));cancel=button("لغو",0xff8e354a,()->{stop("عملیات لغو شد؛ اطلاعات محفوظ است.");state="idle";});add(actions,start);add(actions,pause);add(actions,cancel);recovery=new LinearLayout(this);overlay.addView(recovery);yes=button("ثبت شده",0xff197958,()->resolve(true));no=button("ثبت نشده",0xff8e354a,()->resolve(false));add(recovery,yes);add(recovery,no);recovery.setVisibility(View.GONE);Button diag=button("عیب‌یابی صفحه",0xff353d58,this::diagnose);overlay.addView(diag,new LinearLayout.LayoutParams(-1,dp(34)));params=new WindowManager.LayoutParams(dp(276),-2,WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,PixelFormat.TRANSLUCENT);params.gravity=Gravity.TOP|Gravity.START;params.x=dp(12);params.y=dp(64);overlay.setVisibility(View.GONE);wm.addView(overlay,params);head.setOnTouchListener(new View.OnTouchListener(){float x,y;int ox,oy;boolean moved;public boolean onTouch(View v,android.view.MotionEvent e){switch(e.getActionMasked()){case MotionEvent.ACTION_DOWN:x=e.getRawX();y=e.getRawY();ox=params.x;oy=params.y;moved=false;return true;case MotionEvent.ACTION_MOVE:float dx=e.getRawX()-x,dy=e.getRawY()-y;if(Math.abs(dx)+Math.abs(dy)>dp(8))moved=true;if(moved){params.x=Math.max(0,Math.min(getResources().getDisplayMetrics().widthPixels-dp(276),ox+(int)dx));params.y=Math.max(0,Math.min(getResources().getDisplayMetrics().heightPixels-dp(180),oy+(int)dy));wm.updateViewLayout(overlay,params);}return true;case MotionEvent.ACTION_UP:if(!moved){minimized=!minimized;counter.setVisibility(minimized?View.GONE:View.VISIBLE);status.setVisibility(minimized?View.GONE:View.VISIBLE);actions.setVisibility(minimized?View.GONE:View.VISIBLE);diag.setVisibility(minimized?View.GONE:View.VISIBLE);refresh();}return true;}return false;}});}
    // Diagnostic build: logs structural information only; never logs comments or usernames.
    void diagnose(){
        if(running)stop("برای عیب‌یابی متوقف شد.");
        AccessibilityNodeInfo root=getRootInActiveWindow();
        if(!instagram(root)){stop("فقط در صفحه اینستاگرام عیب‌یابی کنید.");return;}
        StringBuilder b=new StringBuilder("عیب‌یابی نسخه ۱.۰.۱ (بدون متن شخصی):\n");
        b.append("sheet=").append(sheetScreen(root)).append(" screen=").append(commentScreen(root)).append("\n");
        diagnosticTree(root,b,"0",0,new int[]{0});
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
    void refresh(){if(overlay==null)return;counter.setText("پاسخ ثبت‌شده: "+store.used()+"  |  باقی‌مانده: "+store.remaining());start.setText(running?"در حال اجرا":"شروع / ادامه");start.setEnabled(!running);pause.setEnabled(running);boolean uncertain=!diagnosticOnly()&&store.pending().optString("state").equals("sending")&&!running;recovery.setVisibility(uncertain&&!minimized?View.VISIBLE:View.GONE);}
    void stop(String reason){resumeLikeConfirmed=false;running=false;busy=false;state="idle";if(status!=null)status.setText(reason);if(store!=null)refresh();}
    void begin(){
        if(running)return;
        AccessibilityNodeInfo root=getRootInActiveWindow();
        if(!instagram(root)){stop("ابتدا صفحه کامنت اینستاگرام را باز کنید.");return;}
        if(!commentScreen(root)){stop("صفحه کامنت یا پاسخ‌ها به‌طور قطعی شناسایی نشد.");return;}
        stop("صفحه کامنت شناسایی شد؛ نسخه عیب‌یابی است. برای بررسی قلب‌ها، عیب‌یابی صفحه را بزنید.");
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
    static int like(AccessibilityNodeInfo n){String d=lower(desc(n)),t=lower(txt(n));if(d.equals("unlike")||d.equals("unlike comment")||t.equals("unlike"))return 2;if(d.equals("like")||d.equals("like comment")||t.equals("like"))return 1;return 0;}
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
    static class Row {AccessibilityNodeInfo container,reply,heart;String user="",comment="",key="";int liked=0,y;boolean valid=false;}
    ArrayList<Row> rows(AccessibilityNodeInfo root){ArrayList<Row> out=new ArrayList<>();for(AccessibilityNodeInfo n:nodes(root)){if(!reply(n))continue;Row r=new Row();r.reply=n;r.y=bounds(n).centerY();AccessibilityNodeInfo p=n.getParent();for(int depth=0;p!=null&&depth<6;depth++,p=p.getParent()){ArrayList<AccessibilityNodeInfo>a=nodes(p);int nr=0,nh=0;AccessibilityNodeInfo heart=null;for(AccessibilityNodeInfo x:a){if(reply(x))nr++;if(like(x)>0){nh++;heart=x;}}if(nr>1||nh>1)break;if(nr==1&&nh==1){r.heart=heart;r.liked=like(heart);r.container=p;ArrayList<String> ts=new ArrayList<>();for(AccessibilityNodeInfo x:a){String t=txt(x);if(t.isEmpty()||reply(x)||like(x)>0||metadata(t)||x.isEditable())continue;if(x.getChildCount()==0)ts.add(t);}if(ts.size()==2&&Core.username(ts.get(0))){r.user=ts.get(0);r.comment=ts.get(1);r.key=Core.key(r.user,r.comment);r.valid=true;break;}if(ts.size()==1&&ts.get(0).contains("\n")){String[] parts=ts.get(0).split("\n",2);if(Core.username(parts[0].trim())&&!parts[1].trim().isEmpty()){r.user=parts[0].trim();r.comment=parts[1].trim();r.key=Core.key(r.user,r.comment);r.valid=true;break;}}}}out.add(r);}out.sort((a,b)->Integer.compare(b.y,a.y));return out;}
    static boolean metadata(String s){String t=lower(s);return t.matches("\\d+\\s*(s|m|h|d|w|y|sec|secs|min|mins|hr|hrs|day|days|week|weeks|likes?|replies)")||t.equals("edited")||t.equals("pinned")||t.equals("author")||t.equals("verified")||t.equals("just now")||t.equals("see translation")||t.matches("view (all )?\\d+ repl(y|ies)")||t.matches("\\d+");}
    Row find(ArrayList<Row> a,String key){Row found=null;for(Row r:a)if(r.valid&&r.key.equals(key)){if(found!=null)return null;found=r;}return found;}
    String signature(ArrayList<Row>a){StringBuilder b=new StringBuilder();for(Row r:a)b.append(r.key).append(':').append(r.liked).append('|');return b.toString();}
    boolean scrollBack(ArrayList<Row> a){if(a.isEmpty())return false;AccessibilityNodeInfo p=a.get(0).reply;for(int i=0;p!=null&&i<12;i++,p=p.getParent()){if(p.isScrollable()&&p.getActionList().stream().anyMatch(x->x.getId()==AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD))return p.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);}return false;}
    AccessibilityNodeInfo editNode(AccessibilityNodeInfo root){AccessibilityNodeInfo found=null;for(AccessibilityNodeInfo n:nodes(root))if(n.isEditable()&&n.isEnabled()){if(found!=null)return null;found=n;}return found;}
    static String editText(AccessibilityNodeInfo e){return e.isShowingHintText()?"":txt(e);}
    boolean replyingTo(AccessibilityNodeInfo root,AccessibilityNodeInfo e,String user){String mention="@"+lower(user);String val=lower(editText(e));if(val.equals(mention)||val.startsWith(mention+" "))return true;String name=lower(user);for(AccessibilityNodeInfo n:nodes(root)){for(String s:new String[]{lower(txt(n)),lower(desc(n))})if(s.equals("replying to "+name)||s.equals("replying to @"+name))return true;}return false;}
    AccessibilityNodeInfo sendNode(AccessibilityNodeInfo edit){AccessibilityNodeInfo p=edit.getParent();for(int i=0;p!=null&&i<4;i++,p=p.getParent()){AccessibilityNodeInfo found=null;boolean multiple=false;for(AccessibilityNodeInfo n:nodes(p))if(exact(n,"Post")||exact(n,"Send")||exact(n,"Post comment")||exact(n,"Send comment")){if(found!=null){multiple=true;break;}found=n;}if(multiple)return null;if(found!=null&&bounds(found).centerY()>=bounds(edit).top-dp(20)&&bounds(found).centerY()<=bounds(edit).bottom+dp(20))return found;}return null;}
    static boolean diagnosticOnly(){return true;}
    void step(){AccessibilityNodeInfo root=getRootInActiveWindow();boolean ig=instagram(root);if(overlay==null)return;overlay.setVisibility(ig?View.VISIBLE:View.GONE);if(!ig){if(running)stop("از اینستاگرام خارج شدید؛ ادامه نیاز به فرمان شما دارد.");return;}refresh();if(!running)return;if(diagnosticOnly()){stop("نسخه عیب‌یابی؛ ارسال و لایک غیرفعال است.");return;}if(!commentScreen(root)){stop("صفحه تغییر کرد یا عنوان کامنت تشخیص داده نشد.");return;}ArrayList<Row> a=rows(root);JSONObject pending=store.pending();String ps=pending.optString("state");
        if(state.equals("verify")){ // Accept only visible proof inside the identified comment container. Otherwise user confirmation.
            Row r=find(a,targetKey);boolean proof=false;AccessibilityNodeInfo e=editNode(root);if(r!=null&&r.container!=null&&(e==null||!txt(e).contains(draft))){for(AccessibilityNodeInfo n:nodes(r.container))if(!r.comment.equals(draft)&&(txt(n).equals(draft)||txt(n).equals("@"+r.user+" "+draft))){proof=true;break;}}
            if(proof){store.confirm();store.log("پاسخ با شواهد صفحه تأیید شد.");state="scan";wait=0;return;}if(++wait>=5)stop("ثبت پاسخ قطعی نیست؛ وجود پاسخ را بررسی و «ثبت شده» یا «ثبت نشده» را بزنید.");return;
        }
        if(ps.equals("sending")){stop("ارسال نامطمئن؛ نیاز به تأیید شما.");return;}
        if(ps.equals("sent")){Row r=find(a,pending.optString("key"));if(r==null||r.heart==null){stop("پاسخ ثبت شده؛ همان کامنت را روی صفحه بیاورید و ادامه بزنید.");return;}if(r.liked==2){store.log("پاسخ و لایک تکمیل شد.");store.clear();state="scan";wait=0;status.setText("پاسخ و لایک ثبت شد.");return;}if(state.equals("likewait")){if(++wait>=4)stop("لایک تأیید نشد؛ همان کامنت را بررسی کنید.");return;}if(r.liked!=1||!tap(r.heart)){stop("دکمه لایک قطعی نیست؛ بررسی دستی لازم است.");return;}state="likewait";wait=0;return;}
        if(state.equals("compose")||state.equals("draft")){Row r=find(a,targetKey);AccessibilityNodeInfo e=editNode(root);if(r==null||r.liked!=1||e==null||!replyingTo(root,e,r.user)){if(++wait>=4)stop("هویت مقصد پاسخ قطعی نیست؛ پیش‌نویس را بررسی کنید.");return;}Store.Msg m=store.next();if(m==null||!m.id.equals(messageId)){stop("بانک پیام تغییر کرده است.");return;}String current=editText(e);String mention="@"+r.user;if(state.equals("compose")){if(!current.isEmpty()&&!current.equalsIgnoreCase(mention)){stop("کادر پاسخ از قبل متن دارد؛ بررسی دستی لازم است.");return;}String value=current.isEmpty()?m.text:current+" "+m.text;Bundle args=new Bundle();args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,value);if(!e.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,args)){stop("وارد کردن پاسخ ممکن نیست.");return;}draft=m.text;state="draft";wait=0;return;}String expected1=m.text,expected2=mention+" "+m.text;if(!current.equals(expected1)&&!current.equals(expected2)){stop("متن کادر پاسخ با پیام انتخابی یکسان نیست.");return;}AccessibilityNodeInfo send=sendNode(e);if(send==null){if(++wait>=4)stop("دکمه ارسال قطعی نیست؛ پیش‌نویس را دستی بررسی کنید.");return;}store.setPending(targetKey,m);if(!tap(send)){stop("نتیجه ارسال نامطمئن است؛ پاسخ را بررسی کنید.");return;}state="verify";wait=0;return;}
        if(state.equals("scrollwait")){String sig=signature(a);if(sig.equals(scrollSignature)){if(++wait>=4)stop("کامنت جدیدی در جهت بالا تشخیص داده نشد.");return;}state="scan";wait=0;}
        if(store.remaining()<=0){stop("سهمیه پیام‌ها تمام شد.");return;}if(a.isEmpty()){stop("ردیف کامنت قابل تشخیص نیست؛ صفحه را دستی بررسی کنید.");return;}
        for(Row r:a){if(r.valid&&r.liked==2)continue;if(!r.valid||r.liked!=1){stop("ساختار یکی از کامنت‌ها قطعی نیست؛ بررسی دستی لازم است.");return;}if(find(a,r.key)==null){stop("کامنت‌های مشابه در صفحه؛ انتخاب دستی لازم است.");return;}if(!Core.matches(r.comment,store.keywords())){stop("کامنت ناشناخته: "+r.comment+"\nخودتان پاسخ دهید و لایک کنید؛ سپس ادامه.");store.log("توقف: کامنت خارج از فهرست.");return;}AccessibilityNodeInfo e=editNode(root);if(e!=null&&!editText(e).isEmpty()){stop("کادر پاسخ خالی نیست؛ ابتدا آن را بررسی کنید.");return;}Store.Msg m=store.next();if(m==null){stop("سهمیه تمام شد.");return;}targetKey=r.key;messageId=m.id;draft=m.text;if(!tap(r.reply)){stop("باز کردن پاسخ همان کامنت ممکن نیست.");return;}state="compose";wait=0;status.setText("در حال بررسی مقصد پاسخ…");return;}
        scrollSignature=signature(a);if(!scrollBack(a)){stop("کامنت لایک‌نشده در بخش قابل دسترس یافت نشد؛ صفحه را دستی جابه‌جا کنید.");return;}state="scrollwait";wait=0;
    }
}
