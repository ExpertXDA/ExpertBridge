package dev.expertbridge.appearance.common;

import java.util.*;
import static dev.expertbridge.appearance.common.EquipmentSkins.*;

/** No profile data goes to other players. This preview is local to one Bridge document. */
public record PresetView(Accessories.Gear gear,Outfit outfit,Familiars.Definition pet,
                         Auras.Def aura,Trails.Def trail,Type hand,boolean wings,int angle) {
 public static final String KEY="preset-scene.";
 public PresetView {
  if(angle<0||angle>=8||hand!=null&&(!hand.hand()||outfit.skin(hand)==null))throw new IllegalArgumentException("Параметры примерки");
  if(wings&&outfit.skin(Type.ELYTRA)==null)throw new IllegalArgumentException("Нет элитр");
 }
 public String key(){
  return KEY+Integer.toString(gear.packed(),36)+"."+Long.toString(outfit.bits(),36)+"."
    +(pet==null?0:Familiars.ALL.indexOf(pet)+1)+"."+(aura==null?0:Auras.ALL.indexOf(aura)+1)+"."+(trail==null?0:Trails.ALL.indexOf(trail)+1)+"."
    +(hand==null?0:hand.ordinal()+1)+"."+(wings?1:0)+"."+angle;
 }
 private static <T> T get(List<T> entries,String position){
  int i=Integer.parseInt(position);
  if(i<0||i>entries.size())throw new IllegalArgumentException("Неизвестный объект");
  return i==0?null:entries.get(i-1);
 }
 public static PresetView decode(String key){
  if(!key.startsWith(KEY)||key.length()>96)throw new IllegalArgumentException("Ключ примерки");
  String[] fields=key.substring(KEY.length()).split("[.]",-1);
  if(fields.length!=8||!fields[6].matches("[01]"))throw new IllegalArgumentException("Формат примерки");
  return new PresetView(Accessories.Gear.unpack(Integer.parseInt(fields[0],36),0),new Outfit(Long.parseLong(fields[1],36),0),
    get(Familiars.ALL,fields[2]),get(Auras.ALL,fields[3]),get(Trails.ALL,fields[4]),
    get(Arrays.asList(TYPES),fields[5]),fields[6].equals("1"),Integer.parseInt(fields[7]));
 }
}
