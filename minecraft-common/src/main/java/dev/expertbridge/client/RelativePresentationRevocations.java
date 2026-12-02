package dev.expertbridge.client;
import java.util.*;
/** Bounded presentation-only ordering fence. Never stores or changes a physical Grant. */
final class RelativePresentationRevocations {
 private final int limit;private final Map<UUID,Long> barriers=new HashMap<>();private boolean overflow;
 RelativePresentationRevocations(int limit){if(limit<1||limit>128)throw new IllegalArgumentException();this.limit=limit;}
 void withdraw(UUID token,long revision){Objects.requireNonNull(token);if(revision<1)throw new IllegalArgumentException();if(overflow)return;Long old=barriers.get(token);if(old==null&&barriers.size()>=limit){overflow=true;barriers.clear();return;}barriers.put(token,old==null?revision:Math.max(old,revision));}
 boolean allows(UUID token,long revision){return !overflow&&revision>barriers.getOrDefault(token,0L);}
 void newerAccepted(UUID token,long revision){Long old=barriers.get(token);if(old!=null&&revision>old)barriers.remove(token);}
 void stopped(UUID token){barriers.remove(token);}
 void reset(){barriers.clear();overflow=false;}
 boolean overflowed(){return overflow;}
 int size(){return barriers.size();}
}
