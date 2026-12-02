package dev.expertbridge.core;
import java.util.*;import java.util.concurrent.*;import java.util.concurrent.atomic.AtomicInteger;import java.util.function.ToIntFunction;
/** One shared owner-thread admission/retention budget. Prepared output is not delivered/ACKed state.
 * Tasks are internal pure immutable-snapshot codecs, never platform API callbacks. Executor is shared/bounded externally. */
final class OutboundPreparation implements AutoCloseable {
 enum State {PENDING,READY,FAILED,CANCELLED,RELEASED}
 private final Thread owner=Thread.currentThread();private final Executor executor;private final int maxJobs,maxPeerJobs;private final long maxBytes;
 private final Set<Ticket<?>> jobs=Collections.newSetFromMap(new IdentityHashMap<>());private final Map<UUID,Integer> peers=new HashMap<>();private final Map<Integer,List<SharedInput>> backingReferences=new HashMap<>();private long bytes;private boolean closed,needsReap;private final boolean reserveLanes;private final int[] laneJobs=new int[2];private final long[] laneBytes=new long[2];private final Map<UUID,int[]> peerLanes=new HashMap<>();
 OutboundPreparation(Executor executor,int maxJobs,int maxPeerJobs,long maxBytes){this(executor,maxJobs,maxPeerJobs,maxBytes,false);}
 OutboundPreparation(Executor executor,int maxJobs,int maxPeerJobs,long maxBytes,boolean reserveLanes){this.reserveLanes=reserveLanes;this.executor=Objects.requireNonNull(executor);if(maxJobs<1||maxPeerJobs<1||maxPeerJobs>maxJobs||maxBytes<1||(reserveLanes&&(maxJobs<2||maxPeerJobs<2||maxBytes<2)))throw new IllegalArgumentException("Preparation limits");this.maxJobs=maxJobs;this.maxPeerJobs=maxPeerJobs;this.maxBytes=maxBytes;}
 private void owner(){if(Thread.currentThread()!=owner)throw new IllegalStateException("Outbound owner thread");}
 <T> Ticket<T> submit(UUID viewer,long inputBytes,int maxOutputBytes,Callable<T> prepare,ToIntFunction<T> outputBytes){
  if(inputBytes<0)throw new IllegalArgumentException("Input bytes");return admit(viewer,inputBytes,null,maxOutputBytes,prepare,outputBytes);
 }
 <T> Ticket<T> submitSharedBytes(UUID viewer,byte[] immutableBacking,int maxOutputBytes,java.util.function.Function<byte[],T> prepare,ToIntFunction<T> outputBytes){
  Objects.requireNonNull(immutableBacking);Objects.requireNonNull(prepare);return admit(viewer,0,immutableBacking,maxOutputBytes,()->prepare.apply(immutableBacking),outputBytes);
 }
 private <T> Ticket<T> admit(UUID viewer,long inputBytes,byte[] backing,int maxOutputBytes,Callable<T> prepare,ToIntFunction<T> outputBytes){
  owner();reap();Objects.requireNonNull(viewer);Objects.requireNonNull(prepare);Objects.requireNonNull(outputBytes);if(maxOutputBytes<1)throw new IllegalArgumentException("Preparation byte bounds");SharedInput shared=findBacking(backing);long charge=Math.addExact(inputBytes,maxOutputBytes),extra=backing!=null&&shared==null?backing.length:0;
  int lane=backing==null?0:1;int[] peerLane=peerLanes.get(viewer);if(reserveLanes&&(laneJobs[lane]>=Math.max(1,maxJobs/2)||(peerLane!=null&&peerLane[lane]>=Math.max(1,maxPeerJobs/2))||charge+extra>maxBytes/2-laneBytes[lane]))return null;
  if(closed||jobs.size()>=maxJobs||peers.getOrDefault(viewer,0)>=maxPeerJobs||Math.addExact(charge,extra)>maxBytes-bytes)return null;
  if(backing!=null&&shared==null){shared=new SharedInput(backing);backingReferences.computeIfAbsent(shared.identity,k->new ArrayList<>()).add(shared);}if(shared!=null)shared.references++;
  Ticket<T> ticket=new Ticket<>(viewer,charge,lane,shared,maxOutputBytes,prepare,outputBytes);jobs.add(ticket);peers.merge(viewer,1,Integer::sum);bytes+=charge+extra;laneJobs[lane]++;laneBytes[lane]+=charge+extra;peerLanes.computeIfAbsent(viewer,k->new int[2])[lane]++;
  try{executor.execute(()->work(ticket));}catch(RuntimeException rejected){cancel(ticket);return null;}
  return ticket;
 }
 private <T> void work(Ticket<T> t){
  if(!t.phase.compareAndSet(0,1))return;
  try{
   if(Thread.currentThread()==owner)throw new IllegalStateException("Outbound preparation executed on owner");
   if(t.cancelled)return;T output=Objects.requireNonNull(t.prepare.call(),"Preparation output");int size=t.outputBytes.applyAsInt(output);if(size<0||size>t.maximumOutput)throw new IllegalArgumentException("Prepared output exceeds reserved bytes");t.output=output;
  }catch(Throwable failure){t.failure=failure;}finally{t.prepare=null;t.outputBytes=null;if(t.cancelled){t.output=null;t.failure=null;}t.phase.set(2);}
 }
 State state(Ticket<?> t){owner();if(!jobs.contains(t))return State.RELEASED;if(t.cancelled)return State.CANCELLED;if(t.phase.get()!=2)return State.PENDING;return t.failure==null?State.READY:State.FAILED;}
 <T> T peek(Ticket<T> t){owner();State state=state(t);if(state==State.FAILED)throw new IllegalStateException("Outbound preparation failed",t.failure);return state==State.READY?t.output:null;}
 void release(Ticket<?> t){owner();if(!jobs.contains(t))return;if(t.phase.get()!=2)throw new IllegalStateException("Cannot release running preparation");remove(t);}
 void cancel(Ticket<?> t){owner();if(!jobs.contains(t))return;t.cancelled=true;t.output=null;t.failure=null;if(t.phase.compareAndSet(0,2)){t.prepare=null;t.outputBytes=null;}if(t.phase.get()==2)remove(t);else needsReap=true;}
 void cancelViewer(UUID viewer){owner();for(var t:List.copyOf(jobs))if(t.viewer.equals(viewer))cancel(t);}
 void reap(){owner();if(!needsReap)return;needsReap=false;for(var t:List.copyOf(jobs))if(t.cancelled){if(t.phase.get()==2)remove(t);else needsReap=true;}}
 private SharedInput findBacking(byte[] backing){if(backing==null)return null;var bucket=backingReferences.get(System.identityHashCode(backing));if(bucket!=null)for(var input:bucket)if(input.reference.get()==backing)return input;return null;}
 // Metadata is weak: only queued/running codec closures retain the immutable input.
 // Accounting remains conservative through READY/cancellation until owner release/reap.
 private static final class SharedInput {final java.lang.ref.WeakReference<byte[]> reference;final int identity,length;int references;SharedInput(byte[] bytes){reference=new java.lang.ref.WeakReference<>(bytes);identity=System.identityHashCode(bytes);length=bytes.length;}}
 private void remove(Ticket<?> t){if(jobs.remove(t)){bytes-=t.charge;laneBytes[t.lane]-=t.charge;laneJobs[t.lane]--;int[] counts=peerLanes.get(t.viewer);counts[t.lane]--;if(counts[0]+counts[1]==0)peerLanes.remove(t.viewer);if(t.backing!=null){SharedInput input=t.backing;if(--input.references==0){var bucket=backingReferences.get(input.identity);bucket.remove(input);if(bucket.isEmpty())backingReferences.remove(input.identity);bytes-=input.length;laneBytes[t.lane]-=input.length;}t.backing=null;}peers.compute(t.viewer,(id,n)->n==null||n==1?null:n-1);t.output=null;t.failure=null;t.prepare=null;t.outputBytes=null;}}
 int jobs(){owner();return jobs.size();}long retainedBytes(){owner();return bytes;}
 public void close(){owner();closed=true;for(var t:List.copyOf(jobs))cancel(t);}
 static final class Ticket<T> {final UUID viewer;final long charge;final int maximumOutput,lane;SharedInput backing;final AtomicInteger phase=new AtomicInteger();volatile Callable<T> prepare;volatile ToIntFunction<T> outputBytes;volatile T output;volatile Throwable failure;volatile boolean cancelled;Ticket(UUID viewer,long charge,int lane,SharedInput backing,int maximumOutput,Callable<T> prepare,ToIntFunction<T> outputBytes){this.viewer=viewer;this.charge=charge;this.lane=lane;this.backing=backing;this.maximumOutput=maximumOutput;this.prepare=prepare;this.outputBytes=outputBytes;}}
}
