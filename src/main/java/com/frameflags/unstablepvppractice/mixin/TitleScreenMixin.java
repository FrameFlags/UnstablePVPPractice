package com.frameflags.unstablepvppractice.mixin;

import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(TitleScreen.class)
public abstract class TitleScreenMixin {
    @Redirect(
            method = "initWidgetsNormal",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/text/Text;translatable(Ljava/lang/String;)Lnet/minecraft/text/MutableText;",
                    ordinal = 0
            )
    )
    private MutableText redirectSingleplayerText(String key) {
        if ("menu.singleplayer".equals(key)) {
            return Text.literal("Unstable PVP Practice");
        }
        return Text.translatable(key);
    }
}
