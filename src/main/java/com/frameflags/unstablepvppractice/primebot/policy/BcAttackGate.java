package com.frameflags.unstablepvppractice.primebot.policy;

import net.minecraft.server.network.ServerPlayerEntity;

import com.frameflags.unstablepvppractice.primebot.recording.OpponentState;
import com.frameflags.unstablepvppractice.primebot.recording.SelfState;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;

/**
 * Opt-in veto for the rule melee swing, driven by the cloned attack head.
 *
 * <p>The rule solver keeps its range, aim, charge and friendly checks; this
 * gate only answers whether a swing that already passed them is one the
 * recorded humans would have taken. It fails open: a missing or broken
 * artifact leaves the rule bot unchanged rather than disabling combat.
 *
 * <p>The window is fed every engaged tick, including ticks where the rule
 * chose not to swing, because the trainer saw a continuous tick sequence.
 * Non-player targets are outside the training distribution and bypass it.
 */
public final class BcAttackGate {

    private static final Logger LOGGER = LoggerFactory.getLogger("primebot");
    private static final String POLICY = "/primebot/policy.bin";
    private static final String SCHEMA = "/primebot/schema.json";

    private static PolicyModel shared;
    private static boolean loadAttempted;

    private final boolean enabled;
    private final PolicyModel model;
    private final PolicyObservation observation = new PolicyObservation();
    private final ArrayDeque<SelfState> selves = new ArrayDeque<>(PolicyFeatures.WINDOW);
    private final ArrayDeque<OpponentState> opponents = new ArrayDeque<>(PolicyFeatures.WINDOW);

    public BcAttackGate(boolean enabled) {
        this.enabled = enabled;
        this.model = enabled ? shared() : null;
        if (enabled && model == null) {
            LOGGER.warn("[PrimeBot] BC attack requested but unavailable; swings stay rule-driven");
        }
    }

    /** Test seam: pins an already-loaded model. */
    BcAttackGate(PolicyModel model) {
        this.enabled = model != null;
        this.model = model;
    }

    public boolean isEnabled() {
        return enabled && model != null;
    }

    /**
     * Records this tick and answers whether the attack head allows a swing.
     * Every fail-open path returns true so a broken gate never disarms a bot.
     */
    public boolean observeAndAllow(ServerPlayerEntity self, ServerPlayerEntity target) {
        if (!isEnabled()) {
            return true;
        }
        if (self == null || target == null || target == self
                || target.isRemoved() || !target.isAlive() || target.isSpectator()) {
            reset();
            return true;
        }
        OpponentState opponent = observation.opponent(self, target);
        if (!opponent.present()) {
            reset();
            return true;
        }
        push(observation.self(self), opponent);
        return model.predict(encodeWindow()).attack();
    }

    public void reset() {
        selves.clear();
        opponents.clear();
    }

    /** Package-private seams for the window test. */
    void push(SelfState self, OpponentState opponent) {
        if (selves.size() == PolicyFeatures.WINDOW) {
            selves.removeFirst();
            opponents.removeFirst();
        }
        selves.addLast(self);
        opponents.addLast(opponent);
    }

    float[] encodeWindow() {
        return model.features().encode(new ArrayList<>(selves), new ArrayList<>(opponents));
    }

    private static synchronized PolicyModel shared() {
        if (!loadAttempted) {
            loadAttempted = true;
            shared = load();
        }
        return shared;
    }

    private static PolicyModel load() {
        try (InputStream policy = BcAttackGate.class.getResourceAsStream(POLICY);
             InputStream schema = BcAttackGate.class.getResourceAsStream(SCHEMA)) {
            if (policy == null || schema == null) {
                LOGGER.warn("[PrimeBot] BC attack artifact is missing from the jar");
                return null;
            }
            return PolicyModel.load(policy.readAllBytes(), schema.readAllBytes());
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[PrimeBot] BC attack artifact was rejected", e);
            return null;
        }
    }
}
