package dev.expertbridge.core;
import dev.expertbridge.api.AvatarFreeTouches;
import java.util.UUID;
/** Pure recipient-view gate. Received time is the authoritative packet's world tick,
 * not elapsed animation time, lease time, or a render callback's partial tick. */
public final class FreeTouchViewPolicy {
 private FreeTouchViewPolicy(){}
 public static boolean fresh(AvatarFreeTouches.State state,double received,double now){return state.held()&&now>=received&&now-received<=12;}
 public static boolean authorized(AvatarFreeTouches.Grant grant,UUID token,UUID recipient,long epoch,long currentEpoch,long nowMillis,long expires,double received,double worldTick,boolean bindings){
  return grant!=null&&epoch==currentEpoch&&nowMillis<expires&&bindings&&!grant.inputEnabled()&&grant.token().equals(token)&&grant.target().actor().equals(recipient)&&fresh(grant.state(),received,worldTick);
 }
}
