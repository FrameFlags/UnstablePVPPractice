package com.frameflags.unstablepvppractice.primebot.recording;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Strict JSONL reader for a recording session.
 *
 * <p>Every failure is an {@link IOException} naming the line, because a
 * malformed dataset is an operational error, not a programming one. The reader
 * refuses a missing footer, a sample count that disagrees with the footer, and
 * an action checksum that does not match the decoded stream.
 */
public final class RecordingReader {

    private RecordingReader() {
    }

    public static Recording read(Path path) throws IOException {
        Objects.requireNonNull(path, "path");
        List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
        RecordingHeader header = null;
        RecordingFooter footer = null;
        List<CombatSample> samples = new ArrayList<>();

        int lineNumber = 0;
        for (String line : lines) {
            lineNumber++;
            if (line.isBlank()) {
                continue;
            }
            JsonObject json = parseObject(line, lineNumber);
            String type = string(json, "type", lineNumber);
            switch (type) {
                case "header" -> {
                    if (header != null) {
                        throw new IOException("line " + lineNumber + ": duplicate header");
                    }
                    if (!samples.isEmpty()) {
                        throw new IOException("line " + lineNumber
                                + ": header after samples");
                    }
                    header = readHeader(json, lineNumber);
                }
                case "sample" -> {
                    if (header == null) {
                        throw new IOException("line " + lineNumber
                                + ": sample before header");
                    }
                    if (footer != null) {
                        throw new IOException("line " + lineNumber
                                + ": sample after footer");
                    }
                    samples.add(readSample(json, lineNumber));
                }
                case "footer" -> {
                    if (footer != null) {
                        throw new IOException("line " + lineNumber + ": duplicate footer");
                    }
                    footer = readFooter(json, lineNumber);
                }
                default -> throw new IOException("line " + lineNumber
                        + ": unknown type '" + type + "'");
            }
        }

        if (header == null) {
            throw new IOException("missing header");
        }
        if (footer == null) {
            throw new IOException("missing footer");
        }
        if (footer.samples() != samples.size()) {
            throw new IOException("footer says " + footer.samples()
                    + " samples, decoded " + samples.size());
        }
        long decoded = RecordingChecksum.of(samples);
        if (decoded != footer.actionChecksum()) {
            throw new IOException("action checksum mismatch: footer "
                    + Long.toUnsignedString(footer.actionChecksum(), 16)
                    + ", decoded " + Long.toUnsignedString(decoded, 16));
        }
        return new Recording(header, samples, footer);
    }

    private static JsonObject parseObject(String line, int lineNumber) throws IOException {
        try {
            JsonElement element = JsonParser.parseString(line);
            if (!element.isJsonObject()) {
                throw new IOException("line " + lineNumber + ": not a JSON object");
            }
            return element.getAsJsonObject();
        } catch (IOException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new IOException("line " + lineNumber + ": invalid JSON", e);
        }
    }

    private static RecordingHeader readHeader(JsonObject json, int lineNumber)
            throws IOException {
        int version = integer(json, "version", lineNumber);
        if (version > RecordingHeader.CURRENT_VERSION) {
            throw new IOException("line " + lineNumber + ": unsupported version " + version);
        }
        if (version < RecordingHeader.CURRENT_VERSION) {
            throw new IOException("line " + lineNumber + ": dataset version " + version
                    + " predates observation v3; re-record it");
        }
        return new RecordingHeader(
                version,
                string(json, "label", lineNumber),
                integer(json, "tick_rate", lineNumber),
                string(json, "started_at", lineNumber),
                bool(json, "include_bots", lineNumber),
                longValue(json, "seed", lineNumber));
    }

    private static RecordingFooter readFooter(JsonObject json, int lineNumber)
            throws IOException {
        String checksumText = string(json, "action_checksum", lineNumber);
        long checksum;
        try {
            checksum = Long.parseUnsignedLong(checksumText, 16);
        } catch (NumberFormatException e) {
            throw new IOException("line " + lineNumber
                    + ": invalid action_checksum '" + checksumText + "'", e);
        }
        return new RecordingFooter(
                integer(json, "samples", lineNumber),
                integer(json, "ticks", lineNumber),
                checksum,
                string(json, "stopped_at", lineNumber),
                string(json, "reason", lineNumber));
    }

    private static CombatSample readSample(JsonObject json, int lineNumber)
            throws IOException {
        return new CombatSample(
                integer(json, "tick", lineNumber),
                longValue(json, "game_time", lineNumber),
                string(json, "name", lineNumber),
                string(json, "kind", lineNumber),
                string(json, "profile", lineNumber),
                string(json, "kit", lineNumber),
                readSelf(object(json, "self", lineNumber), lineNumber),
                readOpponent(object(json, "opponent", lineNumber), lineNumber),
                readAction(object(json, "action", lineNumber), lineNumber),
                damage(json, "damage", lineNumber),
                readHazard(json, lineNumber));
    }

    /**
     * {@code hazard} is optional: older v3 rows and every non-bot row predate
     * it, so an absent key decodes to {@code null} rather than a failure.
     */
    private static HazardState readHazard(JsonObject json, int lineNumber)
            throws IOException {
        JsonElement element = json.get("hazard");
        if (element == null || element.isJsonNull()) {
            return null;
        }
        if (!element.isJsonObject()) {
            throw new IOException("line " + lineNumber + ": 'hazard' must be an object");
        }
        JsonObject hazard = element.getAsJsonObject();
        return new HazardState(
                string(hazard, "goal", lineNumber),
                string(hazard, "action", lineNumber),
                integer(hazard, "base_x", lineNumber),
                integer(hazard, "base_y", lineNumber),
                integer(hazard, "base_z", lineNumber),
                bool(hazard, "pending_crystal", lineNumber),
                optionalLong(hazard, "denials"));
    }

    private static SelfState readSelf(JsonObject json, int lineNumber) throws IOException {
        return new SelfState(
                number(json, "health", lineNumber).floatValue(),
                integer(json, "food", lineNumber),
                number(json, "x", lineNumber).doubleValue(),
                number(json, "y", lineNumber).doubleValue(),
                number(json, "z", lineNumber).doubleValue(),
                number(json, "velocity_x", lineNumber).doubleValue(),
                number(json, "velocity_y", lineNumber).doubleValue(),
                number(json, "velocity_z", lineNumber).doubleValue(),
                number(json, "yaw", lineNumber).floatValue(),
                number(json, "pitch", lineNumber).floatValue(),
                bool(json, "on_ground", lineNumber),
                bool(json, "sprinting", lineNumber),
                bool(json, "sneaking", lineNumber),
                bool(json, "using_item", lineNumber),
                integer(json, "item_use_ticks", lineNumber),
                bool(json, "hand_swinging", lineNumber),
                bool(json, "gliding", lineNumber),
                number(json, "attack_cooldown", lineNumber).floatValue(),
                string(json, "held_item", lineNumber),
                integer(json, "selected_slot", lineNumber),
                number(json, "absorption", lineNumber).floatValue(),
                integer(json, "air_ticks", lineNumber),
                string(json, "off_hand_item", lineNumber),
                strings(json, "hotbar", SelfState.HOTBAR_SIZE, lineNumber),
                optionalStrings(json, "hotbar_enchantments", SelfState.HOTBAR_SIZE, lineNumber),
                strings(json, "armor", SelfState.ARMOR_SIZE, lineNumber),
                effects(json, "effects", lineNumber));
    }

    private static OpponentState readOpponent(JsonObject json, int lineNumber)
            throws IOException {
        return new OpponentState(
                bool(json, "present", lineNumber),
                number(json, "relative_x", lineNumber).doubleValue(),
                number(json, "relative_y", lineNumber).doubleValue(),
                number(json, "relative_z", lineNumber).doubleValue(),
                number(json, "relative_velocity_x", lineNumber).doubleValue(),
                number(json, "relative_velocity_y", lineNumber).doubleValue(),
                number(json, "relative_velocity_z", lineNumber).doubleValue(),
                number(json, "distance", lineNumber).doubleValue(),
                number(json, "yaw_error", lineNumber).floatValue(),
                number(json, "pitch_error", lineNumber).floatValue(),
                number(json, "health", lineNumber).floatValue(),
                string(json, "held_item", lineNumber),
                bool(json, "blocking", lineNumber),
                bool(json, "sprinting", lineNumber),
                bool(json, "on_ground", lineNumber),
                string(json, "off_hand_item", lineNumber),
                number(json, "absorption", lineNumber).floatValue(),
                bool(json, "using_item", lineNumber),
                integer(json, "item_use_ticks", lineNumber),
                integer(json, "regen_ticks", lineNumber),
                effects(json, "effects", lineNumber));
    }

    private static CombatAction readAction(JsonObject json, int lineNumber)
            throws IOException {
        return new CombatAction(
                bool(json, "forward", lineNumber),
                bool(json, "backward", lineNumber),
                bool(json, "left", lineNumber),
                bool(json, "right", lineNumber),
                bool(json, "jump", lineNumber),
                bool(json, "sneak", lineNumber),
                bool(json, "sprint", lineNumber),
                bool(json, "attack", lineNumber),
                bool(json, "use", lineNumber),
                bool(json, "release", lineNumber),
                bool(json, "clear_use", lineNumber),
                bool(json, "swing", lineNumber),
                bool(json, "inventory", lineNumber),
                bool(json, "glide", lineNumber),
                integer(json, "hotbar_slot", lineNumber));
    }

    private static List<String> strings(JsonObject json, String key, int expected,
                                        int lineNumber) throws IOException {
        JsonArray array = array(json, key, lineNumber);
        if (array.size() != expected) {
            throw new IOException("line " + lineNumber + ": '" + key + "' must hold "
                    + expected + " entries, got " + array.size());
        }
        List<String> values = new ArrayList<>(expected);
        for (JsonElement entry : array) {
            if (!entry.isJsonPrimitive() || !entry.getAsJsonPrimitive().isString()) {
                throw new IOException("line " + lineNumber + ": '" + key
                        + "' must contain strings");
            }
            values.add(entry.getAsString());
        }
        return values;
    }

    /** Recordings made before the field existed read as empty, not as an error. */
    private static List<String> optionalStrings(JsonObject json, String key, int expected,
                                                int lineNumber) throws IOException {
        if (!json.has(key)) {
            return java.util.Collections.nCopies(expected, "");
        }
        return strings(json, key, expected, lineNumber);
    }

    private static List<EffectState> effects(JsonObject json, String key, int lineNumber)
            throws IOException {
        JsonArray array = array(json, key, lineNumber);
        List<EffectState> effects = new ArrayList<>(array.size());
        for (JsonElement entry : array) {
            if (!entry.isJsonObject()) {
                throw new IOException("line " + lineNumber + ": '" + key
                        + "' must contain objects");
            }
            JsonObject effect = entry.getAsJsonObject();
            effects.add(new EffectState(
                    string(effect, "id", lineNumber),
                    integer(effect, "amplifier", lineNumber),
                    integer(effect, "duration_ticks", lineNumber)));
        }
        return effects;
    }

    private static List<DamageState> damage(JsonObject json, String key, int lineNumber)
            throws IOException {
        JsonArray array = array(json, key, lineNumber);
        List<DamageState> damage = new ArrayList<>(array.size());
        for (JsonElement entry : array) {
            if (!entry.isJsonObject()) {
                throw new IOException("line " + lineNumber + ": '" + key
                        + "' must contain objects");
            }
            JsonObject event = entry.getAsJsonObject();
            damage.add(new DamageState(
                    string(event, "attacker", lineNumber),
                    string(event, "victim", lineNumber),
                    number(event, "amount", lineNumber).floatValue(),
                    number(event, "base_amount", lineNumber).floatValue(),
                    bool(event, "blocked", lineNumber),
                    string(event, "type", lineNumber)));
        }
        return damage;
    }

    private static JsonArray array(JsonObject json, String key, int lineNumber)
            throws IOException {
        JsonElement element = json.get(key);
        if (element == null || !element.isJsonArray()) {
            throw new IOException("line " + lineNumber + ": missing array '" + key + "'");
        }
        return element.getAsJsonArray();
    }

    private static JsonObject object(JsonObject json, String key, int lineNumber)
            throws IOException {
        JsonElement element = json.get(key);
        if (element == null || !element.isJsonObject()) {
            throw new IOException("line " + lineNumber + ": missing object '" + key + "'");
        }
        return element.getAsJsonObject();
    }

    private static String string(JsonObject json, String key, int lineNumber)
            throws IOException {
        JsonElement element = json.get(key);
        if (element == null || !element.isJsonPrimitive()
                || !element.getAsJsonPrimitive().isString()) {
            throw new IOException("line " + lineNumber + ": missing string '" + key + "'");
        }
        return element.getAsString();
    }

    private static int integer(JsonObject json, String key, int lineNumber)
            throws IOException {
        return number(json, key, lineNumber).intValue();
    }

    private static long longValue(JsonObject json, String key, int lineNumber)
            throws IOException {
        return number(json, key, lineNumber).longValue();
    }

    /** A field added after v3 shipped: absent means the controller never denied. */
    private static long optionalLong(JsonObject json, String key) {
        JsonElement element = json.get(key);
        if (element == null || !element.isJsonPrimitive()
                || !element.getAsJsonPrimitive().isNumber()) {
            return 0L;
        }
        return element.getAsLong();
    }

    private static boolean bool(JsonObject json, String key, int lineNumber)
            throws IOException {
        JsonElement element = json.get(key);
        if (element == null || !element.isJsonPrimitive()
                || !element.getAsJsonPrimitive().isBoolean()) {
            throw new IOException("line " + lineNumber + ": missing boolean '" + key + "'");
        }
        return element.getAsBoolean();
    }

    private static Number number(JsonObject json, String key, int lineNumber)
            throws IOException {
        JsonElement element = json.get(key);
        if (element == null || !element.isJsonPrimitive()
                || !element.getAsJsonPrimitive().isNumber()) {
            throw new IOException("line " + lineNumber + ": missing number '" + key + "'");
        }
        return element.getAsNumber();
    }
}
