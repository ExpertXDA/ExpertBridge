package dev.expertbridge.appearance.client.mixin;

import dev.expertbridge.api.*;
import dev.expertbridge.client.ClientBridge;

import dev.expertbridge.appearance.client.AccessoryWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// Observe the action selected by Bridge. No polling, duplicate binds or network
// round trip before the release. The server still validates the chosen emotion.
@Mixin(value=ClientBridge.class,remap=false)
abstract class CosmeticInput {
 @Inject(method="sendInput",at=@At("TAIL"),remap=false)
 private static void cosmetics$open(ActionId id,EventType type,CallbackInfo callback){
  if(type!=EventType.PRESS||!dev.expertbridge.appearance.common.Catalog.wheel(id.value()))return;
  var action=ClientBridge.actions.get(id);
  if(action!=null&&!ClientBridge.hidden(action))AccessoryWorld.open(ClientBridge.binding(action));
 }
}
