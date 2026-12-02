package dev.expertbridge.core;

import java.util.*;
import java.util.concurrent.*;

/** Same two workers and a hard shared queue bound. Preference never preempts running work.
 * Task metadata is immutable; selection never reads owner/session/world state. */
public final class OutboundWorkerScheduler extends ThreadPoolExecutor {
    private record Task(Runnable body, boolean critical, long enqueuedNanos) implements Runnable {
        public void run() { body.run(); }
    }
    public OutboundWorkerScheduler(int queueCapacity, int criticalWeight, long agingNanos, ThreadFactory factory) {
        this(queueCapacity, criticalWeight, agingNanos, factory, 0, true);
    }
    /** Explicit experimental reservation; legacy constructor keeps zero reserved slots. */
    public OutboundWorkerScheduler(int queueCapacity, int criticalWeight, long agingNanos, ThreadFactory factory, int reservedCritical) {
        this(queueCapacity, criticalWeight, agingNanos, factory, reservedCritical, false);
    }
    private OutboundWorkerScheduler(int queueCapacity, int criticalWeight, long agingNanos, ThreadFactory factory, int reservedCritical, boolean legacy) {
        super(2, 2, 30, TimeUnit.SECONDS, new WeightedQueue(queueCapacity, criticalWeight, agingNanos, reservedCritical, legacy),
                Objects.requireNonNull(factory), new AbortPolicy());
    }
    @Override public void execute(Runnable command) { execute(command, false); }
    public void execute(Runnable command, boolean critical) {
        super.execute(new Task(Objects.requireNonNull(command), critical, System.nanoTime()));
    }
    private static Runnable original(Runnable value) {
        return value instanceof Task task ? task.body : value;
    }
    /** Also accepts the exact wrapped task used by ThreadPoolExecutor's shutdown recheck. */
    @Override public boolean remove(Runnable command) {
        for (Runnable queued : getQueue()) {
            if (queued == command || Objects.equals(command, original(queued))) {
                if (super.remove(queued)) return true;
            }
        }
        return false;
    }
    @Override public void purge() {
        for (Runnable queued : getQueue()) {
            if (original(queued) instanceof Future<?> future && future.isCancelled()) super.remove(queued);
        }
        // Retain the executor termination check, including an empty queue during shutdown.
        super.purge();
    }
    @Override public List<Runnable> shutdownNow() {
        List<Runnable> pending = super.shutdownNow();
        List<Runnable> result = new ArrayList<>(pending.size());
        for (Runnable task : pending) result.add(original(task));
        return result;
    }
    // getQueue() is an internal diagnostic queue of metadata wrappers, not an original-task view.
    // This final executor exposes no beforeExecute/afterExecute subclass hooks. No hook transparency
    // or direct getQueue insertion/removal compatibility is promised; use execute/remove/purge.
    /** Queue uses one lock and one total cap, not separate independent capacities. */
    static final class WeightedQueue extends AbstractQueue<Runnable> implements BlockingQueue<Runnable> {
        private final ArrayDeque<Runnable> normal = new ArrayDeque<>(), critical = new ArrayDeque<>();
        private final int capacity, weight, reservedCritical;
        private final long agingNanos;
        private int criticalRun, normalRun;
        WeightedQueue(int capacity, int weight, long agingNanos) {
            this(capacity,weight,agingNanos,0,true);
        }
        WeightedQueue(int capacity,int weight,long agingNanos,int reserve,boolean legacy) {
            if ((!legacy && reserve < 1) || reserve < 0 || reserve >= capacity) throw new IllegalArgumentException("reserve bounds");
            this.reservedCritical=reserve;
            if (capacity < 1 || weight < 1 || weight > 64 || agingNanos < 1) throw new IllegalArgumentException("scheduler bounds");
            this.capacity=capacity;this.weight=weight;this.agingNanos=agingNanos;
        }
        private boolean preferred(Runnable value) { return value instanceof Task task && task.critical; }
        // Aging grants a normal turn, never an unlimited stream: when both classes wait,
        // at most one consecutive normal selection and at most weight critical selections.
        private boolean chooseNormal() {
            if(normal.isEmpty())return false;
            if(critical.isEmpty() || criticalRun>=weight)return true;
            Runnable first=normal.peek();
            return normalRun==0 && first instanceof Task task && System.nanoTime()-task.enqueuedNanos>=agingNanos;
        }
        @Override public synchronized int size(){return normal.size()+critical.size();}
        @Override public synchronized int remainingCapacity(){return capacity-size();}
        @Override public synchronized boolean offer(Runnable value){
            Objects.requireNonNull(value);if(size()==capacity || (!preferred(value) && size()>=capacity-reservedCritical))return false;
            (preferred(value)?critical:normal).addLast(value);notifyAll();return true;
        }
        @Override public synchronized Runnable peek(){return chooseNormal()?normal.peek():critical.isEmpty()?normal.peek():critical.peek();}
        @Override public synchronized Runnable poll(){
            if(size()==0)return null;boolean ordinary=chooseNormal();Runnable result;
            if(ordinary){result=normal.removeFirst();criticalRun=0;normalRun=1;}
            else{result=critical.removeFirst();normalRun=0;criticalRun=Math.min(weight,criticalRun+1);}
            notifyAll();return result;
        }
        @Override public synchronized void put(Runnable value)throws InterruptedException{
            Objects.requireNonNull(value);while(size()==capacity || (!preferred(value) && size()>=capacity-reservedCritical))wait();offer(value);
        }
        @Override public synchronized boolean offer(Runnable value,long timeout,TimeUnit unit)throws InterruptedException{
            Objects.requireNonNull(value);long remaining=unit.toNanos(timeout),start=System.nanoTime();
            while(size()==capacity || (!preferred(value) && size()>=capacity-reservedCritical)){if(remaining<=0)return false;TimeUnit.NANOSECONDS.timedWait(this,remaining);remaining=unit.toNanos(timeout)-(System.nanoTime()-start);}return offer(value);
        }
        @Override public synchronized Runnable take()throws InterruptedException{while(size()==0)wait();return poll();}
        @Override public synchronized Runnable poll(long timeout,TimeUnit unit)throws InterruptedException{
            long remaining=unit.toNanos(timeout),start=System.nanoTime();
            while(size()==0){if(remaining<=0)return null;TimeUnit.NANOSECONDS.timedWait(this,remaining);remaining=unit.toNanos(timeout)-(System.nanoTime()-start);}return poll();
        }
        @Override public synchronized boolean remove(Object value){boolean removed=normal.remove(value)||critical.remove(value);if(removed)notifyAll();return removed;}
        @Override public synchronized boolean contains(Object value){return normal.contains(value)||critical.contains(value);}
        @Override public synchronized void clear(){normal.clear();critical.clear();criticalRun=0;normalRun=0;notifyAll();}
        @Override public synchronized int drainTo(Collection<? super Runnable> target){return drainTo(target,Integer.MAX_VALUE);}
        @Override public synchronized int drainTo(Collection<? super Runnable> target,int maximum){
            Objects.requireNonNull(target);if(target==this)throw new IllegalArgumentException("self drain");int n=0;
            while(n<maximum&&size()>0){Runnable head=poll();target.add(head);n++;}return n;
        }
        @Override public synchronized Iterator<Runnable> iterator(){
            var copy=new ArrayList<Runnable>(normal);copy.addAll(critical);var iterator=copy.iterator();
            return new Iterator<>(){Runnable last;public boolean hasNext(){return iterator.hasNext();}public Runnable next(){return last=iterator.next();}public void remove(){if(last==null)throw new IllegalStateException();WeightedQueue.this.remove(last);last=null;}};
        }
    }
}
