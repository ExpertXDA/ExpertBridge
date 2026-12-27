package dev.expertbridge.appearance.common;

import java.util.*;
import java.util.function.Predicate;
import static java.util.Locale.ROOT;

public final class EquipmentSkins {
 public static final String GROUP="skins";
 public enum Type {
  SWORD("Меч"),AXE("Топор"),PICKAXE("Кирка"),SHOVEL("Лопата"),HOE("Мотыга"),BOW("Лук"),CROSSBOW("Арбалет"),SHIELD("Щит"),TRIDENT("Трезубец"),MACE("Булава"),FISHING_ROD("Удочка"),SHEARS("Ножницы"),HELMET("Шлем"),CHESTPLATE("Нагрудник"),LEGGINGS("Поножи"),BOOTS("Ботинки"),ELYTRA("Элитры");
  public final String label,key;
  Type(String title){label=title;key=name().toLowerCase(ROOT);}
  public boolean hand(){return ordinal()<12;}
  public boolean armor(){return !hand()&&this!=ELYTRA;}
  public List<String> modes(){
   if(armor())return List.of("Обзор","Надеть","Снять","Комплект","Сочетание","Смешанный");
   if(this==ELYTRA)return List.of("Обзор","Планирование","Пикирование","Сочетание");
   return List.of("Обзор","Осмотр",switch(this){case BOW->"Натяжение";case CROSSBOW->"Зарядка";case SHIELD->"Блок";case PICKAXE,SHOVEL,HOE->"Добыча";case FISHING_ROD->"Заброс";case TRIDENT->"Бросок";default->"Взмах";},"Достать","Убрать","Сочетание");
  }
 }
 public enum Theme {
  VOID_LEGACY, ABSOLUTE_CUTENESS, SERAPH_SHARDS, STAR_FORGE, IMPOSSIBLE_GEOMETRY;
  public final String key=name().toLowerCase(ROOT);
  public String inspect,wave;
  public int duration;
  public List<String> partners;
  Theme(){clear();}
  public void clear(){inspect=wave="";duration=1;partners=List.of();}
  public void configure(String inspect,String wave,int duration,List<String> partners){
   this.inspect=inspect;this.wave=wave;this.duration=duration;this.partners=List.copyOf(partners);
  }
  public String id(){return "skin."+key;}
  public String id(Type type){return id()+"."+type.key;}
  public String permission(Type type){return "";}
  public String title(Type type){return NAMES.get(ordinal()).get(type.ordinal());}
  public int code(int dye){
   if(dye<0||dye>2||this!=ABSOLUTE_CUTENESS&&dye!=0)throw new IllegalArgumentException("Окраска");
   return dye==0?ordinal()+1:5+dye;
  }
 }
 public static final List<String> DYES=List.of("Клубника","Небо","Лаванда");
 public static final List<String> FLAGS=List.of("Свои","Чужие","Броня","Оружие","Элитры","Осмотр","Комплекты","Сочетания","Шлейфы","Звуки","Боевой режим");
 public static List<List<String>> NAMES=List.of();
 public static Theme theme(String id){for(var t:Theme.values())if(t.id().equals(id))return t;return null;}
 public static Theme from(int code){return code==0?null:code>5?Theme.ABSOLUTE_CUTENESS:THEMES[code-1];}
 public static final Type[] TYPES=Type.values();
 private static final Theme[] THEMES=Theme.values();
 public enum Material {
  WOOD("Дерево",0x965d32),STONE("Камень",0x888589),COPPER("Медь",0xda794e),IRON("Железо",0xd8dfe0),GOLD("Золото",0xffcc32),DIAMOND("Алмаз",0x48e4d5),NETHERITE("Незерит",0x554956),LEATHER("Кожа",0x9e5d3c),CHAIN("Кольчуга",0xbab9c9),TURTLE("Панцирь",0x51ba6f),FIXED("Исходный",0xa9b7d2);
  public final String title;public final int rgb;
  Material(String title,int rgb){this.title=title;this.rgb=rgb;}
  public boolean valid(Type t){
   if(t.ordinal()<5)return ordinal()<=6;
   if(t.armor())return ordinal()>=2&&ordinal()<=8||this==TURTLE&&t==Type.HELMET;
   return this==FIXED;
  }
  public Material next(Type t){Material m=this;do{m=values()[(m.ordinal()+1)%values().length];}while(!m.valid(t));return m;}
 }
 public record Base(Type type,Material material){}
 private static final Map<String,Base> ITEMS=new HashMap<>();
 static{
  for(var t:TYPES)for(var m:Material.values())if(m.valid(t)){
   String prefix=switch(m){case WOOD->"wooden_";case GOLD->"golden_";case CHAIN->"chainmail_";case FIXED->"";default->m.name().toLowerCase(ROOT)+"_";};
   ITEMS.put(prefix+t.key,new Base(t,m));
  }
 }
 public static Base resolve(String id){return ITEMS.get(id);}
 public record Outfit(long bits,long revision){
  public static final Outfit EMPTY=new Outfit(0,0);
  public Outfit{if(bits>>>51!=0||revision<0)throw new IllegalArgumentException("Профиль обликов");}
  public int code(Type type){return (int)(bits>>>(type.ordinal()*3))&7;}
  public Theme skin(Type t){return from(code(t));}
  public int dye(Type t){return Math.max(0,code(t)-5);}
  public Outfit set(Type type,Theme theme,int dye){
   int index=type.ordinal()*3;
   return new Outfit((bits&~(7L<<index))|((long)(theme==null?0:theme.code(dye))<<index),revision);
  }
  public Outfit apply(Theme theme,int dye,Predicate<Type> scope,Predicate<Type> allowed){
   Outfit next=this;
   for(var t:TYPES)if(scope.test(t)){
    if(theme!=null&&!allowed.test(t))throw new IllegalArgumentException("Нет доступа · "+t.label);
    next=next.set(t,theme,dye);
   }
   return bits==next.bits?this:new Outfit(next.bits,Math.incrementExact(revision));
  }
  public Theme fullArmor(){
   Theme theme=skin(Type.HELMET);
   return theme==skin(Type.CHESTPLATE)&&theme==skin(Type.LEGGINGS)&&theme==skin(Type.BOOTS)?theme:null;
  }
  public long preview(Type type,Material mat,int mode){return bits|((long)type.ordinal()<<51)|((long)mat.ordinal()<<56)|((long)mode<<60);}
  public static Outfit preview(long seed){return new Outfit(seed&((1L<<51)-1),0);}
 }
 public record Look(Preferences.Quality quality,int intensity,int flags){
  public static final Look DEFAULT=new Look(Preferences.Quality.HIGH,85,1023);
  public Look{if(quality==null||intensity<0||intensity>100||(flags&~2047)!=0)throw new IllegalArgumentException("Настройки обликов");}
  public boolean on(int i){return (flags&(1<<i))!=0;}
 }
}
