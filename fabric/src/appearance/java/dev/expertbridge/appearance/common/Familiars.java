package dev.expertbridge.appearance.common;

import java.util.*;
import java.util.random.RandomGenerator;
import java.text.Normalizer;

/** Shared catalogue. Timings are milliseconds, measured from the authoritative start. */
public final class Familiars {
 public static final String GROUP="familiars";
 public static final String SHARD="familiar.void_shard",AWAKENING=SHARD+".secret_awakening";
 public static final long REST_MS=30*60_000L;
 public static final int SCENE_MS=20_000;
 public enum Motion { SWIM, WING, DRIFT, GROUND, PERCH }
 public enum Action {
  PET("Погладить","Показать, что ты рядом",2100), FEED("Угостить","Предложить воображаемое лакомство",2400),
  PLAY("Поиграть","Затеять короткую игру",3000), SLEEP("Спать","Свернуться и вздремнуть",12000),
  TRICK("Покажи трюк","Выполнить воздушную петлю",2500), BREATH("Звёздное дыхание","Выдохнуть звёздную пыль",2500),
  SCARE("Напугать","Разыграть маленький испуг",800), HOLD("На ручки","Прижаться к груди",12000),
  WIND("Завести","Ускорить ход механизма",3000), REWIND("Перемотать","Повторить полёт в обратную сторону",5000),
  SHOULDER("На плечо","Перебраться на плечо",12000);
  public final String title,hint;
  public final int duration;
  Action(String title,String hint,int duration){this.title=title;this.hint=hint;this.duration=duration;}
  public String id(){return name().toLowerCase(Locale.ROOT);}
 }
 public record Clip(String id,int duration){}
 public record Definition(Catalog.Cosmetic item,Motion motion,double width,double height,int intro,int outro,
                          List<Action> actions,List<Clip> character){
  public String id(){return item.id();}
  public String model(){return id().substring(9);}
  public Optional<Action> action(String name){return actions.stream().filter(a->a.id().equals(name)).findFirst();}
  public int duration(String key){
   if(key.equals("summon")||key.equals("respawn"))return intro;
   if(key.equals("recall")||key.equals("death"))return outro;
   for(var a:actions)if(a.id().equals(key))return a==Action.PLAY?(motion==Motion.GROUND?4000:motion==Motion.DRIFT?2500:3000):a.duration;
   for(var clip:character)if(clip.id().equals(key))return clip.duration();
   return switch(key){case "hurt"->800;case "attack"->1800;case "nap"->60000;case "idle"->0;default->1200;};
  }
 }
 public static List<Definition> ALL=List.of();
 public static boolean carried(String clip){return "hold".equals(clip)||"shoulder".equals(clip);}
 public static boolean motionReaction(String clip){return "jump".equals(clip)||"fall".equals(clip)||"sprint".equals(clip);}
 public static boolean keepDuringMovement(String clip){return !"sleep".equals(clip);}
 public static Definition get(String id){for(var d:ALL)if(d.id().equals(id))return d;return null;}
 public static String name(String raw){
  if(raw==null||raw.length()>36||!raw.matches("[\\p{L}\\p{Nd} _-]*"))throw new IllegalArgumentException("Только буквы, цифры, дефис и пробел");
  String s=Normalizer.normalize(raw.strip(),Normalizer.Form.NFC).replaceAll(" +"," ");
  if(s.length()>18||!s.isEmpty()&&!s.matches("[\\p{L}\\p{Nd}][\\p{L}\\p{Nd} _-]*"))throw new IllegalArgumentException("Имя до 18 знаков, начни с буквы или цифры");
  return s;
 }
 public static boolean awakening(String equipped,boolean allowed,long until,long now,RandomGenerator random){
  return SHARD.equals(equipped)&&allowed&&now>=until&&random.nextInt(10)==0;
 }
 public static int phase(long ms){return ms<0||ms>=SCENE_MS?0:ms<2000?1:ms<6000?2:ms<10000?3:ms<15000?4:5;}
 public static double owlTime(double t){return t<2?t:t<2.5?2:t<4.5?4.5-t:Math.max(0,t-4.5);}
 private Familiars(){}
}
