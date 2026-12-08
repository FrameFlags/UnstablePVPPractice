package com.frameflags.unstablepvppractice.primebot.recording;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Append-only JSONL writer for one recording session.
 *
 * <p>The header is written in the constructor, one line per sample follows,
 * and {@link #closeSession} writes the footer. A file without a footer is
 * deliberately invalid: a crash must not leave a dataset that trains silently
 * on a truncated run.
 *
 * <p>Flushes every 20 samples so a hard kill loses at most one second of data
 * while keeping the hot path off the disk for most ticks.
 */
public final class RecordingWriter {

    private static final Gson GSON = new GsonBuilder()
            .disableHtmlEscaping()
            .create();

    private final Path path;
    private final BufferedWriter out;
    private long checksum = RecordingChecksum.OFFSET;
    private int samples;
    private boolean closed;

    public RecordingWriter(Path path, RecordingHeader header) throws IOException {
        this.path = Objects.requireNonNull(path, "path");
        Objects.requireNonNull(header, "header");
        Path parent = path.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        this.out = Files.newBufferedWriter(path, StandardCharsets.UTF_8);
        writeLine(headerJson(header));
    }

    public void sample(CombatSample sample) throws IOException {
        Objects.requireNonNull(sample, "sample");
        if (closed) {
            throw new IOException("recording writer is closed");
        }
        writeLine(sampleJson(sample));
        checksum = RecordingChecksum.mix(checksum, sample.tick());
        checksum = RecordingChecksum.mix(checksum, sample.name().hashCode());
        checksum = RecordingChecksum.mix(checksum, sample.action().bits());
        samples++;
        if (samples % 20 == 0) {
            out.flush();
        }
    }

    /**
     * Writes the footer and closes the file.
     *
     * @param ticks    number of server ticks the session was active
     * @param stoppedAt ISO-8601 stop timestamp
     * @param reason   human-readable stop reason
     */
    public void closeSession(int ticks, String stoppedAt, String reason) throws IOException {
        if (closed) {
            return;
        }
        RecordingFooter footer = new RecordingFooter(
                samples, ticks, checksum, stoppedAt, reason);
        writeLine(footerJson(footer));
        out.flush();
        out.close();
        closed = true;
    }

    /** Closes the file without a footer; the reader will reject it. */
    public void abort() throws IOException {
        if (closed) {
            return;
        }
        closed = true;
        out.close();
    }

    public Path path() {
        return path;
    }

    public int samples() {
        return samples;
    }

    public long checksum() {
        return checksum;
    }

    public boolean isClosed() {
        return closed;
    }

    private void writeLine(JsonObject json) throws IOException {
        out.write(GSON.toJson(json));
        out.write('\n');
    }

    private static JsonObject headerJson(RecordingHeader header) {
        JsonObject json = new JsonObject();
        json.addProperty("type", "header");
        json.addProperty("version", header.version());
        json.addProperty("label", header.label());
        json.addProperty("tick_rate", header.tickRate());
        json.addProperty("started_at", header.startedAt());
        json.addProperty("include_bots", header.includeBots());
        json.addProperty("seed", header.seed());
        return json;
    }

    private static JsonObject footerJson(RecordingFooter footer) {
        JsonObject json = new JsonObject();
        json.addProperty("type", "footer");
        json.addProperty("samples", footer.samples());
        json.addProperty("ticks", footer.ticks());
        json.addProperty("action_checksum",
                Long.toUnsignedString(footer.actionChecksum(), 16));
        json.addProperty("stopped_at", footer.stoppedAt());
        json.addProperty("reason", footer.reason());
        return json;
    }

    private static JsonObject sampleJson(CombatSample sample) {
        JsonObject json = new JsonObject();
        json.addProperty("type", "sample");
        json.addProperty("tick", sample.tick());
        json.addProperty("game_time", sample.gameTime());
        json.addProperty("name", sample.name());
        json.addProperty("kind", sample.kind());
        json.addProperty("profile", sample.profile());
        json.addProperty("kit", sample.kit());
        json.add("self", selfJson(sample.self()));
        json.add("opponent", opponentJson(sample.opponent()));
        json.add("action", actionJson(sample.action()));
        json.add("damage", damageJson(sample.damage()));
        if (sample.hazard() != null) {
            json.add("hazard", hazardJson(sample.hazard()));
        }
        return json;
    }

    private static JsonObject hazardJson(HazardState hazard) {
        JsonObject json = new JsonObject();
        json.addProperty("goal", hazard.goal());
        json.addProperty("action", hazard.action());
        json.addProperty("base_x", hazard.baseX());
        json.addProperty("base_y", hazard.baseY());
        json.addProperty("base_z", hazard.baseZ());
        json.addProperty("pending_crystal", hazard.pendingCrystal());
        json.addProperty("denials", hazard.denials());
        return json;
    }

    private static JsonObject selfJson(SelfState self) {
        JsonObject json = new JsonObject();
        json.addProperty("health", finite(self.health(), "self.health"));
        json.addProperty("food", self.food());
        json.addProperty("x", finite(self.x(), "self.x"));
        json.addProperty("y", finite(self.y(), "self.y"));
        json.addProperty("z", finite(self.z(), "self.z"));
        json.addProperty("velocity_x", finite(self.velocityX(), "self.velocity_x"));
        json.addProperty("velocity_y", finite(self.velocityY(), "self.velocity_y"));
        json.addProperty("velocity_z", finite(self.velocityZ(), "self.velocity_z"));
        json.addProperty("yaw", finite(self.yaw(), "self.yaw"));
        json.addProperty("pitch", finite(self.pitch(), "self.pitch"));
        json.addProperty("on_ground", self.onGround());
        json.addProperty("sprinting", self.sprinting());
        json.addProperty("sneaking", self.sneaking());
        json.addProperty("using_item", self.usingItem());
        json.addProperty("item_use_ticks", self.itemUseTicks());
        json.addProperty("hand_swinging", self.handSwinging());
        json.addProperty("gliding", self.gliding());
        json.addProperty("attack_cooldown",
                finite(self.attackCooldown(), "self.attack_cooldown"));
        json.addProperty("held_item", self.heldItem());
        json.addProperty("selected_slot", self.selectedSlot());
        json.addProperty("absorption", finite(self.absorption(), "self.absorption"));
        json.addProperty("air_ticks", self.airTicks());
        json.addProperty("off_hand_item", self.offHandItem());
        json.add("hotbar", stringArray(self.hotbar()));
        json.add("hotbar_enchantments", stringArray(self.hotbarEnchantments()));
        json.add("armor", stringArray(self.armor()));
        json.add("effects", effectsJson(self.effects()));
        return json;
    }

    private static JsonObject opponentJson(OpponentState opponent) {
        JsonObject json = new JsonObject();
        json.addProperty("present", opponent.present());
        json.addProperty("relative_x", finite(opponent.relativeX(), "opponent.relative_x"));
        json.addProperty("relative_y", finite(opponent.relativeY(), "opponent.relative_y"));
        json.addProperty("relative_z", finite(opponent.relativeZ(), "opponent.relative_z"));
        json.addProperty("relative_velocity_x",
                finite(opponent.relativeVelocityX(), "opponent.relative_velocity_x"));
        json.addProperty("relative_velocity_y",
                finite(opponent.relativeVelocityY(), "opponent.relative_velocity_y"));
        json.addProperty("relative_velocity_z",
                finite(opponent.relativeVelocityZ(), "opponent.relative_velocity_z"));
        json.addProperty("distance", finite(opponent.distance(), "opponent.distance"));
        json.addProperty("yaw_error", finite(opponent.yawError(), "opponent.yaw_error"));
        json.addProperty("pitch_error", finite(opponent.pitchError(), "opponent.pitch_error"));
        json.addProperty("health", finite(opponent.health(), "opponent.health"));
        json.addProperty("held_item", opponent.heldItem());
        json.addProperty("blocking", opponent.blocking());
        json.addProperty("sprinting", opponent.sprinting());
        json.addProperty("on_ground", opponent.onGround());
        json.addProperty("off_hand_item", opponent.offHandItem());
        json.addProperty("absorption", finite(opponent.absorption(), "opponent.absorption"));
        json.addProperty("using_item", opponent.usingItem());
        json.addProperty("item_use_ticks", opponent.itemUseTicks());
        json.addProperty("regen_ticks", opponent.regenTicks());
        json.add("effects", effectsJson(opponent.effects()));
        return json;
    }

    private static JsonObject actionJson(CombatAction action) {
        JsonObject json = new JsonObject();
        json.addProperty("forward", action.forward());
        json.addProperty("backward", action.backward());
        json.addProperty("left", action.left());
        json.addProperty("right", action.right());
        json.addProperty("jump", action.jump());
        json.addProperty("sneak", action.sneak());
        json.addProperty("sprint", action.sprint());
        json.addProperty("attack", action.attack());
        json.addProperty("use", action.use());
        json.addProperty("release", action.release());
        json.addProperty("clear_use", action.clearUse());
        json.addProperty("swing", action.swing());
        json.addProperty("inventory", action.inventory());
        json.addProperty("glide", action.glide());
        json.addProperty("hotbar_slot", action.hotbarSlot());
        return json;
    }

    private static JsonArray stringArray(List<String> values) {
        JsonArray array = new JsonArray();
        for (String value : values) {
            array.add(value);
        }
        return array;
    }

    private static JsonArray damageJson(List<DamageState> damage) {
        JsonArray array = new JsonArray();
        for (DamageState event : damage) {
            JsonObject json = new JsonObject();
            json.addProperty("attacker", event.attacker());
            json.addProperty("victim", event.victim());
            json.addProperty("amount", finite(event.amount(), "damage.amount"));
            json.addProperty("base_amount", finite(event.baseAmount(), "damage.base_amount"));
            json.addProperty("blocked", event.blocked());
            json.addProperty("type", event.type());
            array.add(json);
        }
        return array;
    }

    private static JsonArray effectsJson(List<EffectState> effects) {
        JsonArray array = new JsonArray();
        for (EffectState effect : effects) {
            JsonObject json = new JsonObject();
            json.addProperty("id", effect.id());
            json.addProperty("amplifier", effect.amplifier());
            json.addProperty("duration_ticks", effect.durationTicks());
            array.add(json);
        }
        return array;
    }

    private static double finite(double value, String field) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(field + " is not finite: " + value);
        }
        return value;
    }

    private static float finite(float value, String field) {
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException(field + " is not finite: " + value);
        }
        return value;
    }
}
