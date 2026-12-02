package dev.expertbridge.client;
import dev.expertbridge.api.*;import dev.expertbridge.core.*;import net.minecraft.client.Minecraft;import net.minecraft.world.phys.*;import java.util.*;
/** Reads hitResult only inside an opted-in registered PRESS, never in a tick/render loop. */
public final class ClientActionPicks {
 private static final Set<ActionId> requested=new HashSet<>();private static long epoch;
 public static void reset(){requested.clear();epoch=0;}
 public static void receive(byte[] bytes){if(!ClientBridge.active())return;try{var m=ActionPickWire.decode(bytes);if(m instanceof ActionPickWire.Configure c&&c.epoch()==ClientBridge.epoch()){epoch=c.epoch();requested.clear();requested.addAll(c.actions());}}catch(IllegalArgumentException invalid){}}
 public static boolean send(ActionId action,EventType type,long inputEpoch,long sequence){if(type!=EventType.PRESS||epoch!=inputEpoch||!requested.contains(action))return false;var mc=Minecraft.getInstance();if(mc.level==null||mc.player==null)return true;var hit=mc.hitResult;String dimension=mc.level.dimension().identifier().toString();ActionPick pick;if(hit instanceof BlockHitResult block&&hit.getType()==HitResult.Type.BLOCK){var p=block.getBlockPos();pick=new ActionPick(ActionPick.Kind.BLOCK,dimension,p.getX(),p.getY(),p.getZ());}else pick=new ActionPick(hit!=null&&hit.getType()==HitResult.Type.ENTITY?ActionPick.Kind.ENTITY:ActionPick.Kind.MISS,dimension,0,0,0);ClientBridge.send(new Wire.ActionPickData(ActionPickWire.encode(new ActionPickWire.PickedInput(new Wire.Input(inputEpoch,sequence,action,type),pick))));return true;}
}
