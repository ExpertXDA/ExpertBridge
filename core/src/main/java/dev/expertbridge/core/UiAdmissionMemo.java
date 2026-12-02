package dev.expertbridge.core;
import dev.expertbridge.api.*;import java.lang.ref.*;import java.util.*;
/** Successful immutable-document metadata only. Weak identity keys; values never retain document/tree. */
final class UiAdmissionMemo {
 private static final int LIMIT=256;private static final ReferenceQueue<UiDocument> collected=new ReferenceQueue<>();
 private static final LinkedHashMap<Key,Entry> entries=new LinkedHashMap<>(16,.75f,true);
 private static final class Key extends WeakReference<UiDocument>{final int hash;Key(UiDocument d,ReferenceQueue<UiDocument> q){super(d,q);hash=System.identityHashCode(d);}@Override public int hashCode(){return hash;}@Override public boolean equals(Object other){if(this==other)return true;return other instanceof Key k&&get()!=null&&get()==k.get();}}
 private record Metadata(UiDocument.Surface surface,int minimumSchema,int nodes,int slots,Set<UiDocument.Kind> kinds){}
 private static final class Entry {final Metadata metadata;final Map<Integer,Integer> sizes=new HashMap<>();Entry(Metadata m){metadata=m;}}
 private static void cleanup(){for(int i=0;i<32;i++){var key=collected.poll();if(key==null)break;entries.remove(key);}while(entries.size()>LIMIT)entries.remove(entries.keySet().iterator().next());}
 private static Metadata metadata(UiDocument doc){Objects.requireNonNull(doc);synchronized(entries){cleanup();var hit=entries.get(new Key(doc,null));if(hit!=null)return hit.metadata;}
  // Same validation as ServerUis previously performed, outside the cache lock. Failures never populate cache.
  UiSupport.validate(doc);var nodes=doc.index().values();var kinds=EnumSet.noneOf(UiDocument.Kind.class);int slots=0;for(var node:nodes){kinds.add(node.kind());if(node.kind()==UiDocument.Kind.ITEM_SLOT||node.kind()==UiDocument.Kind.READ_ONLY_SLOT)slots++;}
  var result=new Metadata(doc.surface(),doc.minimumSchema(),nodes.size(),slots,Set.copyOf(kinds));
  synchronized(entries){cleanup();var key=new Key(doc,collected);var old=entries.get(key);if(old!=null)return old.metadata;entries.put(key,new Entry(result));cleanup();}return result;
 }
 static void validate(UiDocument doc){metadata(doc);}
 static boolean supports(UiCapabilities cap,UiDocument doc){var m=metadata(doc);return m.minimumSchema<=cap.schema()&&m.nodes<=(m.surface==UiDocument.Surface.HUD?cap.maximumHudNodes():cap.maximumWindowNodes())&&m.slots<=cap.maximumInventorySlots()&&cap.components().getOrDefault(m.surface,Set.of()).containsAll(m.kinds);}
 static int encodedSize(UiWire.Snapshot logical,int schema){UiDocument doc=logical.document();metadata(doc);synchronized(entries){cleanup();var hit=entries.get(new Key(doc,null));if(hit!=null){var size=hit.sizes.get(schema);if(size!=null)return size;}}
  // Snapshot constructor validated epoch/revision/context on every call. UUID values do not alter byte length.
  int result=UiWire.encodedSize(UiWire.atSchema(logical,schema));
  synchronized(entries){cleanup();var hit=entries.get(new Key(doc,null));if(hit!=null)hit.sizes.put(schema,result);}return result;
 }
}
