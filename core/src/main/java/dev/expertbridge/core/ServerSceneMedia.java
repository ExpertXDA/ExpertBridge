package dev.expertbridge.core;
import dev.expertbridge.api.*;
import java.util.*;
import java.util.function.*;
/** Active consent, exact asset acknowledgement and current delivered timeline ownership are required. */
public final class ServerSceneMedia implements SceneMedia {
 public interface Authority{boolean owns(UUID viewer,ActionId owner,UUID actor,ActorControl.Reference reference);}
 private final Thread thread=Thread.currentThread();private final Predicate<UUID> active;private final BiConsumer<UUID,byte[]> send;private final LongSupplier clock;private final Consumer<RuntimeException> errors;private final Authority authority;private final Visuals resources;
 private final Map<UUID,Long> epochs=new HashMap<>(),sequences=new HashMap<>();private final Map<UUID,Map<UUID,Live>> viewers=new HashMap<>();
 private record Definition(String hash,byte[] bytes){}
 private static final class Transfer{final Definition definition;final long expires;int next;boolean ready;Transfer(Definition d,long now){definition=d;expires=now+30000;}}
 private record Failure(int attempts,long retryAt){}
 private final IdentityHashMap<List<Cue>,Definition> definitions=new IdentityHashMap<>();
 private final Map<UUID,LinkedHashMap<String,Transfer>> transfers=new HashMap<>();
 private final Map<UUID,LinkedHashMap<String,Failure>> failures=new HashMap<>();
 private int transferTurn;
 private static final class Live{ActionId owner;Program program;BooleanSupplier authorized;String timeline;long sequence,ack,expires;}
 public ServerSceneMedia(Predicate<UUID> active,BiConsumer<UUID,byte[]> send,LongSupplier clock,Consumer<RuntimeException> errors,Authority authority,Visuals resources){this.active=active;this.send=send;this.clock=clock;this.errors=errors;this.authority=authority;this.resources=resources;}
 private void check(){if(Thread.currentThread()!=thread)throw new IllegalStateException("SceneMedia owning thread");}private long next(UUID v){return sequences.merge(v,1L,Math::addExact);}private void emit(UUID v,SceneMediaWire.Message m){send.accept(v,Wire.encode(new Wire.SceneMediaData(SceneMediaWire.encode(m))));}
 public void negotiate(UUID v,long epoch,int version){check();if(!active.test(v)||version!=VERSION){disconnect(v);return;}Long old=epochs.get(v);if(old!=null&&old!=epoch)disconnect(v);epochs.put(v,epoch);}
 public boolean supported(UUID v){check();return active.test(v)&&epochs.containsKey(v);}
 private Definition definition(List<Cue> cues){var found=definitions.get(cues);if(found!=null)return found;byte[] bytes=SceneMediaTimeline.encode(cues);var d=new Definition(SceneMediaTimeline.hash(bytes),bytes);while(definitions.size()>=64||definitions.values().stream().mapToLong(x->x.bytes.length).sum()+bytes.length>SceneMediaTimeline.MAX_SESSION_BYTES)definitions.remove(definitions.keySet().iterator().next());definitions.put(cues,d);return d;}
 private boolean pinned(UUID v,String hash){return viewers.getOrDefault(v,Map.of()).values().stream().anyMatch(l->hash.equals(l.timeline));}
 @Override public boolean prepare(UUID v,List<Cue> cues){check();cues=SceneMedia.validate(cues);if(!supported(v))return false;if(SceneMedia.inline(cues))return true;var d=definition(cues);var bank=transfers.computeIfAbsent(v,k->new LinkedHashMap<>(16,.75f,true));var found=bank.get(d.hash);if(found!=null)return found.ready;
  var attempts=failures.computeIfAbsent(v,k->new LinkedHashMap<>());var prior=attempts.get(d.hash);if(prior!=null&&(prior.attempts>=3||clock.getAsLong()<prior.retryAt))return false;
  if(bank.values().stream().filter(t->!t.ready).count()>=2)return false;
  while(bank.size()>=SceneMediaTimeline.MAX_RESOURCES||bank.values().stream().mapToLong(t->t.definition.bytes.length).sum()+d.bytes.length>SceneMediaTimeline.MAX_SESSION_BYTES){String evict=bank.entrySet().stream().filter(e->e.getValue().ready&&!pinned(v,e.getKey())).map(Map.Entry::getKey).findFirst().orElse(null);if(evict==null)return false;bank.remove(evict);emit(v,new SceneMediaWire.Forget(epochs.get(v),evict));}
  bank.put(d.hash,new Transfer(d,clock.getAsLong()));return false;
 }
 public void prepared(UUID v,SceneMediaWire.Prepared p){check();if(!supported(v)||p.epoch()!=epochs.get(v))return;var bank=transfers.get(v);var t=bank==null?null:bank.get(p.hash());if(t==null)return;if(!p.success()){failed(v,p.hash());return;}if(t.ready)return;if(t.next*SceneMediaTimeline.CHUNK_BYTES>=t.definition.bytes.length&&clock.getAsLong()<t.expires){t.ready=true;failures.getOrDefault(v,new LinkedHashMap<>()).remove(p.hash());}}
 private void failed(UUID v,String hash){var bank=transfers.get(v);if(bank!=null)bank.remove(hash);var attempts=failures.computeIfAbsent(v,k->new LinkedHashMap<>());var old=attempts.get(hash);attempts.put(hash,new Failure(old==null?1:old.attempts+1,clock.getAsLong()+1000));while(attempts.size()>64)attempts.remove(attempts.keySet().iterator().next());if(epochs.containsKey(v))emit(v,new SceneMediaWire.Forget(epochs.get(v),hash));}
 private boolean admitted(UUID v,Live l){if(!supported(v)||!authority.owns(v,l.owner,l.program.actor(),l.program.reference()))return false;var r=l.program.resource();if(r!=null&&!resources.resourceReady(v,r.namespace(),r.hash()))return false;if(l.timeline!=null){var t=transfers.getOrDefault(v,new LinkedHashMap<>()).get(l.timeline);if(t==null||!t.ready)return false;}try{return l.authorized.getAsBoolean();}catch(RuntimeException e){errors.accept(e);return false;}}
 private boolean valid(UUID v,Live l){return clock.getAsLong()<l.expires&&admitted(v,l);}private static void lease(int n){if(n<50||n>30000)throw new IllegalArgumentException("Media lease50..30000");}
 private String timeline(Program p){return SceneMedia.inline(p.cues())?null:definition(p.cues()).hash;}
 public UUID start(UUID v,ActionId owner,Program program,int millis,BooleanSupplier authorized){check();lease(millis);var l=new Live();l.owner=Objects.requireNonNull(owner);l.program=Objects.requireNonNull(program);l.timeline=timeline(program);l.authorized=Objects.requireNonNull(authorized);if(!admitted(v,l))throw new IllegalStateException("Media needs consent, owned timeline and installed resources");var entries=viewers.computeIfAbsent(v,k->new LinkedHashMap<>());if(entries.size()>=16)throw new IllegalStateException("Media viewer budget");for(var s:entries.values())if(s.program.scene().equals(program.scene()))throw new IllegalStateException("Scene media already owned");UUID token=UUID.randomUUID();entries.put(token,l);publish(v,token,l,millis);return token;}
 private void publish(UUID v,UUID token,Live l,int millis){l.sequence=next(v);l.expires=clock.getAsLong()+millis;emit(v,l.timeline==null?new SceneMediaWire.Set(epochs.get(v),l.sequence,token,l.owner,l.program,millis):new SceneMediaWire.Use(epochs.get(v),l.sequence,token,l.owner,l.program,l.timeline,millis));}
 private Live get(UUID v,UUID token){return viewers.getOrDefault(v,Map.of()).get(token);}
 public boolean update(UUID v,UUID token,Program p,int millis){check();lease(millis);Objects.requireNonNull(p);Live l=get(v,token);if(l==null)return false;if(!valid(v,l)){stop(v,token);return false;}if(!l.program.scene().equals(p.scene())||!l.program.actor().equals(p.actor()))throw new IllegalArgumentException("Media scene identity changed");l.program=p;l.timeline=timeline(p);if(!admitted(v,l)){stop(v,token);return false;}publish(v,token,l,millis);return true;}
 public void acknowledge(UUID v,SceneMediaWire.Ready r){check();Live l=get(v,r.token());if(l!=null&&valid(v,l)&&r.epoch()==epochs.get(v)&&r.sequence()==l.sequence)l.ack=r.sequence();}
 public boolean ready(UUID v,UUID token){check();Live l=get(v,token);return l!=null&&valid(v,l)&&l.ack==l.sequence;}
 public void stop(UUID v,UUID token){check();var entries=viewers.get(v);if(entries==null||entries.remove(token)==null)return;if(entries.isEmpty())viewers.remove(v);Long epoch=epochs.get(v);if(epoch!=null)emit(v,new SceneMediaWire.Stop(epoch,next(v),token));}
 public void stopOwner(ActionId owner){check();for(var v:List.copyOf(viewers.entrySet()))for(var e:List.copyOf(v.getValue().entrySet()))if(e.getValue().owner.equals(owner))stop(v.getKey(),e.getKey());}
 public void disconnect(UUID v){check();for(UUID token:List.copyOf(viewers.getOrDefault(v,Map.of()).keySet()))stop(v,token);epochs.remove(v);sequences.remove(v);transfers.remove(v);failures.remove(v);if(transfers.isEmpty())definitions.clear();}
 public void tick(){check();for(var v:List.copyOf(viewers.entrySet()))for(var e:List.copyOf(v.getValue().entrySet()))if(!valid(v.getKey(),e.getValue()))stop(v.getKey(),e.getKey());int budget=16;
  var waiting=new ArrayList<>(transfers.entrySet());if(!waiting.isEmpty())Collections.rotate(waiting,-Math.floorMod(transferTurn++,waiting.size()));
  for(var v:waiting){if(!supported(v.getKey())){disconnect(v.getKey());continue;}int sent=0;for(var e:List.copyOf(v.getValue().entrySet())){var t=e.getValue();if(t.ready)continue;if(clock.getAsLong()>=t.expires){failed(v.getKey(),e.getKey());continue;}while(sent<2&&budget>0&&t.next*SceneMediaTimeline.CHUNK_BYTES<t.definition.bytes.length){int start=t.next*SceneMediaTimeline.CHUNK_BYTES;byte[] part=Arrays.copyOfRange(t.definition.bytes,start,Math.min(t.definition.bytes.length,start+SceneMediaTimeline.CHUNK_BYTES));int index=t.next++;emit(v.getKey(),new SceneMediaWire.Chunk(epochs.get(v.getKey()),e.getKey(),t.definition.bytes.length,index,part));sent++;budget--;}}}
 }
}
