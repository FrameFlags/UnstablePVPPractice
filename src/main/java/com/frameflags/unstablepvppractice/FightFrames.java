package com.frameflags.unstablepvppractice;

import com.frameflags.unstablepvppractice.primebot.recording.CombatSample;
import com.frameflags.unstablepvppractice.primebot.recording.DamageState;
import com.frameflags.unstablepvppractice.primebot.recording.EffectState;
import com.frameflags.unstablepvppractice.primebot.recording.OpponentState;
import com.frameflags.unstablepvppractice.primebot.recording.Recording;
import com.frameflags.unstablepvppractice.primebot.recording.SelfState;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Converts full recording rows into compact analysis frames. */
public final class FightFrames {
    private FightFrames() {
    }

    public static Map<String, List<FightFrame>> from(Recording recording) {
        Map<String, List<FightFrame>> out = new LinkedHashMap<>();
        if (recording == null) {
            return out;
        }
        for (Map.Entry<String, List<CombatSample>> entry : recording.byParticipant().entrySet()) {
            String name = entry.getKey();
            List<FightFrame> frames = new ArrayList<>(entry.getValue().size());
            for (CombatSample sample : entry.getValue()) {
                float dealt = 0.0f;
                float taken = 0.0f;
                boolean blocked = false;
                for (DamageState damage : sample.damage()) {
                    if (name.equals(damage.attacker())) {
                        dealt += damage.amount();
                    }
                    if (name.equals(damage.victim())) {
                        taken += damage.amount();
                        blocked |= damage.blocked();
                    }
                }
                SelfState self = sample.self();
                OpponentState opponent = sample.opponent();
                boolean opponentPresent = opponent != null && opponent.present();
                frames.add(new FightFrame(
                        sample.tick(),
                        name,
                        self.health(),
                        self.absorption(),
                        self.food(),
                        armorPieces(self.armor()),
                        self.attackCooldown(),
                        sample.action().attack(),
                        sample.action().use(),
                        sample.action().sprint(),
                        self.onGround(),
                        self.gliding(),
                        self.usingItem(),
                        self.heldItem(),
                        self.selectedSlot(),
                        self.airTicks(),
                        effects(self.effects()),
                        opponentPresent ? opponent.distance() : -1.0,
                        opponentPresent ? opponent.yawError() : 0.0f,
                        opponentPresent ? opponent.pitchError() : 0.0f,
                        opponentPresent ? opponent.health() : 0.0f,
                        opponentPresent && opponent.blocking(),
                        opponentPresent ? opponent.regenTicks() : 0,
                        dealt,
                        taken,
                        blocked));
            }
            out.put(name, frames);
        }
        return out;
    }

    private static int armorPieces(List<String> armor) {
        if (armor == null) {
            return 0;
        }
        int pieces = 0;
        for (String piece : armor) {
            if (piece != null && !piece.isEmpty() && !"minecraft:air".equals(piece)) {
                pieces++;
            }
        }
        return pieces;
    }

    /** Active effect ids in recorder order (already sorted by id), comma-joined. */
    private static String effects(List<EffectState> effects) {
        if (effects == null || effects.isEmpty()) {
            return "";
        }
        StringBuilder joined = new StringBuilder();
        for (EffectState effect : effects) {
            if (joined.length() > 0) {
                joined.append(',');
            }
            joined.append(effect.id());
        }
        return joined.toString();
    }
}
