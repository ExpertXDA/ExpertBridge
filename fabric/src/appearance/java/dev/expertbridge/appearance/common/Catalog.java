package dev.expertbridge.appearance.common;

import java.util.*;

public final class Catalog {
 public record Category(String id,String name,String icon) {
   public Category { validateId(id); Objects.requireNonNull(name); Objects.requireNonNull(icon); }
 }
 public record Cosmetic(String id,String category,String name,String description,String icon,String permission,int durationMs,int rgb,int definitionVersion,boolean enabled,boolean free) {
   public Cosmetic { validateId(id); validateId(category); Objects.requireNonNull(name); Objects.requireNonNull(description); Objects.requireNonNull(icon); Objects.requireNonNull(permission);
     if(durationMs<1||durationMs>((category.equals(Auras.GROUP)||category.equals(Trails.GROUP)||category.equals(Holograms.GROUP))?30000:10000)||definitionVersion<1)throw new IllegalArgumentException("definition"); }
 }
 private final Map<String,Category> categories=new LinkedHashMap<>();
 private final Map<String,Cosmetic> items=new LinkedHashMap<>();
 public void register(Category category){if(categories.putIfAbsent(category.id(),category)!=null)throw new IllegalArgumentException("duplicate category");}
 public void register(Cosmetic item){if(!categories.containsKey(item.category())||items.putIfAbsent(item.id(),item)!=null)throw new IllegalArgumentException("unknown category/duplicate cosmetic");}
 public List<Category> categories(){return List.copyOf(categories.values());}
 public List<Cosmetic> items(){return List.copyOf(items.values());}
 public List<Cosmetic> in(String id){return items.values().stream().filter(c->c.category().equals(id)).toList();}
 public Optional<Cosmetic> find(String id){return Optional.ofNullable(items.get(aliases.getOrDefault(id,id)));}
 public Optional<Category> category(String id){return Optional.ofNullable(categories.get(id));}
 private static Catalog current = new Catalog();
 private static String template = "", prefix = "";
 private final Map<String,String> aliases = new HashMap<>();
 public void alias(String id, String preset){
  validateId(id); validateId(preset);
  if(!items.containsKey(preset)||aliases.putIfAbsent(id,preset)!=null)throw new IllegalArgumentException("unknown preset or duplicate alias");
 }
 public static void activate(Catalog value,String screen,String actions) {
  current=value; template=screen; prefix=actions;
 }
 public static Catalog current(){return current;}
 public static Catalog defaults(){return current;}
 public static boolean matches(String id){return !template.isEmpty() && template.equals(id);}
 public static String action(String path){return prefix+":"+path;}
 public static boolean wheel(String id){return !prefix.isEmpty()&&action("emotions").equals(id);}
 private static void validateId(String s){if(s==null||!s.matches("[a-z0-9_.-]{1,64}"))throw new IllegalArgumentException("invalid id");}
}