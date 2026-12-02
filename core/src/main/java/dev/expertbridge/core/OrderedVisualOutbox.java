package dev.expertbridge.core;
import java.util.*;import java.util.concurrent.Executor;import java.util.concurrent.atomic.AtomicInteger;import java.util.function.LongSupplier;
/** HELD ordered protected lane. Every supplied callback is a reentrant boundary. Admission is not dispatch. */
public final class OrderedVisualOutbox implements AutoCloseable {
 public record Key(UUID player,long epoch,VisualSessionCrypto crypto){public Key{Objects.requireNonNull(player);Objects.requireNonNull(crypto);}}
 public interface Completion {void dispatched(long ownerMillis);void failed(String reason);}
 public interface Port {boolean current(Key key);void send(Key key,byte[] wire);void retire(Key key,String reason);}
 private final Thread owner=Thread.currentThread();private final Executor workers;private final Port port;private final LongSupplier clock;
 private final int maxJobs,maxLaneJobs,maxBatch,reservedCriticalJobs,reservedCriticalLaneJobs;private int normalJobs;private long normalBytes;private final long maxBytes,ttlMillis;
 private final LinkedHashMap<Key,Lane> lanes=new LinkedHashMap<>();private int jobs;private long bytes,mutation,callbackFailures;private boolean closed,pumping,reaping;
 private static final class Job {byte[] plain,wire;VisualBatchPayload visualBatch;final Completion completion;final long charge,expires;final boolean critical;boolean notified,released,sendStarted;Job(byte[] p,Completion c,long charge,long expires,boolean critical){plain=p;completion=c;this.charge=charge;this.expires=expires;this.critical=critical;}}
 private static final class Batch {final List<Job> jobs;final AtomicInteger phase=new AtomicInteger();volatile boolean done,cancelled;volatile Throwable error;Batch(List<Job> jobs){this.jobs=List.copyOf(jobs);}}
 private static final class Lane {final Key key;final ArrayDeque<Job> queued=new ArrayDeque<>();Batch batch;int next;boolean retired,settling;Lane(Key k){key=k;}}
 private record Current(boolean value,boolean changed,boolean failed){}
 private record Time(long value,boolean changed,boolean failed){}
 public OrderedVisualOutbox(Executor workers,Port port,LongSupplier clock,int maxJobs,int maxLaneJobs,long maxBytes,int maxBatch,long ttlMillis){this(workers,port,clock,maxJobs,maxLaneJobs,maxBytes,maxBatch,ttlMillis,0,0);}
 public OrderedVisualOutbox(Executor workers,Port port,LongSupplier clock,int maxJobs,int maxLaneJobs,long maxBytes,int maxBatch,long ttlMillis,int reservedCriticalJobs,int reservedCriticalLaneJobs){
  this.workers=Objects.requireNonNull(workers);this.port=Objects.requireNonNull(port);this.clock=Objects.requireNonNull(clock);
  if(maxJobs<1||maxLaneJobs<1||maxLaneJobs>maxJobs||maxBatch<1||maxBatch>maxLaneJobs||maxBytes<1||ttlMillis<1)throw new IllegalArgumentException("bounds");
  if(reservedCriticalJobs<0||reservedCriticalJobs>=maxJobs||reservedCriticalLaneJobs<0||reservedCriticalLaneJobs>=maxLaneJobs||9L*Wire.MAX_BYTES*reservedCriticalJobs>=maxBytes)throw new IllegalArgumentException("critical reserves");this.reservedCriticalJobs=reservedCriticalJobs;this.reservedCriticalLaneJobs=reservedCriticalLaneJobs;
  this.maxJobs=maxJobs;this.maxLaneJobs=maxLaneJobs;this.maxBytes=maxBytes;this.maxBatch=maxBatch;this.ttlMillis=ttlMillis;
 }
 private void owner(){if(Thread.currentThread()!=owner)throw new IllegalStateException("owner thread");}
 private Current current(Key k){long before=mutation;try{return new Current(port.current(k),before!=mutation,false);}catch(Throwable e){callbackFailures++;return new Current(false,before!=mutation,true);}}
 private Time time(){long before=mutation;try{return new Time(clock.getAsLong(),before!=mutation,false);}catch(Throwable e){callbackFailures++;return new Time(0,before!=mutation,true);}}
 private boolean live(Lane l){return !closed&&!l.retired&&lanes.get(l.key)==l;}
 private boolean head(Lane l,Batch b,Job j){return live(l)&&l.batch==b&&b.done&&b.error==null&&l.next<b.jobs.size()&&b.jobs.get(l.next)==j&&!j.released&&!j.notified;}
 /** False means no admission/callback/seal. Nested callbacks may independently admit their own job. */
 public boolean offer(Key key,byte[] plaintext,Completion completion){return offer(key,plaintext,completion,false);}
 public boolean offer(Key key,byte[] plaintext,Completion completion,boolean critical){
  Objects.requireNonNull(plaintext);return offerPayload(key,plaintext,null,plaintext.length,completion,critical);
 }
 boolean offerVisualBatch(Key key,VisualBatchPayload batch,Completion completion,boolean critical){Objects.requireNonNull(batch);return offerPayload(key,null,batch,batch.encodedBytes(),completion,critical);}
 private boolean offerPayload(Key key,byte[] plaintext,VisualBatchPayload batch,int payloadBytes,Completion completion,boolean critical){
  owner();Objects.requireNonNull(key);Objects.requireNonNull(completion);
  if(payloadBytes>Wire.MAX_BYTES-64)throw new IllegalArgumentException("plaintext bound");if(closed)return false;
  Current first=current(key);if(first.failed||first.changed||!first.value||closed)return false;
  Time now=time();if(now.failed||now.changed||closed)return false;
  // Clock may alter external session state without calling this object; observe identity again afterward.
  Current last=current(key);if(last.failed||last.changed||!last.value||closed)return false;
  // No supplied callbacks below this point: acquire fresh lane/caps only now.
  Lane l=lanes.get(key);if(l!=null&&l.retired)return false;if(l==null&&lanes.size()>=maxJobs)return false;
  int count=l==null?0:l.queued.size()+(l.batch==null?0:l.batch.jobs.size()-l.next);long charge=payloadBytes+8L*Wire.MAX_BYTES;
  if(jobs>=maxJobs||count>=maxLaneJobs||charge>maxBytes-bytes)return false;
  if(!critical){int normalLane=0;if(l!=null){for(Job j:l.queued)if(!j.critical)normalLane++;if(l.batch!=null)for(int i=l.next;i<l.batch.jobs.size();i++)if(!l.batch.jobs.get(i).critical)normalLane++;}if(normalJobs>=maxJobs-reservedCriticalJobs||normalLane>=maxLaneJobs-reservedCriticalLaneJobs||charge>maxBytes-9L*Wire.MAX_BYTES*reservedCriticalJobs-normalBytes)return false;}
  long expires=Math.addExact(now.value,ttlMillis);byte[] snapshot=plaintext==null?null:plaintext.clone();
  if(l==null){l=new Lane(key);lanes.put(key,l);}Job admitted=new Job(snapshot,completion,charge,expires,critical);admitted.visualBatch=batch;l.queued.add(admitted);jobs++;bytes+=charge;if(!critical){normalJobs++;normalBytes+=charge;}mutation++;return true;
 }
 private void release(Job j){if(j.released)return;j.released=true;j.plain=null;j.visualBatch=null;j.wire=null;jobs--;bytes-=j.charge;if(!j.critical){normalJobs--;normalBytes-=j.charge;}mutation++;}
 private void fail(Job j,String why){if(j.notified)return;j.notified=true;try{j.completion.failed(why);}catch(Throwable ignored){callbackFailures++;}}
 private void retire(Lane l,String why){
  if(l.retired)return;l.retired=true;l.settling=true;mutation++;
  try{
  // Mark before callbacks; nested offer cannot reuse this key and nested invalidation cannot repeat retirement.
  try{port.retire(l.key,why);}catch(Throwable ignored){callbackFailures++;}
  while(!l.queued.isEmpty()){Job j=l.queued.remove();fail(j,why);release(j);}
  if(l.batch!=null){l.batch.cancelled=true;if(l.batch.phase.compareAndSet(0,2))l.batch.done=true;for(int n=l.next;n<l.batch.jobs.size();n++)fail(l.batch.jobs.get(n),why);}
  }finally{l.settling=false;}
 }
 public void invalidate(Key key,String reason){owner();Lane l=lanes.get(key);if(l!=null)retire(l,reason);reap();}
 private void reap(){
  if(reaping)return;reaping=true;try{
  // Supplied current() can reenter/mutate the map. Never invoke it from a live iterator.
  for(Lane l:List.copyOf(lanes.values())){
   if(lanes.get(l.key)!=l||l.settling)continue;
   if(l.retired&&l.batch!=null&&l.batch.done){for(Job j:l.batch.jobs)release(j);l.batch=null;mutation++;}
   if(l.batch!=null||!l.queued.isEmpty())continue;
   if(!l.retired){lanes.remove(l.key,l);mutation++;continue;}
   Current c=current(l.key);
   if(!c.failed&&!c.changed&&!c.value&&lanes.get(l.key)==l&&l.retired&&l.batch==null&&l.queued.isEmpty()){lanes.remove(l.key,l);mutation++;}
  }
  }finally{reaping=false;}
 }
 private void start(Lane l){
  if(!live(l)||l.batch!=null||l.queued.isEmpty())return;List<Job> list=new ArrayList<>();while(list.size()<maxBatch&&!l.queued.isEmpty())list.add(l.queued.remove());
  Batch b=new Batch(list);l.batch=b;l.next=0;mutation++;
  // Inherit only a snapshot of this lane's critical demand. The existing head batch
  // remains indivisible and no second batch can run for this crypto session.
  boolean preferred=b.jobs.stream().anyMatch(j->j.critical)||l.queued.stream().anyMatch(j->j.critical);
  try{executeBatch(()->{if(!b.phase.compareAndSet(0,1))return;try{
   if(Thread.currentThread()==owner)throw new IllegalStateException("inline worker prohibited");
   for(Job j:b.jobs){if(b.cancelled)break;j.wire=Wire.encode(new Wire.VisualEncrypted(l.key.epoch(),l.key.crypto().seal(j.visualBatch==null?j.plain:j.visualBatch.encode())));}
  }catch(Throwable e){b.error=e;}finally{b.phase.set(2);b.done=true;}},preferred);}catch(java.util.concurrent.RejectedExecutionException rejected){
   // CAS revokes even an executor that queued then threw: its later runnable cannot seal.
   if(b.phase.compareAndSet(0,2)){
    b.done=true;
    if(live(l)&&l.batch==b&&!b.cancelled){
     l.batch=null;l.next=0;
     for(int i=b.jobs.size()-1;i>=0;i--)l.queued.addFirst(b.jobs.get(i));
    }else retire(l,"rejected preparation no longer current");
   }else retire(l,"executor rejection after possible execution");
  }catch(Throwable e){retire(l,"executor rejected or uncertain");}
 }
 private void executeBatch(Runnable task,boolean preferred){
  if(workers instanceof OutboundWorkerScheduler scheduler)scheduler.execute(task,preferred);
  else workers.execute(task); // Compatibility executors retain their exact rejection/CAS semantics.
 }
 /** Compatibility entry: frame-only budget, unchanged dispatch limits. */
 public void pump(int maxDispatch){pumpInternal(maxDispatch,Long.MAX_VALUE,null);}
 /** Protected owner dispatch only. Cooperative elapsed limit cannot preempt one external call.
  * Wire.encode enforces MAX_BYTES for the complete encrypted outer frame; smaller caps could starve legal frames. */
 public void pump(int maxDispatch,long maxWireBytes,long maxNanos){pump(maxDispatch,maxWireBytes,maxNanos,System::nanoTime);}
 void pump(int maxDispatch,long maxWireBytes,long maxNanos,LongSupplier nanos){
  owner();if(maxWireBytes<Wire.MAX_BYTES||maxNanos<1)throw new IllegalArgumentException("byte/time budget");
  pumpInternal(maxDispatch,maxWireBytes,new Elapsed(maxNanos,Objects.requireNonNull(nanos)));
 }
 private final class Elapsed {
  final long limit;final LongSupplier source;long start;boolean initialized,stopped;
  Elapsed(long limit,LongSupplier source){this.limit=limit;this.source=source;}
  boolean exhausted(){
   if(stopped)return true;long version=mutation;long now;
   try{now=source.getAsLong();}catch(Throwable failure){callbackFailures++;return stopped=true;}
   if(version!=mutation||closed)return stopped=true;
   if(!initialized){start=now;initialized=true;return false;}
   // Signed subtraction supports nanoTime wrap; negative elapsed is invalid/backwards or >= 2^63.
   long elapsed=now-start;return stopped=elapsed<0||elapsed>=limit;
  }
 }
 private boolean exhausted(Elapsed elapsed){return elapsed!=null&&elapsed.exhausted();}
 /** One lane at a time: bounded pumps must not spend every tick scanning before dispatch.
  * Ready heads use the dispatch continuation checks below; non-ready/retired lanes rotate. */
 private void rotate(Lane l){if(lanes.get(l.key)==l){lanes.remove(l.key);lanes.put(l.key,l);mutation++;}}
 private boolean prepareBoundedLane(Lane l,Elapsed elapsed){
  if(lanes.get(l.key)!=l||l.settling)return false;
  if(l.retired){
   if(l.batch!=null&&l.batch.done){for(Job j:l.batch.jobs)release(j);l.batch=null;mutation++;}
   if(l.batch==null&&l.queued.isEmpty()){
    Current c=current(l.key);
    if(!c.failed&&!c.changed&&!c.value&&lanes.get(l.key)==l&&l.retired&&l.batch==null&&l.queued.isEmpty()){lanes.remove(l.key,l);mutation++;}
   }
   rotate(l);return false;
  }
  if(!live(l))return false;
  if(l.batch!=null&&l.batch.done&&l.batch.error!=null){retire(l,"seal/encode failure");rotate(l);return false;}
  if(l.batch!=null&&l.batch.done&&l.next<l.batch.jobs.size())return true;
  // Pending work also needs TTL/identity validation, but never delays unrelated ready peers forever.
  Time now=time();if(!live(l)||now.changed){rotate(l);return false;}
  if(now.failed){retire(l,"clock failure");rotate(l);return false;}
  if(exhausted(elapsed))return false;
  Current c=current(l.key);if(!live(l)||c.changed){rotate(l);return false;}
  if(c.failed||!c.value){retire(l,"stale identity before preparation");rotate(l);return false;}
  Job first=l.batch!=null&&l.next<l.batch.jobs.size()?l.batch.jobs.get(l.next):l.queued.peek();
  if(first!=null&&now.value>=first.expires){retire(l,"expired before preparation");rotate(l);return false;}
  // The completed lane inspection owns the turn even when the callback consumed its last nanosecond.
  if(!exhausted(elapsed))start(l);
  rotate(l);return false;
 }
 private void pumpInternal(int maxDispatch,long maxWireBytes,Elapsed elapsed){
  owner();if(maxDispatch<1)throw new IllegalArgumentException("dispatch budget");if(pumping)throw new IllegalStateException("reentrant pump");pumping=true;
  try{
   if(closed){reap();return;}
   if(exhausted(elapsed))return;if(elapsed==null){reap();for(Lane l:List.copyOf(lanes.values())){
    if(exhausted(elapsed))return;
    if(!live(l))continue;Current c=current(l.key);if(exhausted(elapsed))return;if(!live(l)||c.changed)continue;if(c.failed||!c.value){retire(l,"stale identity or identity callback failure");continue;}
    Time now=time();if(exhausted(elapsed))return;if(!live(l)||now.changed)continue;if(now.failed){retire(l,"clock failure");continue;}
    Job j=l.batch!=null&&l.next<l.batch.jobs.size()?l.batch.jobs.get(l.next):l.queued.peek();if(j!=null&&now.value>=j.expires){retire(l,"expired");continue;}
    if(l.batch!=null&&l.batch.done&&l.batch.error!=null)retire(l,"seal/encode failure");
   }
   }
   int sent=0;long attemptedBytes=0;boolean progress=true;
   while(sent<maxDispatch&&progress&&!closed){progress=false;
    for(Lane l:List.copyOf(lanes.values())){
     if(sent>=maxDispatch||closed)break;if(exhausted(elapsed))return;
     if(elapsed!=null&&!prepareBoundedLane(l,elapsed))continue;
     if(exhausted(elapsed))return;Batch b=l.batch;if(!live(l)||b==null||!b.done||b.error!=null||l.next>=b.jobs.size())continue;Job j=b.jobs.get(l.next);
     if(!head(l,b,j))continue;
     Time before=time();if(!head(l,b,j)||before.changed)continue;if(before.failed||before.value>=j.expires){retire(l,"expired or clock failure before dispatch");continue;}
     Current c=current(l.key);if(!head(l,b,j)||c.changed)continue;if(c.failed||!c.value){retire(l,"stale identity before dispatch");continue;}
     // Last continuation fence; no supplied callback between this check and actual send.
     if(j.sendStarted||j.wire==null){retire(l,"missing or previously attempted ciphertext");continue;}
     if(exhausted(elapsed)||!head(l,b,j))return;
     if(elapsed!=null){
      // Test-injected monotonic source is also external: it may replace session state without mutation.
      Current finalIdentity=current(l.key);
      if(!head(l,b,j)||finalIdentity.changed)continue;
      if(finalIdentity.failed||!finalIdentity.value){retire(l,"stale identity after elapsed clock");continue;}
     }
     // Stop, do not skip an oversized remainder: the next lane retains first turn next pump.
     if(j.wire.length>maxWireBytes-attemptedBytes)return;
     attemptedBytes+=j.wire.length;j.sendStarted=true;sent++;
     try{
      port.send(l.key,j.wire);
      if(!head(l,b,j))continue;
      Current after=current(l.key);if(!head(l,b,j))continue;if(after.failed||after.changed||!after.value){retire(l,"identity uncertain after send");continue;}
      Time dispatched=time();if(!head(l,b,j))continue;if(dispatched.failed||dispatched.changed){retire(l,"commit clock uncertain after send");continue;}
      Current commitIdentity=current(l.key);if(!head(l,b,j))continue;if(commitIdentity.failed||commitIdentity.changed||!commitIdentity.value){retire(l,"identity uncertain after commit clock");continue;}
      // Exactly one attempt, flagged before user commit. Reentrant close/invalidate may settle the rest.
      j.notified=true;j.completion.dispatched(dispatched.value);progress=true;
      if(l.batch==b&&l.next<b.jobs.size()&&b.jobs.get(l.next)==j)l.next++;release(j);
      if(live(l)){lanes.remove(l.key,l);lanes.put(l.key,l);mutation++;if(l.next==b.jobs.size()){l.batch=null;l.next=0;mutation++;}}
     }catch(Throwable e){retire(l,"uncertain send or commit failure");}
    }
   }
   if(elapsed!=null)return;
   if(exhausted(elapsed))return;reap();if(!closed)for(Lane l:List.copyOf(lanes.values())){if(exhausted(elapsed))return;start(l);}
  }finally{pumping=false;}
 }
 /** Owner post-producer phase: starts worker preparation, never dispatches ciphertext or commits success. */
 public void startPending(){
  owner();if(pumping)throw new IllegalStateException("reentrant outbound phase");pumping=true;
  try{reap();if(!closed)for(Lane l:List.copyOf(lanes.values())){
   if(!live(l)||l.batch!=null||l.queued.isEmpty())continue;
   Time now=time();if(!live(l)||now.changed)continue;if(now.failed){retire(l,"clock failure before preparation");continue;}
   Current c=current(l.key);if(!live(l)||c.changed)continue;if(c.failed||!c.value){retire(l,"stale identity before preparation");continue;}
   Job first=l.queued.peek();if(first==null)continue;if(now.value>=first.expires){retire(l,"expired before preparation");continue;}
   start(l);
  }}finally{pumping=false;}
 }
 public int retainedJobs(){owner();return jobs;}public long retainedBytes(){owner();return bytes;}public long callbackFailures(){owner();return callbackFailures;}
 public void close(){owner();if(!closed){closed=true;mutation++;}for(Lane l:List.copyOf(lanes.values()))retire(l,"shutdown");reap();}
}
