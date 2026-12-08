package com.frameflags.unstablepvppractice.primebot.policy;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Frozen behavior-cloning network and its input contract.
 *
 * <p>The artifact is produced by {@code tools/ml/bc.py}. A loader that tolerates
 * a mismatch is worse than a crash: feeding shifted columns to the network
 * still returns confident numbers. Every structural field is therefore checked
 * against the bundled {@code schema.json}, and the goldens pin the numeric
 * output.
 */
public final class PolicyModel {

    public static final String MAGIC = "PBPOLCY1";
    private static final int VERSION = 1;
    private static final String FORMAT = "PBPOLICY";
    private static final int HIDDEN = 64;
    private static final int WINDOW = 8;
    private static final int MOVES = 7;
    private static final int HOTBAR = 10;

    private final PolicyFeatures features;
    private final String schemaHash;
    private final int featureCount;
    private final boolean[] normalized;
    private final float[] mean;
    private final float[] std;
    private final float[] w1;
    private final float[] b1;
    private final float[] w2;
    private final float[] b2;
    private final float[] wm;
    private final float[] bm;
    private final float[] wa;
    private final float[] ba;
    private final float[] wu;
    private final float[] bu;
    private final float[] wh;
    private final float[] bh;
    private final float[] moveThresholds;
    private final float attackThreshold;
    private final float useThreshold;

    private PolicyModel(PolicyFeatures features, String schemaHash, int featureCount,
                        boolean[] normalized, float[] mean, float[] std,
                        Map<String, float[]> arrays,
                        float[] moveThresholds, float attackThreshold,
                        float useThreshold) {
        this.features = features;
        this.schemaHash = schemaHash;
        this.featureCount = featureCount;
        this.normalized = normalized;
        this.mean = mean;
        this.std = std;
        this.w1 = arrays.get("W1");
        this.b1 = arrays.get("b1");
        this.w2 = arrays.get("W2");
        this.b2 = arrays.get("b2");
        this.wm = arrays.get("Wm");
        this.bm = arrays.get("bm");
        this.wa = arrays.get("Wa");
        this.ba = arrays.get("ba");
        this.wu = arrays.get("Wu");
        this.bu = arrays.get("bu");
        this.wh = arrays.get("Wh");
        this.bh = arrays.get("bh");
        this.moveThresholds = moveThresholds;
        this.attackThreshold = attackThreshold;
        this.useThreshold = useThreshold;
    }

    public static PolicyModel load(byte[] policy, byte[] schemaJsonBytes) {
        Objects.requireNonNull(policy, "policy");
        Objects.requireNonNull(schemaJsonBytes, "schemaJsonBytes");
        JsonObject schema = JsonParser.parseString(
                new String(schemaJsonBytes, StandardCharsets.UTF_8)).getAsJsonObject();

        JsonArray vocabJson = schema.getAsJsonArray("item_vocab");
        List<String> vocab = new ArrayList<>(vocabJson.size());
        for (int i = 0; i < vocabJson.size(); i++) {
            vocab.add(vocabJson.get(i).getAsString());
        }
        PolicyFeatures features = new PolicyFeatures(vocab);

        try {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(policy));
            byte[] magic = in.readNBytes(MAGIC.length());
            if (!MAGIC.contentEquals(new String(magic, StandardCharsets.US_ASCII))) {
                throw new IllegalArgumentException("not a PrimeBot policy artifact");
            }
            int metaLength = Integer.reverseBytes(in.readInt());
            if (metaLength <= 0 || metaLength > policy.length) {
                throw new IllegalArgumentException(
                        "policy metadata length is invalid: " + metaLength);
            }
            byte[] metaBytes = in.readNBytes(metaLength);
            if (metaBytes.length != metaLength) {
                throw new IllegalArgumentException("policy metadata is truncated");
            }
            JsonObject meta = JsonParser.parseString(
                    new String(metaBytes, StandardCharsets.UTF_8)).getAsJsonObject();

            require(FORMAT.equals(string(meta, "format")), "policy format mismatch");
            require(meta.get("version").getAsInt() == VERSION,
                    "policy version mismatch");
            require(meta.get("window").getAsInt() == WINDOW, "policy window mismatch");
            int featureCount = meta.get("feature_count").getAsInt();
            require(featureCount == features.featureCount(),
                    "policy feature count " + featureCount + " != encoder "
                            + features.featureCount());
            JsonArray hidden = meta.getAsJsonArray("hidden");
            require(hidden.size() == 2
                            && hidden.get(0).getAsInt() == HIDDEN
                            && hidden.get(1).getAsInt() == HIDDEN,
                    "policy hidden layers must be 64x64");

            String schemaHash = string(meta, "schema_hash");
            require(schemaHash.equals(string(schema, "schema_hash")),
                    "policy and schema hashes differ");
            require(schema.get("schema_version").getAsInt() == 1,
                    "schema version mismatch");
            require(schema.get("window").getAsInt() == WINDOW, "schema window mismatch");
            require(schema.get("feature_count").getAsInt() == featureCount,
                    "schema feature count mismatch");
            require(schema.getAsJsonArray("frame_features").size()
                            == PolicyFeatures.FRAME_FEATURES,
                    "schema frame layout mismatch");
            require(schema.getAsJsonArray("snapshot_features").size()
                            == PolicyFeatures.SNAPSHOT_BLOCKS * vocab.size(),
                    "schema snapshot layout mismatch");

            Map<String, float[]> arrays = new LinkedHashMap<>();
            JsonArray specs = meta.getAsJsonArray("arrays");
            for (int i = 0; i < specs.size(); i++) {
                JsonObject spec = specs.get(i).getAsJsonObject();
                String name = string(spec, "name");
                JsonArray shape = spec.getAsJsonArray("shape");
                int count = 1;
                for (int d = 0; d < shape.size(); d++) {
                    count *= shape.get(d).getAsInt();
                }
                arrays.put(name, readFloats(in, count));
            }
            require(in.available() == 0, "policy has trailing bytes");

            expect(arrays, "W1", featureCount * HIDDEN);
            expect(arrays, "b1", HIDDEN);
            expect(arrays, "W2", HIDDEN * HIDDEN);
            expect(arrays, "b2", HIDDEN);
            expect(arrays, "Wm", HIDDEN * MOVES);
            expect(arrays, "bm", MOVES);
            expect(arrays, "Wa", HIDDEN);
            expect(arrays, "ba", 1);
            expect(arrays, "Wu", HIDDEN);
            expect(arrays, "bu", 1);
            expect(arrays, "Wh", HIDDEN * HOTBAR);
            expect(arrays, "bh", HOTBAR);

            JsonArray normalizedJson = schema.getAsJsonArray("normalized");
            require(normalizedJson.size() == featureCount,
                    "schema normalization mask length mismatch");
            boolean[] normalized = new boolean[featureCount];
            int numeric = 0;
            for (int i = 0; i < featureCount; i++) {
                normalized[i] = normalizedJson.get(i).getAsBoolean();
                if (normalized[i]) {
                    numeric++;
                }
            }
            float[] mean = arrays.get("mean");
            float[] std = arrays.get("std");
            require(mean.length == numeric && std.length == numeric,
                    "normalization stats do not match the numeric columns");
            for (float value : std) {
                require(value > 0.0f, "normalization std must be positive");
            }

            JsonObject heads = meta.getAsJsonObject("heads");
            JsonArray thresholds = heads.getAsJsonObject("move")
                    .getAsJsonArray("thresholds");
            require(thresholds.size() == MOVES, "move thresholds mismatch");
            float[] moveThresholds = new float[MOVES];
            for (int i = 0; i < MOVES; i++) {
                moveThresholds[i] = thresholds.get(i).getAsFloat();
            }
            float attackThreshold = heads.getAsJsonObject("attack")
                    .get("threshold").getAsFloat();
            float useThreshold = heads.getAsJsonObject("use")
                    .get("threshold").getAsFloat();

            return new PolicyModel(features, schemaHash, featureCount, normalized,
                    mean, std, arrays, moveThresholds, attackThreshold, useThreshold);
        } catch (IOException e) {
            throw new IllegalArgumentException("could not read policy artifact", e);
        }
    }

    public PolicyFeatures features() {
        return features;
    }

    public int featureCount() {
        return featureCount;
    }

    public String schemaHash() {
        return schemaHash;
    }

    public Output predict(float[] rawFeatures) {
        if (rawFeatures.length != featureCount) {
            throw new IllegalArgumentException(
                    "expected " + featureCount + " features, got "
                            + rawFeatures.length);
        }
        float[] x = rawFeatures.clone();
        int cursor = 0;
        for (int i = 0; i < featureCount; i++) {
            if (normalized[i]) {
                x[i] = (x[i] - mean[cursor]) / std[cursor];
                cursor++;
            }
        }

        float[] h1 = new float[HIDDEN];
        for (int out = 0; out < HIDDEN; out++) {
            float sum = b1[out];
            for (int in = 0; in < featureCount; in++) {
                sum += x[in] * w1[in * HIDDEN + out];
            }
            h1[out] = Math.max(sum, 0.0f);
        }
        float[] h2 = new float[HIDDEN];
        for (int out = 0; out < HIDDEN; out++) {
            float sum = b2[out];
            for (int in = 0; in < HIDDEN; in++) {
                sum += h1[in] * w2[in * HIDDEN + out];
            }
            h2[out] = Math.max(sum, 0.0f);
        }

        float[] move = new float[MOVES];
        for (int i = 0; i < MOVES; i++) {
            move[i] = sigmoid(dot(h2, wm, i, MOVES) + bm[i]);
        }
        float attack = sigmoid(dot(h2, wa, 0, 1) + ba[0]);
        float use = sigmoid(dot(h2, wu, 0, 1) + bu[0]);
        float[] hotbar = softmax(h2, wh, bh);

        int hotbarSlot = 0;
        for (int i = 1; i < HOTBAR; i++) {
            if (hotbar[i] > hotbar[hotbarSlot]) {
                hotbarSlot = i;
            }
        }
        if (hotbarSlot == 0) {
            hotbarSlot = -1;
        }

        boolean[] moveFlags = new boolean[MOVES];
        for (int i = 0; i < MOVES; i++) {
            moveFlags[i] = move[i] >= moveThresholds[i];
        }
        return new Output(move, moveFlags, attack, attack >= attackThreshold,
                use, use >= useThreshold, hotbar, hotbarSlot);
    }

    private static float dot(float[] hidden, float[] weights, int column, int columns) {
        float sum = 0.0f;
        for (int in = 0; in < HIDDEN; in++) {
            sum += hidden[in] * weights[in * columns + column];
        }
        return sum;
    }

    private static float[] softmax(float[] hidden, float[] weights, float[] bias) {
        float[] logits = new float[HOTBAR];
        for (int i = 0; i < HOTBAR; i++) {
            logits[i] = dot(hidden, weights, i, HOTBAR) + bias[i];
        }
        float max = logits[0];
        for (float value : logits) {
            max = Math.max(max, value);
        }
        float total = 0.0f;
        for (int i = 0; i < HOTBAR; i++) {
            logits[i] = (float) Math.exp(logits[i] - max);
            total += logits[i];
        }
        for (int i = 0; i < HOTBAR; i++) {
            logits[i] /= total;
        }
        return logits;
    }

    private static float sigmoid(float value) {
        if (value >= 0.0f) {
            return (float) (1.0 / (1.0 + Math.exp(-value)));
        }
        double exp = Math.exp(value);
        return (float) (exp / (1.0 + exp));
    }

    private static float[] readFloats(DataInputStream in, int count) throws IOException {
        float[] out = new float[count];
        for (int i = 0; i < count; i++) {
            out[i] = Float.intBitsToFloat(Integer.reverseBytes(in.readInt()));
        }
        return out;
    }

    private static void expect(Map<String, float[]> arrays, String name, int count) {
        float[] array = arrays.get(name);
        require(array != null, "policy is missing " + name);
        require(array.length == count,
                name + " holds " + array.length + " values, expected " + count);
    }

    private static String string(JsonObject object, String key) {
        require(object.has(key), "missing policy field " + key);
        return object.get(key).getAsString();
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }

    /**
     * One decision. Probabilities are kept so a caller can log or blend them;
     * the booleans already apply the thresholds frozen in the artifact.
     */
    public record Output(
            float[] moveProbabilities,
            boolean[] moveFlags,
            float attackProbability,
            boolean attack,
            float useProbability,
            boolean use,
            float[] hotbarProbabilities,
            int hotbarSlot) {

        public Output {
            moveProbabilities = moveProbabilities.clone();
            moveFlags = moveFlags.clone();
            hotbarProbabilities = hotbarProbabilities.clone();
        }

        @Override
        public float[] moveProbabilities() {
            return moveProbabilities.clone();
        }

        @Override
        public boolean[] moveFlags() {
            return moveFlags.clone();
        }

        @Override
        public float[] hotbarProbabilities() {
            return hotbarProbabilities.clone();
        }
    }
}
