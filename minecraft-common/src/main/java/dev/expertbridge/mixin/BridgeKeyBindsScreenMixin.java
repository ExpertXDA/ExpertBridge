package dev.expertbridge.mixin;

import dev.expertbridge.client.BridgeKeyControls;
import dev.expertbridge.client.ClientBridge;
import net.minecraft.client.Options;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyBindsScreen.class)
abstract class BridgeKeyBindsScreenMixin extends OptionsSubScreen {
    protected BridgeKeyBindsScreenMixin(Screen parent, Options options, Component title) {
        super(parent, options, title);
    }

    @Inject(method = "addFooter", at = @At("TAIL"))
    private void bridge$addControlsButton(CallbackInfo ci) {
        layout.setFooterHeight(66);
        layout.addToFooter(Button.builder(ClientBridge.text("open_controls"),
                button -> BridgeKeyControls.open(this)).size(180, 20).build(),
                settings -> settings.alignHorizontallyCenter().alignVerticallyTop().paddingTop(2));
    }
}
