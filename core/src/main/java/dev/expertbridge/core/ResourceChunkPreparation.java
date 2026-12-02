package dev.expertbridge.core;
import java.nio.ByteBuffer;import java.util.*;import java.util.concurrent.Executor;
/** Resource adapter over the shared UI/resource admission budget. Workers only read private immutable archive bytes. */
final class ResourceChunkPreparation implements AutoCloseable {
 private final Thread owner=Thread.currentThread();private final OutboundPreparation preparation;private final Set<Ticket> tickets=Collections.newSetFromMap(new IdentityHashMap<>());private boolean closed;
 ResourceChunkPreparation(OutboundPreparation preparation){this.preparation=Objects.requireNonNull(preparation);}
 ResourceChunkPreparation(Executor executor,int jobs,int peerJobs,long bytes){this(new OutboundPreparation(executor,jobs,peerJobs,bytes));}
 private void owner(){if(Thread.currentThread()!=owner)throw new IllegalStateException("Resource preparation owner");}
 Ticket submit(UUID viewer,long epoch,Object transfer,String namespace,String hash,byte[] bytes,int index){
  owner();reap();Objects.requireNonNull(viewer);Objects.requireNonNull(transfer);Objects.requireNonNull(bytes);if(closed||epoch<1||bytes.length<1||bytes.length>8*1024*1024||index<0||index>=(bytes.length+16383)/16384)return null;
  var job=preparation.submitSharedBytes(viewer,bytes,2*Wire.MAX_BYTES,archive->{
   int count=(archive.length+16383)/16384;var op=new VisualWire.ResourceChunk(namespace,hash,index,count,archive.length,Arrays.copyOfRange(archive,index*16384,Math.min(archive.length,(index+1)*16384)));byte[] encoded=VisualWire.encode(new VisualWire.Frame(epoch,0,0,op));if(encoded.length>Wire.MAX_BYTES-64)throw new IllegalArgumentException("Prepared resource frame too large");return new Prepared(op,encoded,Thread.currentThread().threadId());
  },Prepared::retainedBytes);
  if(job==null)return null;Ticket ticket=new Ticket(viewer,epoch,transfer,job);tickets.add(ticket);return ticket;
 }
 Prepared ready(Ticket t,UUID viewer,long epoch,Object transfer){owner();if(!tickets.contains(t)||!t.viewer.equals(viewer)||t.epoch!=epoch||t.transfer!=transfer)return null;return preparation.peek(t.job);}
 void consumed(Ticket t){owner();if(tickets.remove(t))preparation.release(t.job);}
 void cancel(Ticket t){owner();if(tickets.remove(t))preparation.cancel(t.job);}
 void cancelViewer(UUID viewer){owner();for(Ticket t:List.copyOf(tickets))if(t.viewer.equals(viewer))cancel(t);}
 void retainTransfers(Collection<?> transfers){owner();Set<Object> live=Collections.newSetFromMap(new IdentityHashMap<>());live.addAll(transfers);for(Ticket t:List.copyOf(tickets))if(!live.contains(t.transfer))cancel(t);}
 void reap(){owner();preparation.reap();}
 long retainedBytes(){owner();return preparation.retainedBytes();}int jobs(){owner();return preparation.jobs();}
 public void close(){owner();closed=true;for(Ticket t:List.copyOf(tickets))cancel(t);}
 static final class Ticket {final UUID viewer;final long epoch;final Object transfer;final OutboundPreparation.Ticket<Prepared> job;Ticket(UUID viewer,long epoch,Object transfer,OutboundPreparation.Ticket<Prepared> job){this.viewer=viewer;this.epoch=epoch;this.transfer=transfer;this.job=job;}}
 static final class Prepared {final VisualWire.ResourceChunk operation;private final byte[] template;final long workerThread;Prepared(VisualWire.ResourceChunk operation,byte[] template,long workerThread){this.operation=operation;this.template=template;this.workerThread=workerThread;}int bytes(){return template.length;}int retainedBytes(){return template.length+Math.min(16384,operation.totalBytes()-operation.index()*16384);}byte[] frame(long epoch,long sequence,long sentMillis){new VisualWire.Frame(epoch,sequence,sentMillis,operation);byte[] result=template.clone();ByteBuffer.wrap(result,1,24).putLong(epoch).putLong(sequence).putLong(sentMillis);return result;}}
}
