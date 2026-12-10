package com.commentreply.app;
import java.util.*;
public class CoreTest {
 static int checks=0;
 static void eq(Object a,Object b){checks++;if(!Objects.equals(a,b))throw new AssertionError("Expected "+b+" got "+a);}
 public static void main(String[] args){
  eq(Defaults.MESSAGES.length,23);eq(new HashSet<>(Arrays.asList(Defaults.MESSAGES)).size(),23);
  for(String k:Defaults.KEYWORDS.split("،"))eq(Core.matches(k,Defaults.KEYWORDS),true);
  eq(Core.matches(" قیمت؟ ",Defaults.KEYWORDS),true);eq(Core.matches("تي‌شرت",Defaults.KEYWORDS),true);eq(Core.matches("DTF",Defaults.KEYWORDS),true);eq(Core.matches("( پاک )",Defaults.KEYWORDS),true);eq(Core.matches("قیمت این لباس چنده؟",Defaults.KEYWORDS),false);eq(Core.matches("تکمیل",Defaults.KEYWORDS),false);eq(Core.matches("😍😍",Defaults.KEYWORDS),false);eq(Core.matches("",Defaults.KEYWORDS),false);eq(Core.matches("خرید چکی",Defaults.KEYWORDS),true);eq(Core.matches("كلاه",Defaults.KEYWORDS),true);
  int[] r=new int[23];boolean[] a=new boolean[23];Arrays.fill(r,12);Arrays.fill(a,true);int count=0;for(int i=0;i<276;i++){int j=Core.choose(r,a,0);eq(j,i/12);r[j]--;count++;}eq(count,276);eq(Core.choose(r,a,0),-1);eq(Core.choose(new int[]{3,2},new boolean[]{false,true},0),1);eq(Core.choose(new int[]{0},new boolean[]{true},0),-1);eq(Core.choose(new int[]{},new boolean[]{},0),-1);eq(Core.key("User"," قیمت "),Core.key("user","قیمت"));eq(Core.username("abc.1_"),true);eq(Core.username("Reply"),false);eq(Core.username("نام"),false);System.out.println("PASS: "+checks+" assertions");
 }
}
