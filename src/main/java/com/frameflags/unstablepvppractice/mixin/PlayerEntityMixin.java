package com.frameflags.unstablepvppractice.mixin;

import com.frameflags.unstablepvppractice.primebot.recording.RecordingService;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Feeds the fight recorder with actually-applied player damage.
 *
 * <p>{@code PlayerEntity} overrides {@code applyDamage} without calling super,
 * so a hook on {@code LivingEntity} never fires for players. This is the
 * override that every hit on a real player or PrimeBot goes through.
 */
@Mixin(PlayerEntity.class)
public abstract class PlayerEntityMixin {

    @Inject(method = "applyDamage", at = @At("TAIL"))
    private void uvpp$recordDamage(DamageSource source, float amount, CallbackInfo ci) {
        RecordingService.noteDamage((PlayerEntity) (Object) this, source, amount);
    }
}
