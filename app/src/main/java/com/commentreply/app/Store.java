package com.commentreply.app;
import android.content.Context;
import android.content.SharedPreferences;
import org.json.*;
import java.util.*;

final class Store {
    final SharedPreferences p;
    static class Msg {String id,text; int limit,used; boolean active; Msg(String id,String text,int limit,int used,boolean active){this.id=id;this.text=text;this.limit=limit;this.used=used;this.active=active;}}
    Store(Context c){p=c.getSharedPreferences("local",Context.MODE_PRIVATE);if(!p.contains("messages")){ArrayList<Msg> a=new ArrayList<>();for(String s:Defaults.MESSAGES)a.add(new Msg(UUID.randomUUID().toString(),s,12,0,true));save(a);}}
    ArrayList<Msg> messages(){ArrayList<Msg>a=new ArrayList<>();try{JSONArray j=new JSONArray(p.getString("messages","[]"));for(int i=0;i<j.length();i++){JSONObject x=j.getJSONObject(i);a.add(new Msg(x.getString("id"),x.getString("text"),x.getInt("limit"),x.getInt("used"),x.getBoolean("active")));}}catch(JSONException e){throw new IllegalStateException("بانک پیام خراب است",e);}return a;}
    String encode(List<Msg>a){JSONArray j=new JSONArray();try{for(Msg m:a){JSONObject x=new JSONObject();x.put("id",m.id).put("text",m.text).put("limit",m.limit).put("used",m.used).put("active",m.active);j.put(x);}}catch(JSONException e){throw new IllegalStateException(e);}return j.toString();}
    void save(List<Msg>a){if(!p.edit().putString("messages",encode(a)).commit())throw new IllegalStateException("ذخیره ناموفق");}
    String keywords(){return p.getString("keywords",Defaults.KEYWORDS);}
    int remaining(){int n=0;for(Msg m:messages())if(m.active)n+=Math.max(0,m.limit-m.used);return n;}
    int used(){int n=0;for(Msg m:messages())n+=m.used;return n;}
    int total(){int n=0;for(Msg m:messages())if(m.active)n+=m.limit;return n;}
    Msg next(){ArrayList<Msg>a=messages();int[] r=new int[a.size()];boolean[] b=new boolean[a.size()];for(int i=0;i<a.size();i++){r[i]=a.get(i).limit-a.get(i).used;b[i]=a.get(i).active;}int n=Core.choose(r,b,0);return n<0?null:a.get(n);}
    JSONObject pending(){try{return new JSONObject(p.getString("pending","{}"));}catch(JSONException e){throw new IllegalStateException(e);}}
    void setPending(String key,Msg m){try{JSONObject j=new JSONObject();j.put("key",key).put("id",m.id).put("text",m.text).put("state","sending");if(!p.edit().putString("pending",j.toString()).commit())throw new IllegalStateException("ذخیره ناموفق");}catch(JSONException e){throw new IllegalStateException(e);}}
    void confirm(){JSONObject j=pending();if(!j.optString("state").equals("sending"))return;ArrayList<Msg>a=messages();boolean found=false;for(Msg m:a)if(m.id.equals(j.optString("id"))){m.used++;found=true;break;}if(!found)throw new IllegalStateException("پیام حذف شده است");try{j.put("state","sent");if(!p.edit().putString("messages",encode(a)).putString("pending",j.toString()).commit())throw new IllegalStateException("ذخیره ناموفق");}catch(JSONException e){throw new IllegalStateException(e);}}
    void clear(){if(!p.edit().remove("pending").commit())throw new IllegalStateException("ذخیره ناموفق");}
    void log(String s){String old=p.getString("log","");String line=java.time.LocalDateTime.now().withNano(0)+" | "+s+"\n";String n=line+old;if(n.length()>40000)n=n.substring(0,40000);p.edit().putString("log",n).apply();}
    boolean locked(){return pending().has("state") || CommentService.busy;}
}
