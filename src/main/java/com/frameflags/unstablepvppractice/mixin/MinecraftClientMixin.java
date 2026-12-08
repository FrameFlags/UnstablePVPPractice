package com.frameflags.unstablepvppractice.mixin;

import com.frameflags.unstablepvppractice.PlayLevelsScreen;
import com.frameflags.unstablepvppractice.PracticeMenuScreen;
import com.frameflags.unstablepvppractice.PracticeNetworking;
import com.frameflags.unstablepvppractice.UnstablePVPPracticeClient;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.world.SelectWorldScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Clicking "Play" opens the arena list instead of the vanilla world list. */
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
            MinecraftClient.getInstance().setScreen(new PlayLevelsScreen());
        }
    }

    /**
     * After a won match, Esc opens the practice options (play again, return to
     * lobby, back to game) instead of the vanilla pause menu.
     */
    @Inject(method = "openGameMenu", at = @At("HEAD"), cancellable = true)
    private void uvppVictoryOptions(boolean pauseOnly, CallbackInfo ci) {
        if (pauseOnly) {
            return;
        }
        PracticeNetworking.StatusPayload status = UnstablePVPPracticeClient.status;
        if (status != null && status.active() && status.won()) {
            MinecraftClient.getInstance().setScreen(new PracticeMenuScreen());
            ci.cancel();
        }
    }
}
