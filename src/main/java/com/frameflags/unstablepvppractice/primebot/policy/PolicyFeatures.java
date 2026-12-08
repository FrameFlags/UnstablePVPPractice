package com.frameflags.unstablepvppractice.primebot.policy;

import com.frameflags.unstablepvppractice.primebot.recording.EffectState;
import com.frameflags.unstablepvppractice.primebot.recording.OpponentState;
import com.frameflags.unstablepvppractice.primebot.recording.SelfState;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Encoder for the frozen behavior-cloning schema.
 *
 * <p>This mirrors {@code tools/ml/bc_schema.py}. The frame order below is the
 * contract; a Python training run that reorders columns must regenerate the
 * goldens or the loader hash will not match. Do not "clean up" the order.
 *
 * <p>World-space horizontal vectors are rotated into the bot's yaw frame so a
 * given tactical situation looks the same at every heading. Angles are encoded
 * as sin/cos pairs because 179 and -179 degrees are neighbours.
 */
public final class PolicyFeatures {

    public static final int WINDOW = 8;
    public static final int FRAME_FEATURES = 81;
    public static final int SNAPSHOT_BLOCKS = 16;

    private static final String[] EFFECT_IDS = {
            "minecraft:absorption",
            "minecraft:fire_resistance",
            "minecraft:glowing",
            "minecraft:regeneration",
            "minecraft:slow_falling",
            "minecraft:speed",
            "minecraft:strength",
            "minecraft:weakness",
    };

    private final Map<String, Integer> itemIndex;
    private final int itemCount;

    public PolicyFeatures(List<String> itemVocab) {
        itemIndex = new HashMap<>(itemVocab.size() * 2);
        for (int index = 0; index < itemVocab.size(); index++) {
            itemIndex.put(itemVocab.get(index), index);
        }
        itemCount = itemVocab.size();
    }

    public int featureCount() {
        return WINDOW * FRAME_FEATURES + SNAPSHOT_BLOCKS * itemCount;
    }

    /**
     * Encodes up to eight frames, oldest first. A short history repeats its
     * first frame, the same padding the trainer applies.
     */
    public float[] encode(List<SelfState> selves, List<OpponentState> opponents) {
        if (selves.isEmpty() || selves.size() != opponents.size()) {
            throw new IllegalArgumentException(
                    "selves and opponents must be non-empty and the same size");
        }
        int available = Math.min(selves.size(), WINDOW);
        int offset = selves.size() - available;
        int padding = WINDOW - available;

        float[] out = new float[featureCount()];
        for (int tick = 0; tick < WINDOW; tick++) {
            int source = offset + Math.max(0, tick - padding);
            encodeFrame(out, tick * FRAME_FEATURES,
                    selves.get(source), opponents.get(source));
        }

        SelfState newest = selves.get(selves.size() - 1);
        OpponentState newestOpponent = opponents.get(opponents.size() - 1);
        int base = WINDOW * FRAME_FEATURES;
        oneHot(out, base, newest.heldItem());
        oneHot(out, base + itemCount, newest.offHandItem());
        oneHot(out, base + 2 * itemCount, newestOpponent.heldItem());
        for (int slot = 0; slot < SelfState.HOTBAR_SIZE; slot++) {
            oneHot(out, base + (3 + slot) * itemCount, newest.hotbar().get(slot));
        }
        for (int slot = 0; slot < SelfState.ARMOR_SIZE; slot++) {
            oneHot(out, base + (12 + slot) * itemCount, newest.armor().get(slot));
        }
        return out;
    }

    private void encodeFrame(float[] out, int at, SelfState self, OpponentState opponent) {
        int i = at;
        out[i++] = f(self.health() / 20.0);
        out[i++] = f(self.food() / 20.0);
        out[i++] = f(self.absorption() / 20.0);
        out[i++] = f(Math.min(self.airTicks(), 300) / 300.0);
        out[i++] = self.attackCooldown();
        out[i++] = f(Math.min(self.itemUseTicks(), 32) / 32.0);
        out[i++] = f(self.pitch() / 90.0);

        double yaw = Math.toRadians(self.yaw());
        double sin = Math.sin(yaw);
        double cos = Math.cos(yaw);
        out[i++] = f(self.velocityX() * -sin + self.velocityZ() * cos);
        out[i++] = f(self.velocityX() * -cos + self.velocityZ() * -sin);
        out[i++] = f(self.velocityY());

        Map<String, EffectState> selfEffects = effects(self.effects());
        for (String effectId : EFFECT_IDS) {
            EffectState effect = selfEffects.get(effectId);
            out[i++] = effect == null ? 0.0f : 1.0f;
            out[i++] = effect == null ? 0.0f : f(amplifier(effect));
            out[i++] = effect == null ? 0.0f : f(duration(effect));
        }

        out[i++] = opponent.present() ? 1.0f : 0.0f;
        out[i++] = f(opponent.relativeX() * -sin + opponent.relativeZ() * cos);
        out[i++] = f(opponent.relativeX() * -cos + opponent.relativeZ() * -sin);
        out[i++] = f(opponent.relativeY());
        out[i++] = f(opponent.relativeVelocityX() * -sin
                + opponent.relativeVelocityZ() * cos);
        out[i++] = f(opponent.relativeVelocityX() * -cos
                + opponent.relativeVelocityZ() * -sin);
        out[i++] = f(opponent.relativeVelocityY());
        out[i++] = f(Math.min(opponent.distance(), 12.8) / 12.8);
        out[i++] = f(Math.sin(Math.toRadians(opponent.yawError())));
        out[i++] = f(Math.cos(Math.toRadians(opponent.yawError())));
        out[i++] = f(Math.sin(Math.toRadians(opponent.pitchError())));
        out[i++] = f(Math.cos(Math.toRadians(opponent.pitchError())));
        out[i++] = f(opponent.health() / 20.0);
        out[i++] = f(opponent.absorption() / 20.0);
        out[i++] = f(Math.min(opponent.itemUseTicks(), 32) / 32.0);

        Map<String, EffectState> oppEffects = effects(opponent.effects());
        for (String effectId : EFFECT_IDS) {
            EffectState effect = oppEffects.get(effectId);
            out[i++] = effect == null ? 0.0f : 1.0f;
            out[i++] = effect == null ? 0.0f : f(amplifier(effect));
        }

        out[i++] = self.onGround() ? 1.0f : 0.0f;
        out[i++] = self.sprinting() ? 1.0f : 0.0f;
        out[i++] = self.sneaking() ? 1.0f : 0.0f;
        out[i++] = self.usingItem() ? 1.0f : 0.0f;
        out[i++] = opponent.blocking() ? 1.0f : 0.0f;
        out[i++] = opponent.sprinting() ? 1.0f : 0.0f;
        out[i++] = opponent.onGround() ? 1.0f : 0.0f;
        for (int slot = 0; slot < SelfState.HOTBAR_SIZE; slot++) {
            out[i++] = self.selectedSlot() == slot ? 1.0f : 0.0f;
        }
        if (i != at + FRAME_FEATURES) {
            throw new IllegalStateException("frame layout wrote " + (i - at) + " values");
        }
    }

    private void oneHot(float[] out, int base, String item) {
        String normalized = normalizeItem(item);
        Integer index = itemIndex.get(normalized);
        if (index != null) {
            out[base + index] = 1.0f;
        }
    }

    private static Map<String, EffectState> effects(List<EffectState> effects) {
        Map<String, EffectState> byId = new HashMap<>(effects.size() * 2);
        for (EffectState effect : effects) {
            byId.put(effect.id(), effect);
        }
        return byId;
    }

    private static String normalizeItem(String item) {
        if (item == null || item.isEmpty() || "minecraft:air".equals(item)) {
            return "<empty>";
        }
        return item;
    }

    private static double amplifier(EffectState effect) {
        return Math.min(Math.max(effect.amplifier(), 0), 4) / 4.0;
    }

    private static double duration(EffectState effect) {
        if (effect.durationTicks() < 0) {
            return 1.0;
        }
        return Math.min(effect.durationTicks(), 1200) / 1200.0;
    }

    private static float f(double value) {
        return (float) value;
    }
}
