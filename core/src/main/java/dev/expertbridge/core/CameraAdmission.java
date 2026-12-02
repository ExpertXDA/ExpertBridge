package dev.expertbridge.core;
import java.util.*;
/** Epoch-local camera replay filter. Exhaustion fails closed until a new bridge epoch. */
public final class CameraAdmission {
 private final Set<UUID> stopped=new HashSet<>();private long revision;private boolean exhausted;
 public void reset(){stopped.clear();revision=0;exhausted=false;}
 public boolean accept(UUID token,long next){if(exhausted||stopped.contains(token)||next<=revision)return false;revision=next;return true;}
 public void stop(UUID token){if(token==null)return;if(stopped.size()>=1024&&!stopped.contains(token)){exhausted=true;return;}stopped.add(token);}
}
