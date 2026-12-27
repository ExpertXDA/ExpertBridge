package dev.expertbridge.appearance.common;

import java.util.*;

public final class Accessories {
 public static final String GROUP="accessories";
 public enum Slot {
  HEAD("Голова"),BACK("Спина"),TAIL("Хвост"),FACE("Лицо"),EXPRESSION("Эмоции");
  public final String title;
  Slot(String title){this.title=title;}
 }
 public enum Mood {
  JOY("Радость",0xf5a9ce),ANGER("Раздражение",0xf07178),EMBARRASSMENT("Смущение",0xf6b4c7),
  FEAR("Испуг",0x9cd8ff),CONFUSION("Недоумение",0xbba6f0),AWKWARDNESS("Неловкость",0x8ed7f5),
  EXCITEMENT("Восторг",0xf8d77c),TIREDNESS("Усталость",0xb6bce1),SADNESS("Грусть",0x83b9ff),
  DISPLEASURE("Недовольство",0xd1b5ed),PANIC("Паника",0xf6c8a2),CURIOSITY("Любопытство",0xa9dccb);
  public final String title;
  public final int rgb;
  Mood(String title,int rgb){this.title=title;this.rgb=rgb;}
 }
 public enum Kind {
  ANGEL("shattered_angel",Slot.BACK,1), FOX("fox_features",Slot.HEAD,6), ARMS("void_arms",Slot.BACK,8),
  BOW("giant_bow",Slot.BACK,16), ICON("emotional_indicator",Slot.EXPRESSION,32);
  public final int mask;
  public final Slot slot;
  private final String id;
  public int enter,exit,special,waitSeconds;
  public String scene;
  public List<String> dyes,rare,partners,modes;
  private List<Integer> rareMs;
  Kind(String key,Slot slot,int mask){id="accessory."+key;this.slot=slot;this.mask=mask;clear();}
  public void clear(){
   enter=exit=1;special=waitSeconds=0;scene="";
   dyes=rare=partners=List.of();modes=List.of("");rareMs=List.of();
  }
  public void configure(int enter,int exit,int special,int wait,String scene,List<String> dyes,
                        List<String> rare,List<Integer> lengths,List<String> partners,List<String> modes){
   this.enter=enter;this.exit=exit;this.special=special;waitSeconds=wait;this.scene=scene;
   this.dyes=List.copyOf(dyes);this.rare=List.copyOf(rare);rareMs=List.copyOf(lengths);
   this.partners=List.copyOf(partners);this.modes=List.copyOf(modes);
  }
  public String id(){return id;}
  public int duration(int code){
   if(code==0)return 0;
   if(code==1&&special>0)return special;
   if(code>=2&&code<2+rareMs.size())return rareMs.get(code-2);
   throw new IllegalArgumentException("Сцена недоступна");
  }
  public int component(Slot target){return target==slot?(mask==6?2:mask):mask==6&&target==Slot.TAIL?4:0;}
 }
 public static Kind get(String id){for(var k:Kind.values())if(k.id().equals(id))return k;return null;}
 public record Gear(int bits,int fox,int bow,long revision){
  public static final Gear EMPTY=new Gear(0,0,0,0);
  public Gear{
   if((bits&~63)!=0||fox<0||fox>=3||bow<0||bow>=5||revision<0)throw new IllegalArgumentException("Параметры аксессуаров");
   for(var s:Slot.values())occupied(bits,s);
  }
  static Kind occupied(int bits,Slot slot){
   Kind found=null;
   for(var k:Kind.values())if((bits&k.component(slot))!=0){
    if(found!=null)throw new IllegalArgumentException("Слот занят");found=k;
   }
   return found;
  }
  public Kind at(Slot s){return occupied(bits,s);}
  public boolean has(Kind k){return (bits&k.mask)!=0;}
  public int dye(Kind k){return k==Kind.FOX?fox:k==Kind.BOW?bow:0;}
  public Kind conflict(Kind k){var old=at(k.slot);return old==k?null:old;}
  public Gear set(Kind k,int components,int dye,boolean replace){
   if((components&~k.mask)!=0||dye<0||dye>=Math.max(1,k.dyes.size()))throw new IllegalArgumentException("Недоступная окраска или компонент");
   var old=conflict(k);
   int next=bits&~k.mask;
   if(components!=0&&old!=null){
    if(!replace)throw new IllegalArgumentException("Занято · "+Catalog.current().find(old.id()).map(Catalog.Cosmetic::name).orElse(old.id()));
    next&=~old.mask;
   }
   return new Gear(next|components,k==Kind.FOX?dye:fox,k==Kind.BOW?dye:bow,revision+1);
  }
  public Gear off(Kind k){return has(k)?set(k,0,dye(k),false):this;}
  public int packed(){return bits|(fox<<6)|(bow<<8);}
  public static Gear unpack(int payload,long rev){
   if((payload&~2047)!=0)throw new IllegalArgumentException();
   return new Gear(payload&63,payload>>6&3,payload>>8&7,rev);
  }
 }
 public static final List<String> FLAGS=List.of("Свои","Чужие","Редкие сцены","Особые сцены","Сочетания","Звуки","Автоэмоции","Чужие авто","Чужие вручную","Перегрузка");
 public record Look(Preferences.Quality quality,int range,int intensity,int flags){
  public static final Look DEFAULT=new Look(Preferences.Quality.HIGH,48,90,1023);
  public Look{if(range<8||range>96||intensity<0||intensity>100||(flags&~1023)!=0)throw new IllegalArgumentException("Настройки аксессуаров");}
  public boolean on(int i){return (flags&(1<<i))!=0;}
 }
}
