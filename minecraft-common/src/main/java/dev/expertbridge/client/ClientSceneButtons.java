package dev.expertbridge.client;
import dev.expertbridge.api.*;import dev.expertbridge.core.*;import net.minecraft.client.Minecraft;
public final class ClientSceneButtons {
 private static ActorCollisionWire.Set grant;private static int buttons;private static long epoch,sequence,inputSequence,expires;private static boolean applied,ackPending;private static Object level;
 public static void reset(){grant=null;buttons=0;epoch=sequence=inputSequence=expires=0;applied=false;ackPending=false;level=null;}
 public static void receive(byte[] bytes){if(!ClientBridge.active())return;try{var message=SceneButtonWire.decode(bytes);if(!(message instanceof SceneButtonWire.Control c))return;long current=ClientBridge.epoch();if(epoch!=current){reset();var mc=Minecraft.getInstance();if(mc==null)return;epoch=current;level=mc.level;}if(c.message() instanceof ActorCollisionWire.Set s){if(s.epoch()!=current||s.sequence()<=sequence)return;boolean preserve=SceneButtonContinuity.preserves(applied,applied&&valid(),grant,buttons,s,c.buttons());sequence=s.sequence();grant=s;buttons=c.buttons();expires=ClientBridge.now()+s.lease();applied=preserve;ackPending=true;}else if(c.message() instanceof ActorCollisionWire.Stop s){if(s.epoch()!=current||s.sequence()<=sequence)return;sequence=s.sequence();if(grant!=null&&grant.token().equals(s.token())){grant=null;applied=false;ackPending=false;}}}catch(IllegalArgumentException invalid){}}
 private static boolean valid(){var mc=Minecraft.getInstance();return grant!=null&&ClientBridge.active()&&grant.epoch()==ClientBridge.epoch()&&ClientBridge.now()<expires&&mc!=null&&mc.level!=null&&mc.level==level&&mc.player!=null&&mc.player.isAlive()&&grant.rule().dimension().equals(mc.level.dimension().identifier().toString())&&ClientAvatars.contactBinding(grant.rule().first().token(),grant.rule().first().actor(),grant.rule().first().hash(),grant.rule().first().revision());}
 /** Read-only scoped capture join. Common owner follows server ownedReady on this exact immutable binding token.
  * Revisions are independent minimum references, not required equal after lease renewals. */
 static boolean capturesPeer(AvatarConstraints.Grant peer){
  if(peer==null||!applied||!valid()||grant.epoch()!=ClientBridge.epoch()||!grant.scene().equals(peer.scene())||buttons!=255)return false;
  var a=grant.rule().first();var p=peer.leader();
  return a.token().equals(p.token())&&a.actor().equals(p.actor())&&a.hash().equals(p.hash())
   &&ClientAvatars.contactBindingInWorld(a.token(),a.actor(),a.hash(),a.revision())
   &&ClientAvatars.contactBindingInWorld(p.token(),p.actor(),p.hash(),p.revision());
 }
 public static void tick(){if(grant==null)return;var mc=Minecraft.getInstance();if(!valid()){if(applied||ClientBridge.now()>=expires||mc==null||mc.level!=level||!ClientBridge.active())reset();return;}if(!applied||ackPending){var expected=grant;ClientBridge.send(new Wire.SceneButtonData(SceneButtonWire.encode(new SceneButtonWire.Control(new ActorCollisionWire.Ready(epoch,expected.sequence(),expected.token()),0))));if(grant==expected){applied=true;ackPending=false;}}}
 public static boolean button(int button,int action){tick();var mc=Minecraft.getInstance();if(!SceneButtonPolicy.captures(applied&&valid(),buttons,button,mc.isWindowActive(),mc.screen!=null,mc.getOverlay()!=null))return false;if(action==0||action==1)ClientBridge.send(new Wire.SceneButtonData(SceneButtonWire.encode(new SceneButtonWire.Input(epoch,++inputSequence,grant.token(),button,action==1))));return true;}
}
