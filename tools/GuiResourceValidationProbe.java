package dev.expertbridge.client;
import java.nio.file.*;
import java.util.*;
public final class GuiResourceValidationProbe {
 public static void main(String[] args)throws Exception {
  Path root=Path.of(args[0]);
  Map<String,byte[]> valid=new LinkedHashMap<>();
  for(String p:List.of("textures/gui/quick_wheel.png","font/caveat.ttf","font/misa_pencil.json"))
   valid.put("assets/lovsplayer/"+p,Files.readAllBytes(root.resolve(p)));
  var prepared=ClientResourcePacks.prepare("lovsplayer",valid);
  if(prepared.size()!=3)throw new AssertionError();
  int rejected=0;
  for(String path:List.of("assets/minecraft/textures/gui/quick_wheel.png","assets/lovsplayer/textures/../secret.png","assets/lovsplayer/shaders/test.json","assets/lovsplayer/pack.mcmeta","assets/lovsplayer/font/script.class")) {
   try { ClientResourcePacks.prepare("lovsplayer",Map.of(path,valid.values().iterator().next())); throw new AssertionError(path); }catch(IllegalArgumentException good){rejected++;}
  }
  for(String json:List.of("{\"providers\":[{\"type\":\"reference\",\"id\":\"other:remote\"}]}","{\"providers\":[{\"type\":\"ttf\",\"file\":\"lovsplayer:caveat.ttf\",\"oversample\":999}]}","{\"providers\":[{\"type\":\"bitmap\"}]}")) {
   var bad=new LinkedHashMap<>(valid);bad.put("assets/lovsplayer/font/misa_pencil.json",json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
   try {ClientResourcePacks.prepare("lovsplayer",bad);throw new AssertionError(json);}catch(IllegalArgumentException good){rejected++;}
  }
  var huge=valid.get("assets/lovsplayer/textures/gui/quick_wheel.png").clone();
  java.nio.ByteBuffer.wrap(huge).putInt(16,1000000);
  try {ClientResourcePacks.prepare("lovsplayer",Map.of("assets/lovsplayer/textures/a.png",huge));throw new AssertionError();}catch(IllegalArgumentException good){rejected++;}
  System.out.println("PASS original quick_wheel PNG + Caveat TTF + original font JSON; rejected "+rejected+" malformed/unsupported inputs");
 }
}
