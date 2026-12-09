package com.frameflags.unstablepvppractice.mixin;

import com.frameflags.unstablepvppractice.primebot.recording.RecordingService;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Feeds the fight recorder with actually-applied damage.
 *
 * <p>Fabric API exposes no after-damage event on 1.21.1, so the central
 * {@code applyDamage} hook is where a landed hit becomes observable on the
 * server. Without it the recording showed every attack as a miss for both the
 * human and the bots, which also poisoned the learned thresholds.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {

    @Inject(method = "applyDamage", at = @At("TAIL"))
    private void uvpp$recordDamage(DamageSource source, float amount, CallbackInfo ci) {
        RecordingService.noteDamage((LivingEntity) (Object) this, source, amount);
    }
}
