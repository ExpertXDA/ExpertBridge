package dev.expertbridge.core;

import dev.expertbridge.api.SceneMedia;
import java.util.*;

/** Session-only bounded cue resources. Only fully verified immutable definitions become visible. */
public final class SceneMediaTimelineCache {
 private record Definition(int bytes,List<SceneMedia.Cue> cues,SceneMediaCueIndex index){}
 private static final class Pending{final byte[] bytes;final long expires;int next;Pending(int size,long now){bytes=new byte[size];expires=now+30000;}}
 private final Map<String,Definition> ready=new HashMap<>();
 private final Map<String,Pending> pending=new HashMap<>();
 public void clear(){ready.clear();pending.clear();}
 public void forget(String hash){ready.remove(hash);pending.remove(hash);}
 public List<SceneMedia.Cue> get(String hash){var d=ready.get(hash);return d==null?null:d.cues();}
 public SceneMediaCueIndex index(String hash){var d=ready.get(hash);return d==null?null:d.index();}
 public Set<String> expire(long now){Set<String> expired=new HashSet<>();pending.entrySet().removeIf(e->{if(now<e.getValue().expires)return false;expired.add(e.getKey());return true;});return expired;}
 public int bytes(){return ready.values().stream().mapToInt(Definition::bytes).sum()+pending.values().stream().mapToInt(p->p.bytes.length).sum();}
 /** Null means incomplete, true means verified, false means rejected. Callers must check the connection epoch first. */
 public Boolean accept(SceneMediaWire.Chunk chunk,long now){
  String hash=chunk.hash();if(ready.containsKey(hash))return true;
  var p=pending.get(hash);
  if(p==null){if(chunk.index()!=0||pending.size()>=2||ready.size()+pending.size()>=SceneMediaTimeline.MAX_RESOURCES||bytes()+chunk.total()>SceneMediaTimeline.MAX_SESSION_BYTES)return false;p=new Pending(chunk.total(),now);pending.put(hash,p);}
  if(now>=p.expires||p.bytes.length!=chunk.total()||p.next!=chunk.index()){pending.remove(hash);return false;}
  byte[] fragment=chunk.bytes();System.arraycopy(fragment,0,p.bytes,p.next*SceneMediaTimeline.CHUNK_BYTES,fragment.length);p.next++;
  if(p.next*SceneMediaTimeline.CHUNK_BYTES<p.bytes.length)return null;
  pending.remove(hash);if(!SceneMediaTimeline.hash(p.bytes).equals(hash))return false;
  try{var cues=SceneMediaTimeline.decode(p.bytes);ready.put(hash,new Definition(p.bytes.length,cues,SceneMediaCueIndex.create(cues)));return true;}catch(IllegalArgumentException invalid){return false;}
 }
}
