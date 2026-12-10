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
    boolean running=false, connected=false, minimized=false; String state="idle", targetKey="", scrollSignature=""; String messageId="", draft="", account="", targetUser=""; int wait=0, baselineProof=0, parentIndent=-1; boolean imeDismissed=false, expanded=false; WindowManager.LayoutParams params;
    final Runnable tick=new Runnable(){public void run(){if(!connected)return;try{step();}catch(RuntimeException e){stop("خطای داخلی؛ عملیات متوقف شد.");if(store!=null)store.log("خطا: "+e.getClass().getSimpleName());}finally{if(connected)handler.postDelayed(this,running?stepDelay():1100);}}};
    // Increase check frequency by 20%, preserving the former time budgets.
    static int oldDelay(int setting){return Math.max(500,Math.round(setting*0.8f));}
    static int fasterDelay(int setting){return Math.max(1,Math.round(oldDelay(setting)/1.2f));}
    int stepDelay(){return fasterDelay(store.p.getInt("step_ms",850));}
    static int scaledWait(int oldTicks,int setting){return (int)Math.ceil(oldTicks*(double)oldDelay(setting)/fasterDelay(setting));}
    int waitLimit(int oldTicks){return scaledWait(oldTicks,store.p.getInt("step_ms",850));}
    @Override protected void onServiceConnected(){super.onServiceConnected();store=new Store(this);wm=(WindowManager)getSystemService(WINDOW_SERVICE);connected=true;makeOverlay();handler.removeCallbacks(tick);handler.post(tick);}
    @Override public void onAccessibilityEvent(AccessibilityEvent event){}
    @Override public void onInterrupt(){stop("دسترسی قطع شد.");}
    @Override public void onDestroy(){connected=false;running=false;busy=false;handler.removeCallbacksAndMessages(null);if(overlay!=null&&wm!=null)try{wm.removeView(overlay);}catch(Exception ignored){}super.onDestroy();}
    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    TextView label(String t,int size){TextView v=new TextView(this);v.setText(t);v.setTextColor(MainActivity.FG);v.setTextSize(size);v.setGravity(Gravity.RIGHT);return v;}
    Button button(String text,int color,Runnable r){Button b=new Button(this);b.setText(text);b.setTextSize(13);b.setAllCaps(false);b.setTextColor(MainActivity.FG);b.setBackground(MainActivity.bg(color,dp(9)));b.setMinHeight(0);b.setMinimumHeight(0);b.setPadding(dp(6),0,dp(6),0);b.setOnClickListener(v->{try{r.run();}catch(RuntimeException e){stop("خطای داخلی؛ عملیات متوقف شد.");}});return b;}
    void add(LinearLayout l,Button b){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(39),1);lp.setMargins(dp(2),dp(3),dp(2),dp(3));l.addView(b,lp);}
    void makeOverlay(){overlay=new LinearLayout(this);overlay.setOrientation(1);overlay.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);overlay.setBackground(MainActivity.bg(0xf020253a,dp(15)));overlay.setPadding(dp(9),dp(5),dp(9),dp(5));TextView head=label("Comment Reply  ◈  ۱.۰.۹",15);overlay.addView(head);counter=label("",12);overlay.addView(counter);status=label("صفحه کامنت را باز کنید.",12);status.setMaxLines(5);overlay.addView(status);actions=new LinearLayout(this);overlay.addView(actions);start=button("شروع",MainActivity.ACCENT,this::begin);pause=button("توقف",0xff535d75,()->stop("توقف دستی؛ برای ادامه صفحه را بررسی کنید."));cancel=button("لغو",0xff8e354a,()->{stop("عملیات لغو شد؛ اطلاعات محفوظ است.");state="idle";});add(actions,start);add(actions,pause);add(actions,cancel);recovery=new LinearLayout(this);overlay.addView(recovery);yes=button("ثبت شده",0xff197958,()->resolve(true));no=button("ثبت نشده",0xff8e354a,()->resolve(false));add(recovery,yes);add(recovery,no);recovery.setVisibility(View.GONE);Button diag=button("عیب‌یابی صفحه",0xff353d58,this::diagnose);overlay.addView(diag,new LinearLayout.LayoutParams(-1,dp(34)));params=new WindowManager.LayoutParams(dp(276),-2,WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,PixelFormat.TRANSLUCENT);params.gravity=Gravity.TOP|Gravity.START;params.x=dp(12);params.y=dp(64);overlay.setVisibility(View.GONE);wm.addView(overlay,params);head.setOnTouchListener(new View.OnTouchListener(){float x,y;int ox,oy;boolean moved;public boolean onTouch(View v,android.view.MotionEvent e){switch(e.getActionMasked()){case MotionEvent.ACTION_DOWN:x=e.getRawX();y=e.getRawY();ox=params.x;oy=params.y;moved=false;return true;case MotionEvent.ACTION_MOVE:float dx=e.getRawX()-x,dy=e.getRawY()-y;if(Math.abs(dx)+Math.abs(dy)>dp(8))moved=true;if(moved){params.x=Math.max(0,Math.min(getResources().getDisplayMetrics().widthPixels-dp(276),ox+(int)dx));params.y=Math.max(0,Math.min(getResources().getDisplayMetrics().heightPixels-dp(180),oy+(int)dy));wm.updateViewLayout(overlay,params);}return true;case MotionEvent.ACTION_UP:if(!moved){minimized=!minimized;counter.setVisibility(minimized?View.GONE:View.VISIBLE);status.setVisibility(minimized?View.GONE:View.VISIBLE);actions.setVisibility(minimized?View.GONE:View.VISIBLE);diag.setVisibility(minimized?View.GONE:View.VISIBLE);refresh();}return true;}return false;}});}
    // Diagnostic build: logs structural information only; never logs comments or usernames.
    void diagnose(){
        if(running)stop("برای عیب‌یابی متوقف شد.");
        AccessibilityNodeInfo root=getRootInActiveWindow();
        if(!instagram(root)){stop("فقط در صفحه اینستاگرام عیب‌یابی کنید.");return;}
        StringBuilder b=new StringBuilder("عیب‌یابی نسخه ۱.۰.۹ (بدون متن شخصی):\n");
        b.append("pending=").append(store.pending().optString("state","none")).append(" ime=").append(imeVisible()).append(" step_ms=").append(stepDelay()).append("\n");
        b.append("sheet=").append(sheetScreen(root)).append(" screen=").append(commentScreen(root)).append("\n");
        b.append(rowReport(root));
        JSONObject pending=store.pending();
        if(pending.has("state")){
            ArrayList<Row> a=rows(root);Row r=find(a,pending.optString("key"));
            b.append("pending_target_visible=").append(r!=null).append("\n");
            if(r!=null){String previousDraft=draft;draft=pending.optString("text");try{b.append("pending_reply_proof=").append(replyProof(a,r)).append("\n");}finally{draft=previousDraft;}}
        }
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
    void refresh(){if(overlay==null)return;counter.setText("پاسخ ثبت‌شده: "+store.used()+"  |  باقی‌مانده: "+store.remaining());start.setText(running?"در حال اجرا":"شروع / ادامه");start.setEnabled(!running);pause.setEnabled(running);boolean uncertain=!diagnosticOnly()&&store.pending().optString("state").equals("sending")&&!running;recovery.setVisibility(uncertain&&!minimized?View.VISIBLE:View.GONE);}
    void stop(String reason){resumeLikeConfirmed=false;running=false;busy=false;state="idle";if(status!=null)status.setText(reason);if(store!=null)refresh();}
    void begin(){
        if(running)return;
        AccessibilityNodeInfo root=getRootInActiveWindow();
        if(!sheetScreen(root)){stop("ابتدا صفحه کامنت اینستاگرام را باز کنید.");return;}
        String pending=store.pending().optString("state");
        if(pending.equals("sending")){stop("ارسال قبلی نامطمئن است؛ ابتدا وجود پاسخ را بررسی کنید.");return;}
        if(pending.equals("sent")){
            targetKey=store.pending().optString("key");
            // Old pending state may refer to another post. Resume only after the user deliberately opens it.
            if(find(rows(root),targetKey)==null){stop("همان کامنت قبلی را کامل نمایش دهید.");return;}
            running=true;busy=true;state="like";wait=0;refresh();return;
        }
        AccessibilityNodeInfo e=editNode(root);
        if(e==null||!editText(e).isEmpty()||!e.isShowingHintText()){stop("پیش از شروع پاسخ قبلی را ببندید و کادر را خالی کنید.");return;}
        account=accountFromHint(txt(e));parentIndent=-1;skipLogKeys.clear();running=true;busy=true;state="scan";wait=0;scrollSignature="";
        status.setText("در حال بررسی از پایین به بالا…");refresh();
    }
    void scan(AccessibilityNodeInfo root,ArrayList<Row> a){
        AccessibilityNodeInfo e=editNode(root);
        if(e==null||!editText(e).isEmpty()||!e.isShowingHintText()){stop("کادر پاسخ باید خالی باشد.");return;}
        if(store.remaining()<=0){stop("سهمیه پیام‌ها تمام شد.");return;}
        if(a.isEmpty()){stop("ردیف کامنت قابل شناسایی نیست.");return;}
        if(account.isEmpty())account=accountFromHint(txt(e));
        if(parentIndent<0){for(Row r:a)if(!r.partial&&r.nameX>=0)parentIndent=parentIndent<0?r.nameX:Math.min(parentIndent,r.nameX);}
        for(int i=0;i<a.size();i++){
            Row r=a.get(i);
            // Skip evidence is evaluated before text or identity validation.
            if(r.liked==2||r.redEvidence||r.ownEdit||r.deleted||(!account.isEmpty()&&account.equalsIgnoreCase(r.user)))continue;
            if(parentIndent>=0&&r.nameX>parentIndent+dp(8))continue;
            if(r.partial)continue;
            // No pending transaction exists at scan time. Unidentifiable rows may be skipped,
            // but a positively identified white-heart comment with unknown text needs review.
            boolean known=Core.matches(r.comment,store.keywords());
            boolean unique=known&&r.valid&&find(a,r.key)!=null&&uniqueUser(a,r.user);
            int decision=scanDecision(r.liked,r.reply!=null,!r.user.isEmpty(),known,r.valid,unique);
            if(decision==1){logSkip(a,r,"ردیف یا هویت قابل تشخیص نیست");continue;}
            if(decision==2){logSkip(a,r,"هویت کامنت یکتا نیست؛ بدون ارسال رد شد");continue;}
            if(decision==3){stop("کامنت ناشناخته؛ دستی بررسی کنید.");return;}
            Store.Msg m=nextRoundMessage();if(m==null){stop("سهمیه تمام شد.");return;}
            targetKey=r.key;targetUser=r.user;messageId=m.id;draft=m.text;wait=0;imeDismissed=false;expanded=false;
            baselineProof=replyProof(a,r);
            if(baselineProof!=0){logSkip(a,r,"پاسخ مشابه از قبل دیده شد");continue;}
            state="compose";
            if(!tap(r.reply)){stop("باز کردن پاسخ ممکن نیست؛ دستی بررسی کنید.");return;}
            status.setText("در حال باز کردن پاسخ…");return;
        }
        requestScroll(root,a);
    }
    // Return 0=eligible, 1=unreadable, 2=ambiguous identity, 3=unknown keyword.
    static int scanDecision(int liked,boolean reply,boolean user,boolean known,boolean valid,boolean unique){
        if(liked!=1||!reply||!user)return 1;
        if(!known)return 3;
        if(!valid||!unique)return 2;
        return 0;
    }
    final LinkedHashSet<String> skipLogKeys=new LinkedHashSet<>();
    void logSkip(ArrayList<Row> a,Row r,String reason){
        String k=reason+"|"+signature(a)+"|"+r.y;
        if(skipLogKeys.add(k)){
            if(skipLogKeys.size()>256)skipLogKeys.remove(skipLogKeys.iterator().next());
            store.log(reason+"؛ بدون لایک یا پاسخ.");
        }
    }
    void requestScroll(AccessibilityNodeInfo root,ArrayList<Row> a){
        AccessibilityNodeInfo list=null;for(AccessibilityNodeInfo n:nodes(root))if(id(n,"sticky_header_list")){if(list!=null){stop("لیست کامنت یکتا نیست.");return;}list=n;}
        if(list==null||!list.isScrollable()||!list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)){stop("به انتهای قابل دسترس رسیدیم؛ در صورت نیاز صفحه را دستی جابه‌جا کنید.");return;}
        scrollSignature=signature(a);state="scrollwait";wait=0;status.setText("در حال حرکت به کامنت‌های بالاتر…");
    }
    static String accountFromHint(String hint){
        java.util.regex.Matcher m=Pattern.compile("(?i)^Comment as @?([A-Za-z0-9._]{1,30})(?:…|\\.\\.\\.)?$").matcher(hint);
        if(!m.matches())return "";
        // Truncated account names cannot establish author identity.
        if(hint.endsWith("…")||hint.endsWith("..."))return "";
        return Core.username(m.group(1))?m.group(1):"";
    }
    static int roundIndex(int[] used,int[] limits,boolean[] active){
        if(used.length!=limits.length||used.length!=active.length)throw new IllegalArgumentException();
        int best=-1;
        for(int i=0;i<used.length;i++)if(active[i]&&used[i]<limits[i]&&(best<0||used[i]<used[best]))best=i;
        return best;
    }
    Store.Msg nextRoundMessage(){
        ArrayList<Store.Msg> a=store.messages();int[] used=new int[a.size()],limits=new int[a.size()];boolean[] active=new boolean[a.size()];
        for(int i=0;i<a.size();i++){Store.Msg m=a.get(i);used[i]=m.used;limits[i]=m.limit;active[i]=m.active;}
        int n=roundIndex(used,limits,active);return n<0?null:a.get(n);
    }
    static boolean uniqueUser(ArrayList<Row> a,String user){int n=0;for(Row r:a)if(r.user.equalsIgnoreCase(user))n++;return n==1;}
    Row reviewedTarget(AccessibilityNodeInfo root,ArrayList<Row> a,AccessibilityNodeInfo e){
        Row r=find(a,targetKey);if(r==null||r.liked!=1||!uniqueUser(a,r.user)||e==null||!replyingTo(root,e,r.user))return null;
        return r;
    }
    boolean replyBanner(AccessibilityNodeInfo root,String user){
        if(user.isEmpty())return false;
        String name=lower(user);boolean match=false;
        for(AccessibilityNodeInfo n:nodes(root))for(String raw:new String[]{txt(n),desc(n)}){
            String v=lower(proofText(raw));if(!v.startsWith("replying to "))continue;
            if(v.equals("replying to "+name)||v.equals("replying to @"+name))match=true;
            else return false;
        }
        return match;
    }
    boolean exactDestination(AccessibilityNodeInfo root,ArrayList<Row> a,AccessibilityNodeInfo e){
        if(e==null||targetUser.isEmpty()||e.isShowingHintText())return false;
        String text=editText(e),mention="@"+targetUser;
        if(!text.equals(mention)&&!text.equals(mention+" "+draft))return false;
        boolean hasBanner=false;
        for(AccessibilityNodeInfo n:nodes(root))for(String raw:new String[]{txt(n),desc(n)})if(lower(proofText(raw)).startsWith("replying to "))hasBanner=true;
        if(hasBanner&&!replyBanner(root,targetUser))return false;
        Row r=reviewedTarget(root,a,e);
        if(r!=null&&r.user.equalsIgnoreCase(targetUser))return true;
        // IME can hide the chosen row. Only an explicit, matching reply banner may substitute for it.
        if(!imeVisible()||!replyBanner(root,targetUser))return false;
        int visible=0;for(Row c:a)if(c.user.equalsIgnoreCase(targetUser)){visible++;if(!c.partial&&!c.key.equals(targetKey))return false;if(c.liked==2)return false;}
        return visible<=1;
    }
    void submitDraft(){
        if(!running||!state.equals("draft"))return;
        AccessibilityNodeInfo root=getRootInActiveWindow();if(!sheetScreen(root)){stop("صفحه تغییر کرده است؛ ارسال انجام نشد.");return;}
        AccessibilityNodeInfo e=editNode(root);ArrayList<Row> a=rows(root);Row r=reviewedTarget(root,a,e);Store.Msg m=nextRoundMessage();
        if(!exactDestination(root,a,e)||m==null||!m.id.equals(messageId)||!m.text.equals(draft)||!editText(e).equals("@"+targetUser+" "+draft)){stop("متن یا مقصد تغییر کرده است؛ ارسال انجام نشد.");return;}
        AccessibilityNodeInfo send=sendNode(e);if(send==null){stop("دکمه ارسال قطعی نیست؛ ارسال انجام نشد.");return;}
        if(store.pending().has("state")){stop("ابتدا وضعیت پاسخ قبلی را مشخص کنید.");return;}
        if(baselineProof!=0||(r!=null&&replyProof(a,r)!=0)){stop("متن مشابه از قبل در پاسخ‌های همین کامنت دیده شد؛ دستی بررسی کنید.");return;}
        store.setPending(targetKey,m);confirmChoice="";
        boolean clicked=tap(send);
        store.log("درخواست ارسال: action="+clicked+"؛ انتظار برای مشاهده پاسخ واقعی.");
        if(!clicked){stop("کلیک ارسال تأیید نشد؛ قبل از هر تلاش مجدد پاسخ را بررسی کنید.");return;}
        state="verify";wait=0;imeDismissed=false;status.setText("در حال بررسی ثبت واقعی پاسخ…");
    }
    void resolve(boolean sent){if(running||!store.pending().optString("state").equals("sending"))return;
        if(!confirmChoice.equals(sent?"yes":"no")){confirmChoice=sent?"yes":"no";status.setText(sent?"اگر پاسخ زیر همان کامنت ثبت شده، دوباره «ثبت شده» را بزنید.":"اگر پاسخ ارسال نشده و پیش‌نویس پاک شده، دوباره «ثبت نشده» را بزنید.");return;}confirmChoice="";if(sent){store.confirm();store.log("ثبت پاسخ با تأیید کاربر؛ لایک در انتظار.");begin();}else{store.clear();store.log("عدم ارسال با تأیید کاربر.");stop("وضعیت ارسال پاک شد؛ صفحه را بررسی و ادامه را بزنید.");}}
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
    // A skip-only signal: never use this to click or confirm a pending like.
    static boolean redLabel(String label){
        String v=lower(label);
        return Pattern.compile("(?<![a-z])unlike(?![a-z])").matcher(v).find()
            &&Pattern.compile("(?<![a-z])comment(?![a-z])").matcher(v).find();
    }
    static boolean deletedHeader(String label){
        String v=lower(proofText(label));
        return v.equals("instagram user")||v.equals("deleted account")||v.equals("deleted user")
            ||v.equals("user not found")||v.equals("account deleted")||v.equals("account unavailable")||v.equals("user unavailable")||v.equals("this account is unavailable")||v.equals("کاربر اینستاگرام")
            ||v.equals("حساب حذف شده")||v.equals("حساب حذف‌شده")||v.equals("کاربر حذف شده")
            ||v.equals("کاربر حذف‌شده")||v.equals("کاربر یافت نشد");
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
    static class Row {AccessibilityNodeInfo container,reply,heart;String user="",comment="",key="",raw="",shape="",age="";int liked=0,y,nameX=-1;boolean valid=false,partial=false,ownEdit=false,redEvidence=false,deleted=false;}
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
            boolean explicitRed=false;
            for(AccessibilityNodeInfo n:all)if(str(n.getClassName()).endsWith("Button")&&n.isClickable()&&redLabel(desc(n)))explicitRed=true;
            if(replies.isEmpty()&&hearts.isEmpty()&&!explicitRed)continue; // View more replies / separator
            Row r=new Row();r.container=item;Rect br=bounds(item);r.y=br.centerY();r.partial=br.top<=viewport.top||br.bottom>=viewport.bottom;
            if(hearts.size()==1){r.heart=hearts.get(0);r.liked=like(r.heart);}
            if(replies.size()==1)r.reply=replies.get(0);
            for(AccessibilityNodeInfo n:all){
                String cls=str(n.getClassName());
                if(exact(n,"Edit")&&n.isClickable()&&cls.endsWith("Button"))r.ownEdit=true;
                if(cls.endsWith("Button")&&n.isClickable()&&redLabel(desc(n)))r.redEvidence=true;
                // Match only the account header, not arbitrary comment body text.
                if(cls.endsWith("TextView")&&!n.isEditable()&&deletedHeader(value(n))){
                    AccessibilityNodeInfo header=n.getParent();Rect nb=bounds(n);
                    if(header!=null&&r.reply!=null&&nb.bottom<=bounds(r.reply).top){
                        Rect hb=bounds(header);
                        if(nb.top<=hb.top+dp(4))r.deleted=true;
                    }else if(header!=null&&r.reply==null&&nb.top<=br.top+dp(24))r.deleted=true;
                }
            }
            if(r.reply!=null){
                Rect replyBounds=bounds(r.reply);AccessibilityNodeInfo group=r.reply.getParent();
                ArrayList<AccessibilityNodeInfo> names=new ArrayList<>();
                for(AccessibilityNodeInfo n:nodes(group))if(str(n.getClassName()).endsWith("TextView")&&!str(n.getClassName()).endsWith("EditText")&&Core.username(value(n))&&bounds(n).bottom<=replyBounds.top)names.add(n);
                // A Follow or Author label can be a TextView as well. Bind the name to the actual body prefix.
                ArrayList<AccessibilityNodeInfo> matchingNames=new ArrayList<>(),matchingBodies=new ArrayList<>();
                ArrayList<AccessibilityNodeInfo> fallbackNames=new ArrayList<>(),fallbackBodies=new ArrayList<>();
                for(AccessibilityNodeInfo name:names){
                    AccessibilityNodeInfo header=name.getParent();if(header==null)continue;Rect nb=bounds(name);
                    for(int j=0;j<header.getChildCount();j++){
                        AccessibilityNodeInfo n=header.getChild(j);if(n==null||!n.isVisibleToUser())continue;Rect c=bounds(n);String v=value(n);
                        if(c.top<nb.bottom||c.bottom>replyBounds.top||v.isEmpty()||n.isClickable()||n.isEditable())continue;
                        if(!rawBody(v,value(name)).isEmpty()){matchingNames.add(name);matchingBodies.add(n);}
                        if(!headerLabel(value(name))&&Core.matches(v,store.keywords())){fallbackNames.add(name);fallbackBodies.add(n);}
                    }
                }
                if(matchingNames.isEmpty()&&fallbackNames.size()==1){matchingNames=fallbackNames;matchingBodies=fallbackBodies;}
                if(matchingNames.size()==1){
                    AccessibilityNodeInfo name=matchingNames.get(0);r.user=value(name);r.nameX=bounds(name).left;Rect nb=bounds(name);AccessibilityNodeInfo header=name.getParent();
                    r.raw=value(matchingBodies.get(0));r.shape=knownShape(r.raw,r.user,store.keywords());r.comment=plainComment(r.raw,r.user,store.keywords());
                    for(int j=0;j<header.getChildCount();j++){AccessibilityNodeInfo n=header.getChild(j);if(n==null||!n.isVisibleToUser())continue;Rect c=bounds(n);String v=value(n);if(c.top<=nb.bottom&&c.left>=nb.right&&(metadata(v)||recentAge(v))){if(recentAge(v)||r.age.isEmpty())r.age=v;}}
                }
            }
            if(!r.deleted&&r.reply!=null&&r.heart!=null&&!r.user.isEmpty()&&!r.comment.isEmpty()&&!r.partial){r.valid=true;r.key=Core.key(r.user,r.comment);}
            out.add(r);
        }
        out.sort((a,b)->Integer.compare(b.y,a.y));return out;
    }
    String rowReport(AccessibilityNodeInfo root){StringBuilder b=new StringBuilder();ArrayList<Row>a=rows(root);b.append("rows=").append(a.size()).append(" (bottom-to-top)\n");int i=0;for(Row r:a){b.append(++i).append(" heart=").append(r.liked==1?"WHITE":r.liked==2?"RED":"UNKNOWN").append(" partial=").append(r.partial).append(" reply=").append(r.reply!=null).append(" user=").append(!r.user.isEmpty()).append(" known=").append(!r.comment.isEmpty()).append(" ready=").append(r.valid).append(" redEvidence=").append(r.redEvidence).append(" deleted=").append(r.deleted).append(" ownEdit=").append(r.ownEdit).append(" recent=").append(recentAge(r.age)).append(" shape=").append(r.shape).append('\n');}return b.toString();}
    static boolean metadata(String s){String t=lower(s);return t.matches("\\d+\\s*(s|m|h|d|w|y|sec|secs|min|mins|hr|hrs|day|days|week|weeks|likes?|replies)")||t.matches("\\d+\\s+(seconds?|minutes?|hours?|days?|weeks?|months?|years?) ago")||t.equals("edited")||t.equals("pinned")||t.equals("author")||t.equals("verified")||t.equals("just now")||t.equals("see translation")||t.matches("view (all )?\\d+ repl(y|ies)")||t.matches("\\d+");}
    Row find(ArrayList<Row> a,String key){Row found=null;for(Row r:a)if(r.valid&&r.key.equals(key)){if(found!=null)return null;found=r;}return found;}
    String signature(ArrayList<Row>a){StringBuilder b=new StringBuilder();for(Row r:a)b.append(r.key).append(':').append(r.liked).append(':').append(r.redEvidence).append(':').append(r.deleted).append(':').append(r.partial).append(':').append(r.y).append('|');return b.toString();}
    boolean scrollBack(ArrayList<Row> a){if(a.isEmpty())return false;AccessibilityNodeInfo p=a.get(0).reply;for(int i=0;p!=null&&i<12;i++,p=p.getParent()){if(p.isScrollable()&&p.getActionList().stream().anyMatch(x->x.getId()==AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD))return p.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);}return false;}
    AccessibilityNodeInfo editNode(AccessibilityNodeInfo root){AccessibilityNodeInfo found=null;for(AccessibilityNodeInfo n:nodes(root))if(id(n,"layout_comment_thread_edittext_multiline")&&n.isEditable()&&n.isEnabled()){if(found!=null)return null;found=n;}return found;}
    static String editText(AccessibilityNodeInfo e){return e.isShowingHintText()?"":txt(e);}
    boolean replyingTo(AccessibilityNodeInfo root,AccessibilityNodeInfo e,String user){String mention="@"+lower(user);String val=lower(editText(e));if(val.equals(mention)||val.startsWith(mention+" "))return true;String name=lower(user);for(AccessibilityNodeInfo n:nodes(root)){for(String s:new String[]{lower(txt(n)),lower(desc(n))})if(s.equals("replying to "+name)||s.equals("replying to @"+name))return true;}return false;}
    AccessibilityNodeInfo sendNode(AccessibilityNodeInfo edit){
        if(edit==null)return null;AccessibilityNodeInfo p=edit.getParent();if(p==null||!id(p,"comment_composer_parent_updated"))return null;
        AccessibilityNodeInfo found=null;for(int i=0;i<p.getChildCount();i++){AccessibilityNodeInfo n=p.getChild(i);if(n!=null&&id(n,"layout_comment_thread_post_button_icon")&&exact(n,"Post")&&n.isVisibleToUser()&&n.isEnabled()&&n.isClickable()){if(found!=null)return null;found=n;}}
        return found;
    }
    static boolean headerLabel(String value){String v=lower(value);return v.equals("follow")||v.equals("following")||v.equals("author")||v.equals("verified")||v.equals("edited")||v.equals("pinned");}
    static String proofText(String value){
        if(value==null)return "";
        return java.text.Normalizer.normalize(value,java.text.Normalizer.Form.NFC)
            .replaceAll("[\\u200e\\u200f\\u061c\\u202a-\\u202e\\u2066-\\u2069\\ufe0e\\ufe0f]", "")
            .replaceAll("[\\s\\p{Z}]+", " ").trim();
    }
    static boolean recentAge(String age){String v=lower(proofText(age));return v.matches("(?:just now|now|(?:[0-9]|[1-5][0-9])\\s*(?:s|sec|secs|seconds?)(?: ago)?)(?:\\s*[·•・]\\s*(?:author|edited))?");}
    static String rawBody(String raw,String user){
        String gap="[\\s\\p{Z}\\u200e\\u200f\\u061c\\u202a-\\u202e\\u2066-\\u2069]";
        String prefix="(?i)^"+Pattern.quote(user)+gap+"+(?:said|commented|wrote|says)"+"(?:"+gap+"*[:：]"+gap+"*|"+gap+"+)";
        java.util.regex.Matcher m=Pattern.compile(prefix).matcher(raw);return m.find()?raw.substring(m.end()).trim():"";
    }
    int replyProof(ArrayList<Row> a,Row target){
        // List is sorted bottom-to-top. Only examine replies under the exact parent.
        int idx=a.indexOf(target),count=0;if(idx<0||target.nameX<0)return 0;
        String expected=proofText(draft),expectedMention=proofText("@"+target.user+" "+draft);
        for(int j=idx-1;j>=0;j--){Row c=a.get(j);
            if(c.nameX<0||c.nameX<=target.nameX+dp(8))break;
            if(c.user.isEmpty()||c.raw.isEmpty())continue;
            String body=proofText(rawBody(c.raw,c.user));
            if(!body.equals(expected)&&!body.equals(expectedMention))continue;
            if(account.isEmpty()){if(!c.ownEdit)continue;}else if(!account.equalsIgnoreCase(c.user))continue;
            if(recentAge(c.age))count++;
        }
        return count;
    }
    boolean expandReplies(Row target){
        AccessibilityNodeInfo list=target.container.getParent();if(list==null||!id(list,"sticky_header_list"))return false;
        for(int i=0;i+1<list.getChildCount();i++){AccessibilityNodeInfo n=list.getChild(i);if(n==null||!n.equals(target.container))continue;
            AccessibilityNodeInfo next=list.getChild(i+1);if(next==null||!next.isVisibleToUser())return false;
            boolean label=false;for(AccessibilityNodeInfo x:nodes(next)){String v=lower(value(x));if(v.matches("view (?:all )?\\d+ (?:more )?repl(?:y|ies)"))label=true;if(reply(x))return false;}
            return label&&next.isClickable()&&next.isEnabled()&&tap(next);
        }return false;
    }
    boolean imeVisible(){try{for(AccessibilityWindowInfo w:getWindows())if(w.getType()==AccessibilityWindowInfo.TYPE_INPUT_METHOD)return true;}catch(RuntimeException ignored){}return false;}
    static boolean diagnosticOnly(){return false;}
    void step(){
        AccessibilityNodeInfo root=getRootInActiveWindow();boolean ig=instagram(root);if(overlay==null)return;overlay.setVisibility(ig?View.VISIBLE:View.GONE);
        if(!ig){if(running)stop("از اینستاگرام خارج شدید؛ عملیات متوقف شد.");return;}refresh();if(!running)return;
        if(!sheetScreen(root)){stop("صفحه تغییر کرد؛ عملیات متوقف شد.");return;}
        ArrayList<Row> a=rows(root);AccessibilityNodeInfo e=editNode(root);
        if(state.equals("scrollwait")){
            if(!signature(a).equals(scrollSignature)){state="scan";wait=0;return;}
            if(++wait>=waitLimit(7))stop("حرکت بیشتر در لیست تأیید نشد.");return;
        }
        if(state.equals("verify")){
            if(!store.pending().optString("state").equals("sending")){stop("وضعیت ارسال نامعتبر است.");return;}
            // Close the keyboard only after the send cleared the composer.
            if(e!=null&&editText(e).isEmpty()&&e.isShowingHintText()&&imeVisible()&&!imeDismissed){
                imeDismissed=true;boolean closed=performGlobalAction(GLOBAL_ACTION_BACK);store.log("بستن کیبورد پس از ارسال: action="+closed);return;
            }
            Row r=find(a,targetKey);
            if(e!=null&&editText(e).isEmpty()&&e.isShowingHintText()&&r!=null){
                int proof=replyProof(a,r);if(proof==1&&baselineProof==0){store.confirm();store.log("پاسخ تازه زیر کامنت هدف دیده شد؛ آماده لایک.");state="like";wait=0;return;}
                if(proof>1){stop("بیش از یک پاسخ مشابه دیده شد؛ بررسی دستی لازم است.");return;}
                if(!expanded&&wait>=waitLimit(2)){expanded=true;if(expandReplies(r)){status.setText("در حال بررسی پاسخ‌های همین کامنت…");}}
            }
            if(++wait>=waitLimit(15)){store.log("verify timeout: target="+(r!=null)+" composerEmpty="+(e!=null&&editText(e).isEmpty())+" hint="+(e!=null&&e.isShowingHintText())+" expanded="+expanded+" proof="+(r==null?0:replyProof(a,r)));stop("ثبت واقعی پاسخ قابل تأیید نیست؛ پاسخ را بررسی کنید. ارسال دوباره خودکار انجام نمی‌شود.");}return;
        }
        if(state.equals("like")||state.equals("likewait")){
            if(!store.pending().optString("state").equals("sent")){stop("ثبت پاسخ قطعی نیست؛ لایک انجام نشد.");return;}
            Row r=find(a,targetKey);
            if(r!=null&&r.liked==2){store.clear();store.log("قلب همان کامنت قرمز شد؛ چرخه کامل.");state="scan";wait=0;status.setText("پاسخ و لایک ثبت شد؛ کامنت بعدی…");refresh();return;}
            if(state.equals("like")&&r!=null&&r.liked==1&&e!=null&&editText(e).isEmpty()&&e.isShowingHintText()){
                state="likewait";wait=0;boolean clicked=tap(r.heart);store.log("درخواست لایک: action="+clicked);if(!clicked){stop("کلیک لایک قطعی نیست؛ قلب همان کامنت را بررسی کنید.");return;}status.setText("در حال بررسی قرمز شدن قلب…");return;
            }
            if(++wait>=waitLimit(10)){store.log("like timeout: target="+(r!=null)+" heart="+(r==null?0:r.liked));stop("لایک یا محل کامنت قطعی نیست؛ پاسخ دوباره ارسال نمی‌شود.");}return;
        }
        if(store.pending().has("state")){stop("وضعیت پاسخ قبلی نیاز به بررسی دارد.");return;}
        if(state.equals("scan")){scan(root,a);return;}
        if(!state.equals("compose")&&!state.equals("draft")){stop("وضعیت غیرمنتظره؛ عملیات متوقف شد.");return;}
        // Keep the keyboard open when the reply destination can be established.
        if(!exactDestination(root,a,e)){
            if(++wait>=waitLimit(2)&&imeVisible()&&!imeDismissed&&e!=null&&!e.isShowingHintText()){
                imeDismissed=true;boolean closed=performGlobalAction(GLOBAL_ACTION_BACK);store.log("بستن کیبورد فقط برای رفع ابهام مقصد: action="+closed);return;
            }
            if(wait>=waitLimit(13))stop("مقصد پاسخ قطعی نیست؛ کادر پاسخ را بررسی کنید.");return;
        }
        Store.Msg m=nextRoundMessage();if(m==null||!m.id.equals(messageId)||!m.text.equals(draft)){stop("بانک پیام تغییر کرده است.");return;}
        String mention="@"+targetUser;String current=editText(e);
        if(state.equals("compose")){
            if(!current.equals(mention)){if(++wait>=waitLimit(7))stop("منشن خودکار همان کاربر قطعی نیست؛ بررسی دستی لازم است.");return;}
            Bundle args=new Bundle();args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,mention+" "+draft);
            if(!e.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,args)){stop("وارد کردن پیش‌نویس ممکن نیست.");return;}
            state="draft";wait=0;status.setText("در حال بررسی متن و مقصد پاسخ…");return;
        }
        if(!current.equals(mention+" "+draft)||sendNode(e)==null){if(++wait>=waitLimit(8)){store.log("draft timeout: textMatch="+current.equals(mention+" "+draft)+" postButton="+(sendNode(e)!=null));stop("پیش‌نویس یا دکمه ارسال قطعی نیست؛ ارسال انجام نشد.");}return;}
        submitDraft();
    }
}
