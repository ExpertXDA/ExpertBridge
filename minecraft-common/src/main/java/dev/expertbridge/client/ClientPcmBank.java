package dev.expertbridge.client;
import dev.expertbridge.api.SceneMedia;
import dev.expertbridge.core.PcmAudio;
import java.util.*;
/** Immutable bounded media assets installed atomically with the resource-bundle acknowledgement. */
public final class ClientPcmBank {
 private record Bank(String hash,Map<String,PcmAudio> clips){}
 private static final Map<String,Bank> banks=new HashMap<>();
 private ClientPcmBank(){}
 static Map<String,PcmAudio> prepare(String namespace,Map<String,byte[]> entries){if(entries.isEmpty())return Map.of();if(!namespace.matches("[a-z0-9_][a-z0-9_.-]{0,63}")||Set.of("minecraft","realms","expertbridge").contains(namespace))throw new IllegalArgumentException("PCM namespace");if(entries.size()>32)throw new IllegalArgumentException("PCM entry budget");Map<String,PcmAudio> clips=new HashMap<>();long total=0;for(var e:entries.entrySet()){String name=e.getKey();if(!name.startsWith("media/")||!name.endsWith(".pcm"))throw new IllegalArgumentException("PCM path");name=name.substring(6,name.length()-4);if(!name.matches("[a-z0-9_./-]{1,192}")||name.contains("..")||name.startsWith("/")||name.contains("//"))throw new IllegalArgumentException("PCM path");var pcm=PcmAudio.decode(e.getValue());total+=pcm.bytes();if(total>16*1024*1024)throw new IllegalArgumentException("PCM budget");clips.put(name,pcm);}return Map.copyOf(clips);}
 static void install(String namespace,String hash,Map<String,PcmAudio> clips){if(clips.isEmpty()){banks.remove(namespace);return;}long total=clips.values().stream().mapToLong(PcmAudio::bytes).sum();for(var e:banks.entrySet())if(!e.getKey().equals(namespace))total+=e.getValue().clips.values().stream().mapToLong(PcmAudio::bytes).sum();if(total>32*1024*1024||!banks.containsKey(namespace)&&banks.size()>=8)throw new IllegalArgumentException("Session PCM budget");banks.put(namespace,new Bank(hash,clips));}
 public static PcmAudio get(SceneMedia.Resource resource,String name){if(resource==null)return null;Bank b=banks.get(resource.namespace());return b!=null&&b.hash.equals(resource.hash())?b.clips.get(name):null;}
 public static boolean ready(SceneMedia.Resource resource){return resource==null||banks.containsKey(resource.namespace())&&banks.get(resource.namespace()).hash.equals(resource.hash());}
 static boolean complete(SceneMedia.Resource resource,Collection<String> paths){if(paths.isEmpty())return true;if(resource==null)return false;Bank b=banks.get(resource.namespace());return b!=null&&b.hash.equals(resource.hash())&&paths.size()<=b.clips.size()&&b.clips.keySet().containsAll(paths);}
 static void release(String namespace,String hash){var bank=banks.get(namespace);if(bank!=null&&bank.hash().equals(hash))banks.remove(namespace);}
 static void clear(){banks.clear();}
}
