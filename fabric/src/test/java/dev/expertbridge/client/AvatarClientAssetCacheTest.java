package dev.expertbridge.client;
import dev.expertbridge.api.*;import dev.expertbridge.core.*;
import java.util.*;import java.lang.reflect.*;
import org.junit.jupiter.api.Test;import static org.junit.jupiter.api.Assertions.*;
class AvatarClientAssetCacheTest {
 @Test void actualAssetReceiverAccepts130ProfilesAndKeepsOpenPreview()throws Exception{
  var cacheField=ClientAvatars.class.getDeclaredField("assets");cacheField.setAccessible(true);var cache=(AvatarAssetCache<?>)cacheField.get(null);cache.clear();
  Method receive=ClientAvatars.class.getDeclaredMethod("asset",AvatarWire.Asset.class);receive.setAccessible(true);
  UUID session=UUID.randomUUID();String first=null,last=null;List<String> pinned=new ArrayList<>();
  var bindingsField=ClientAvatars.class.getDeclaredField("bindings");bindingsField.setAccessible(true);@SuppressWarnings("unchecked") Map<UUID,Object> bindings=(Map<UUID,Object>)bindingsField.get(null);bindings.clear();
  var liveClass=Class.forName("dev.expertbridge.client.ClientAvatars$Live");var ctor=liveClass.getDeclaredConstructor(Avatars.Binding.class,long.class);ctor.setAccessible(true);
  try{for(int i=0;i<130;i++){var v=new Avatars.Vertex(0,0,0,0,0,0,0,1,-1);var profile=new Avatars.Profile("source."+i,Avatars.Mode.ATTACHMENT,Set.of(),List.of(new Avatars.Pass("mesh",Avatars.Anchor.ROOT,List.of(v,v,v,v))));byte[] data=AvatarProfiles.encode(profile);last=AvatarProfiles.hash(data);receive.invoke(null,new AvatarWire.Asset(1,last,data.length,0,data));assertNotNull(ClientAvatars.profile(last));if(i==1||i==2){pinned.add(last);UUID token=UUID.randomUUID();bindings.put(token,ctor.newInstance(new Avatars.Binding(token,UUID.randomUUID(),last,1,null),Long.MAX_VALUE));}if(i==0){first=last;assertTrue(ClientAvatars.pinPreview(session,"editor",first));}}
   assertEquals(128,cache.size());assertNotNull(ClientAvatars.profile(first));assertNotNull(ClientAvatars.profile(last));for(String hash:pinned)assertNotNull(ClientAvatars.profile(hash));ClientAvatars.unpinPreview(session,"editor");
   assertTrue(ClientAvatars.pinPreview(session,"editor",last));assertNotNull(ClientAvatars.profile(last));
   for(int i=130;i<261;i++){var v=new Avatars.Vertex(0,0,0,0,0,0,0,1,-1);var profile=new Avatars.Profile("source."+i,Avatars.Mode.ATTACHMENT,Set.of(),List.of(new Avatars.Pass("mesh",Avatars.Anchor.ROOT,List.of(v,v,v,v))));byte[] data=AvatarProfiles.encode(profile);String hash=AvatarProfiles.hash(data);receive.invoke(null,new AvatarWire.Asset(1,hash,data.length,0,data));}
   assertNull(ClientAvatars.profile(first));assertNotNull(ClientAvatars.profile(last));for(String hash:pinned)assertNotNull(ClientAvatars.profile(hash));ClientAvatars.unpinPreview(session,"editor");
   ClientAvatars.reset();assertEquals(0,cache.size());assertNull(ClientAvatars.profile(last));
  }finally{ClientAvatars.unpinPreview(session,"editor");cache.clear();bindings.clear();}
 }
}
