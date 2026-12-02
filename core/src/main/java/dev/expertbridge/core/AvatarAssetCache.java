package dev.expertbridge.core;
import java.util.*;
import java.util.function.*;
/** Bounded LRU storage. Admission is transactional and never evicts a live reference. */
public final class AvatarAssetCache<T> {
 private record Entry<T>(T value,int bytes){}
 private final int maxEntries,maxBytes;private int bytes;
 private final LinkedHashMap<String,Entry<T>> entries=new LinkedHashMap<>(16,.75f,true);
 public AvatarAssetCache(int maxEntries,int maxBytes){if(maxEntries<1||maxBytes<1)throw new IllegalArgumentException("Asset budget");this.maxEntries=maxEntries;this.maxBytes=maxBytes;}
 public T get(String key){var e=entries.get(key);return e==null?null:e.value;}
 public boolean containsKey(String key){return entries.containsKey(key);}
 public int size(){return entries.size();}public int bytes(){return bytes;}
 public Set<String> keys(){return Set.copyOf(entries.keySet());}
 public T remove(String key){var removed=entries.remove(key);if(removed==null)return null;bytes-=removed.bytes;return removed.value;}
 public void clear(){entries.clear();bytes=0;}
 public boolean put(String key,T value,int size,Predicate<String> pinned,Consumer<String> evicted){
  Objects.requireNonNull(key);Objects.requireNonNull(value);if(size<1||size>maxBytes)return false;
  if(entries.containsKey(key)){entries.get(key);return true;}
  int remainingCount=entries.size(),remainingBytes=bytes;List<String> remove=new ArrayList<>();
  for(var e:entries.entrySet()){if(remainingCount<maxEntries&&remainingBytes+size<=maxBytes)break;if(pinned.test(e.getKey()))continue;remove.add(e.getKey());remainingCount--;remainingBytes-=e.getValue().bytes;}
  if(remainingCount>=maxEntries||remainingBytes+size>maxBytes)return false;
  for(String old:remove){bytes-=entries.remove(old).bytes;evicted.accept(old);}
  entries.put(key,new Entry<>(value,size));bytes+=size;return true;
 }
}
