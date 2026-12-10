package com.commentreply.app;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

final class Core {
    static String normalize(String s) {
        if (s == null) return "";
        return Normalizer.normalize(s, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
            .replace('ي','ی').replace('ى','ی').replace('ك','ک')
            .replaceAll("[\\p{M}\\u0640\\u200d\\u200e\\u200f\\u202a-\\u202e\\u2066-\\u2069]", "")
            .replace('\u200c',' ').replaceAll("[^\\p{L}\\p{N}]+", " ").trim().replaceAll(" +", " ");
    }
    static boolean matches(String text, String keywords) {
        String n = normalize(text); if(n.isEmpty()) return false;
        for (String word : keywords.split("[,،\\n;؛]+")) {
            String w = normalize(word);
            if(!w.isEmpty() && n.equals(w)) return true;
        }
        return false;
    }
    static int choose(int[] remaining, boolean[] active, int start) {
        if (remaining.length != active.length) throw new IllegalArgumentException();
        if (remaining.length == 0) return -1;
        for(int i=0;i<remaining.length;i++) {int j=Math.floorMod(start+i,remaining.length); if(active[j] && remaining[j]>0) return j;}
        return -1;
    }
    static String key(String user, String comment) {return user.trim().toLowerCase(Locale.ROOT)+"\u001f"+comment.trim();}
    static boolean username(String s) {return s!=null && Pattern.matches("[A-Za-z0-9._]{1,30}",s) && !s.equalsIgnoreCase("reply") && !s.equalsIgnoreCase("like") && !s.equalsIgnoreCase("unlike");}
}
