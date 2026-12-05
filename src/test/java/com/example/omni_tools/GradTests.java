package com.example.omni_tools;
import java.util.*;
public class GradTests {
  static int bad=0;
  static void eq(String n,Object a,Object b){ if(!String.valueOf(a).equals(String.valueOf(b))){bad++;System.out.println("FAIL "+n+": "+a+" != "+b);} }
  public static void main(String[] x){
    eq("grad2", Grad.expand("&g{ff0000,0000ff}ab"), "\u00a7#ff0000a\u00a7#0000ffb");
    eq("hex", Grad.expand("&{ff8800}hi"), "\u00a7#ff8800hi");
    eq("fmt kept", Grad.expand("&g{ff0000,0000ff}&lab"), "\u00a7#ff0000\u00a7la\u00a7#0000ff\u00a7lb");
    eq("preset", Grad.valid("fire"), true); eq("badspec", Grad.valid("ff00"), false);
    eq("style ok", Grad.validStyle("&g{fire}&l"), true); eq("style bad", Grad.validStyle("hello"), false); eq("style bad2", Grad.validStyle("&g{zz}"), false);
    eq("plain json", Grad.plainComponents("&7","a&b"), "{\"text\":\"a&b\",\"color\":\"gray\"}");
    eq("strip", LegacyText.strip("&g{ff0000,0000ff}Hello"), "Hello");
    System.out.println(LegacyText.toJson("&g{fire}OK&r x"));
    System.out.println(LegacyText.legacyOnly("&g{ff0000,0000ff}ab").replace('\u00a7','S'));
    eq("block exact", EventLogic.blockMatches("diamond_ore","minecraft:diamond_ore[x=1]"), true);
    eq("block suffix", EventLogic.blockMatches("*_ore,ancient_debris","minecraft:deepslate_gold_ore"), true);
    eq("block no", EventLogic.blockMatches("*_ore","minecraft:stone"), false);
    eq("block prefix", EventLogic.blockMatches("log*","minecraft:log_x"), true);
    eq("block all", EventLogic.blockMatches("","minecraft:stone"), true);
    Map<UUID,Long> s=new LinkedHashMap<>(); Map<UUID,String> n=new HashMap<>();
    UUID a=UUID.randomUUID(),b=UUID.randomUUID(),c=UUID.randomUUID();
    s.put(a,5L);s.put(b,9L);s.put(c,0L); n.put(a,"A");n.put(b,"B");n.put(c,"C");
    List<EventLogic.Row> r=EventLogic.ranking(s,n,1);
    eq("rank size", r.size(), 2); eq("rank first", r.get(0).name, "B"); eq("place", EventLogic.place(r,a), 2); eq("noplace", EventLogic.place(r,c), 0);
    for(String[] t:EventLogic.TEMPLATES.values()){ eq("kind "+t[0], EventLogic.validKind(t[3]), true); eq("grad name "+t[0], Grad.validStyle(t[1].substring(0,t[1].indexOf('}')+1)), true);}
    System.out.println(bad==0?"ALL OK":"FAILED "+bad);
  }
}
