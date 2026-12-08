package com.frameflags.unstablepvppractice.mixin;

import com.frameflags.unstablepvppractice.FightTypeScreen;
import com.frameflags.unstablepvppractice.UnstablePVPPracticeClient;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.world.SelectWorldScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Clicking "Singleplayer" opens the level select instead of the vanilla world list. */
@Mixin(MinecraftClient.class)
public abstract class MinecraftClientMixin {
    @Inject(method = "setScreen", at = @At("HEAD"), cancellable = true)
    private void redirectSingleplayer(Screen screen, CallbackInfo ci) {
        if (UnstablePVPPracticeClient.allowWorldSelect) {
            UnstablePVPPracticeClient.allowWorldSelect = false;
            return;
        }
        if (screen instanceof SelectWorldScreen) {
            ci.cancel();
            MinecraftClient.getInstance().setScreen(new FightTypeScreen());
        }
    }
}
