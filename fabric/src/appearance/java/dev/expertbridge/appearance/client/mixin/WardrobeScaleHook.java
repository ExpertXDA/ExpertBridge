package dev.expertbridge.appearance.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.expertbridge.api.ActionId;
import dev.expertbridge.client.RemoteUiScreen;
import dev.expertbridge.appearance.common.WardrobeScale;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import java.util.Map;
import dev.expertbridge.api.UiDocument;
import dev.expertbridge.appearance.client.WardrobeSkin;
import dev.expertbridge.appearance.client.WardrobeHost;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value=RemoteUiScreen.class,remap=false)
abstract class WardrobeScaleHook extends Screen implements WardrobeHost {
 @Shadow private Map<String,UiDocument.Node> nodes;
 @Shadow @Final private Map<String,AbstractWidget> controls;
 @Shadow private int surfaceX,surfaceY,surfaceWidth,surfaceHeight;
 // A 3D preview triggers illustratedWindow's column flow even on an absolute panel.
 // Keep our authored coordinates for pointer input and rendering alike.
 @ModifyExpressionValue(method="initLayout",at=@At(value="INVOKE",target="Ldev/expertbridge/core/UiResponsiveLayout;window(Ldev/expertbridge/api/UiDocument$Node;IILjava/util/function/ToIntBiFunction;)Ldev/expertbridge/api/UiDocument$Node;",remap=false),remap=false)
 private UiDocument.Node cosmetics$absolute(UiDocument.Node measured){
  return dev.expertbridge.appearance.common.Catalog.matches(template().value())?nodes.getOrDefault("wardrobe",measured):measured;
 }
 @Unique private WardrobeSkin cosmetics$skin;
 @Inject(method="renderNativeWindowSurface",at=@At("HEAD"),cancellable=true,remap=false)
 private void cosmetics$surface(GuiGraphics g,CallbackInfoReturnable<Boolean> ci){
  if(!dev.expertbridge.appearance.common.Catalog.matches(template().value())||!nodes.containsKey("wardrobe")){cosmetics$skin=null;return;}
  if(cosmetics$skin==null)cosmetics$skin=new WardrobeSkin();
  cosmetics$skin.surface(g,nodes,controls,surfaceX,surfaceY,surfaceWidth,surfaceHeight);
  ci.setReturnValue(true);
 }
 @Override public boolean cosmetics$paint(AbstractWidget widget,GuiGraphics g,int mx,int my){
  return cosmetics$skin!=null&&cosmetics$skin.paint(widget,g,mx,my);
 }

 protected WardrobeScaleHook(Component title){super(title);}
 @Shadow(remap=false) abstract ActionId template();

 // Bridge 5.0.1 measures and hit-tests flat windows with the same scale.
 // Override its input only, before it converts both axes to logical pixels.
 @ModifyExpressionValue(method="init()V",
   at=@At(value="INVOKE",target="Ldev/expertbridge/api/UiPresentation;scalePercent()I",remap=false))
 private int cosmetics$fitCatalog(int requested){
  return WardrobeScale.fit(template().value(),requested,width,height);
 }
}
