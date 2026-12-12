package com.commentreply.app;

import android.accessibilityservice.AccessibilityService;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.*;
import android.view.*;
import android.view.accessibility.*;
import android.widget.*;
import android.content.*;
import org.json.JSONObject;
import java.util.*;
import java.util.regex.Pattern;

/** Local, event-driven reply assistant. Only an explicit user tap can prepare one draft.
 * Posting, liking and scrolling remain user actions. No screenshots or hidden data access. */
public class CommentService extends AccessibilityService {
    static volatile boolean busy=false;
    static final String IG="com.instagram.android";
    final Handler handler=new Handler(Looper.getMainLooper());
    Store store; WindowManager wm; LinearLayout overlay, controls, recovery;
    TextView status,counter,preview; Button prepare,yes,no,finish,diagnostic;
    WindowManager.LayoutParams params;
    boolean connected=false,minimized=false;
    String confirmation="";
    boolean updateQueued=false;
    final Runnable update=new Runnable(){public void run(){updateQueued=false;if(!connected)return;try{updatePanel();}catch(RuntimeException e){if(prepare!=null)prepare.setEnabled(false);if(status!=null)status.setText("خطا در خواندن صفحه؛ دوباره صفحه را باز کنید.");}}};
    // Watchdog only refreshes when events are unavailable; it never performs an action on Instagram.
    final Runnable watchdog=new Runnable(){public void run(){if(!connected)return;scheduleUpdate();handler.postDelayed(this,1500);}};
    void scheduleUpdate(){if(!connected||updateQueued)return;updateQueued=true;handler.post(update);}
    @Override protected void onServiceConnected(){super.onServiceConnected();store=new Store(this);wm=(WindowManager)getSystemService(WINDOW_SERVICE);connected=true;makeOverlay();scheduleUpdate();handler.postDelayed(watchdog,1500);}
    @Override public void onAccessibilityEvent(AccessibilityEvent event){if(event!=null&&event.getPackageName()!=null&&IG.contentEquals(event.getPackageName()))scheduleUpdate();}
    @Override public void onInterrupt(){busy=false;confirmation="";if(overlay!=null)overlay.setVisibility(View.GONE);}
    @Override public void onDestroy(){connected=false;busy=false;handler.removeCallbacksAndMessages(null);if(overlay!=null&&wm!=null)try{wm.removeView(overlay);}catch(RuntimeException ignored){}super.onDestroy();}
    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    TextView label(String t,int size){TextView v=new TextView(this);v.setText(t);v.setTextColor(MainActivity.FG);v.setTextSize(size);v.setGravity(Gravity.RIGHT);return v;}
    Button button(String text,int color,Runnable r){Button b=new Button(this);b.setText(text);b.setAllCaps(false);b.setTextSize(13);b.setTextColor(MainActivity.FG);b.setBackground(MainActivity.bg(color,dp(9)));b.setMinHeight(0);b.setMinimumHeight(0);b.setPadding(dp(6),0,dp(6),0);b.setOnClickListener(v->{try{r.run();}catch(RuntimeException e){status.setText("خطا؛ وضعیت پاسخ را دستی بررسی کنید.");}});return b;}
    void add(LinearLayout l,Button b){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(42),1);lp.setMargins(dp(2),dp(3),dp(2),dp(3));l.addView(b,lp);}
    void text(TextView v,String s){if(!s.contentEquals(v.getText()))v.setText(s);}
    void makeOverlay(){
        overlay=new LinearLayout(this);overlay.setOrientation(1);overlay.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);overlay.setBackground(MainActivity.bg(0xf020253a,dp(15)));overlay.setPadding(dp(9),dp(6),dp(9),dp(6));
        TextView head=label("Comment Reply",15);overlay.addView(head);counter=label("",12);overlay.addView(counter);status=label("صفحه کامنت را باز کنید.",12);overlay.addView(status);preview=label("",12);preview.setMaxLines(5);overlay.addView(preview);
        controls=new LinearLayout(this);overlay.addView(controls);prepare=button("آماده‌سازی پاسخ",MainActivity.ACCENT,this::prepareOne);add(controls,prepare);diagnostic=button("عیب‌یابی",0xff353d58,this::diagnose);add(controls,diagnostic);
        recovery=new LinearLayout(this);overlay.addView(recovery);yes=button("ثبت شده",0xff197958,()->resolve(true));no=button("ثبت نشده",0xff8e354a,()->resolve(false));add(recovery,yes);add(recovery,no);finish=button("لایک را انجام دادم",0xff197958,this::finishLike);overlay.addView(finish,new LinearLayout.LayoutParams(-1,dp(40)));
        params=new WindowManager.LayoutParams(dp(276),-2,WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,PixelFormat.TRANSLUCENT);params.gravity=Gravity.TOP|Gravity.START;params.x=dp(12);params.y=dp(64);overlay.setVisibility(View.GONE);wm.addView(overlay,params);
        head.setOnTouchListener(new View.OnTouchListener(){float x,y;int ox,oy;boolean moved;public boolean onTouch(View v,MotionEvent e){switch(e.getActionMasked()){case MotionEvent.ACTION_DOWN:x=e.getRawX();y=e.getRawY();ox=params.x;oy=params.y;moved=false;return true;case MotionEvent.ACTION_MOVE:float dx=e.getRawX()-x,dy=e.getRawY()-y;if(Math.abs(dx)+Math.abs(dy)>dp(8))moved=true;if(moved){params.x=Math.max(0,Math.min(getResources().getDisplayMetrics().widthPixels-dp(276),ox+(int)dx));params.y=Math.max(0,Math.min(getResources().getDisplayMetrics().heightPixels-dp(100),oy+(int)dy));wm.updateViewLayout(overlay,params);}return true;case MotionEvent.ACTION_UP:if(!moved){minimized=!minimized;scheduleUpdate();}return true;}return false;}});
    }
    void visibility(View v,boolean show){int n=show?View.VISIBLE:View.GONE;if(v.getVisibility()!=n)v.setVisibility(n);}
    static String mentionUser(String s){if(s==null||!s.startsWith("@"))return "";String u=s.substring(1).trim();return Core.username(u)?u:"";}
    // Require a visible, unique, unliked row and a composer containing only its mention.
    Row selected(AccessibilityNodeInfo root,AccessibilityNodeInfo edit,ArrayList<Row> a){
        if(edit==null||edit.isShowingHintText())return null;
        String user=mentionUser(editText(edit));if(user.isEmpty()||!uniqueUser(a,user))return null;
        for(Row r:a)if(r.user.equalsIgnoreCase(user)&&r.valid&&!r.partial&&r.liked==1&&!r.redEvidence&&!r.deleted&&!r.ownEdit&&Core.matches(r.comment,store.keywords()))return r;
        return null;
    }
    void updatePanel(){
        AccessibilityNodeInfo root=getRootInActiveWindow();boolean show=sheetScreen(root);visibility(overlay,show);if(!show)return;
        JSONObject p=store.pending();String state=p.optString("state");boolean sending=state.equals("sending"),sent=state.equals("sent"),idle=state.isEmpty();
        visibility(counter,!minimized);visibility(status,!minimized);visibility(preview,!minimized);visibility(controls,!minimized&&idle);visibility(recovery,!minimized&&sending);visibility(finish,!minimized&&sent);
        if(minimized)return;
        text(counter,"پاسخ ثبت‌شده: "+store.used()+" | باقی‌مانده: "+store.remaining());
        if(sending){text(preview,"");if(confirmation.isEmpty())text(status,"پاسخ را دستی ارسال کنید؛ سپس نتیجه را تأیید کنید.");return;}
        if(sent){text(preview,"");text(status,"پس از بررسی پاسخ، قلب همان کامنت را دستی لایک کنید.");return;}
        if(!idle){prepare.setEnabled(false);text(status,"وضعیت ذخیره‌شده نامعتبر است؛ بررسی لازم است.");text(preview,"");return;}
        ArrayList<Row>a=rows(root);AccessibilityNodeInfo edit=editNode(root);Row r=selected(root,edit,a);Store.Msg m=nextRoundMessage();prepare.setEnabled(r!=null&&m!=null);
        if(r!=null&&m!=null){text(status,"پاسخ پیشنهادی را بررسی کنید؛ سپس آماده‌سازی را بزنید.");text(preview,m.text);return;}
        text(preview,"");int red=0,white=0,other=0;for(Row x:a){if(x.liked==2||x.redEvidence)red++;else if(x.liked==1&&!x.partial&&!x.deleted)white++;else other++;}
        if(m==null)text(status,"سهمیه پیام‌ها تمام شده است.");else text(status,"روی Reply کامنت موردنظر بزنید. اگر ردیف پنهان شد، کیبورد را ببندید.\nقلب سفید: "+white+" | قرمز: "+red+" | سایر: "+other);
    }
    void prepareOne(){
        if(store.pending().has("state"))return;
        AccessibilityNodeInfo root=getRootInActiveWindow();if(!sheetScreen(root))return;
        AccessibilityNodeInfo edit=editNode(root);ArrayList<Row> a=rows(root);Row r=selected(root,edit,a);Store.Msg m=nextRoundMessage();
        if(r==null||m==null){text(status,"مقصد یا سهمیه مشخص نیست؛ پیش‌نویس ساخته نشد.");return;}
        String mention=editText(edit);if(!mentionUser(mention).equalsIgnoreCase(r.user))return;
        // Persist before touching the composer; never retry a possibly completed action.
        store.setPending(r.key,m);confirmation="";Bundle args=new Bundle();args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,mention+" "+m.text);
        boolean ok=edit.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,args);
        store.log("آماده‌سازی با درخواست کاربر: "+ok+"؛ ارسال و لایک دستی.");
        if(!ok){text(status,"وارد کردن پیش‌نویس تأیید نشد؛ نتیجه را بررسی کنید.");}scheduleUpdate();
    }
    void resolve(boolean sent){
        if(!store.pending().optString("state").equals("sending"))return;
        String c=sent?"yes":"no";if(!confirmation.equals(c)){confirmation=c;text(status,sent?"اگر پاسخ واقعاً زیر همان کامنت ثبت شده دوباره «ثبت شده» بزنید.":"اگر پاسخ ارسال نشده و پیش‌نویس را پاک کرده‌اید دوباره «ثبت نشده» بزنید.");return;}
        confirmation="";if(sent){store.confirm();store.log("ثبت پاسخ با تأیید کاربر.");}else{store.clear();store.log("عدم ارسال با تأیید کاربر.");}scheduleUpdate();
    }
    void finishLike(){if(!store.pending().optString("state").equals("sent"))return;store.clear();store.log("پایان بررسی لایک توسط کاربر.");scheduleUpdate();}
    void diagnose(){AccessibilityNodeInfo root=getRootInActiveWindow();if(!sheetScreen(root))return;ArrayList<Row>a=rows(root);StringBuilder b=new StringBuilder("عیب‌یابی صفحه (بدون متن شخصی):\n");b.append("rows=").append(a.size()).append("\n");for(Row r:a)b.append("heart=").append(r.liked).append(" partial=").append(r.partial).append(" deleted=").append(r.deleted).append(" known=").append(!r.comment.isEmpty()).append("\n");store.log(b.toString());text(status,"گزارش ساختاری ذخیره شد.");}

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
    AccessibilityNodeInfo editNode(AccessibilityNodeInfo root){AccessibilityNodeInfo found=null;for(AccessibilityNodeInfo n:nodes(root))if(id(n,"layout_comment_thread_edittext_multiline")&&n.isEditable()&&n.isEnabled()){if(found!=null)return null;found=n;}return found;}
    static String editText(AccessibilityNodeInfo e){return e.isShowingHintText()?"":txt(e);}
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
    static String accountFromHint(String hint){
        java.util.regex.Matcher m=Pattern.compile("(?i)^Comment as @?([A-Za-z0-9._]{1,30})(?:…|\\.\\.\\.)?$").matcher(hint);
        if(!m.matches())return "";
        // Truncated account names cannot establish author identity.
        if(hint.endsWith("…")||hint.endsWith("..."))return "";
        return Core.username(m.group(1))?m.group(1):"";
    }

}
