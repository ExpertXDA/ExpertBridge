package dev.expertbridge.client;
/** Separate elapsed clock for optional relative presentation; raw TTL and physical clocks stay unchanged. */
final class RelativePresentationClock {
 private boolean started,failed;private long origin,last;
 long sample(long raw){
  if(failed)return -1;
  if(!started){started=true;origin=raw;last=0;return 0;}
  try{long elapsed=Math.subtractExact(raw,origin);if(elapsed<0||elapsed<last){failed=true;return -1;}last=elapsed;return elapsed;}
  catch(ArithmeticException overflow){failed=true;return -1;}
 }
 void reset(){started=failed=false;origin=last=0;}
}
