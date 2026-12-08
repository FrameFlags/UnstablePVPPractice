package com.frameflags.unstablepvppractice.primebot.tuning;

import net.fabricmc.loader.api.FabricLoader;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Persistent store for kits captured with {@code /pb save_kit}.
 *
 * <p>Files live under {@code config/primebot/kits/<id>.json} and use the same
 * schema as datapack kits, so {@code /reload} can hand them back to
 * {@link KitParser}. Saved kits load after the code built-ins but before the
 * datapack overlay: a datapack kit with the same id always wins.
 *
 * <p>A broken saved file is skipped with a warning. It must never prevent the
 * server from starting or replace an unrelated kit.
 */
public final class SavedKitStore {

    private static final Logger LOGGER = LoggerFactory.getLogger("primebot");
    private static final Pattern SAVED_ID = Pattern.compile("[a-z0-9_-]{1,48}");
    private static final int MAX_SLUG_LENGTH = 48;

    private final Path directory;

    public SavedKitStore(Path directory) {
        this.directory = Objects.requireNonNull(directory, "directory").toAbsolutePath().normalize();
    }

    public static SavedKitStore defaultStore() {
        return new SavedKitStore(FabricLoader.getInstance().getConfigDir()
                .resolve("primebot")
                .resolve("kits"));
    }

    public Path directory() {
        return directory;
    }

    /**
     * Reads every valid kit file. Ordering is by filename so a reload is
     * deterministic and a duplicate id cannot depend on directory order.
     */
    public Map<String, KitDefinition> load() {
        if (!Files.isDirectory(directory)) {
            return Map.of();
        }

        List<Path> files;
        try (Stream<Path> stream = Files.list(directory)) {
            files = stream
                    .filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".json"))
                    .sorted(Comparator.comparing(path -> path.getFileName().toString()))
                    .toList();
        } catch (IOException e) {
            LOGGER.warn("[PrimeBot] could not list saved kits in {}: {}", directory, e.getMessage());
            return Map.of();
        }

        Map<String, KitDefinition> out = new LinkedHashMap<>();
        for (Path file : files) {
            String filename = file.getFileName().toString();
            String id = filename.substring(0, filename.length() - ".json".length());
            if (!SAVED_ID.matcher(id).matches()) {
                LOGGER.warn("[PrimeBot] saved kit '{}' has an invalid id, skipping", filename);
                continue;
            }
            try {
                String json = Files.readString(file, StandardCharsets.UTF_8);
                out.put(id, KitParser.parse(id, json));
            } catch (IOException | TuningValidationException | RuntimeException e) {
                LOGGER.warn("[PrimeBot] saved kit '{}' rejected: {}", filename, e.getMessage());
            }
        }
        return out;
    }

    /**
     * Writes atomically so a crash mid-save cannot leave a truncated kit that
     * the next reload would silently drop.
     */
    public void save(KitDefinition kit) throws IOException {
        Objects.requireNonNull(kit, "kit");
        Path target = fileFor(kit.id()).orElseThrow(() ->
                new IllegalArgumentException("invalid saved kit id: " + kit.id()));

        Files.createDirectories(directory);
        Path temp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.writeString(temp, KitWriter.write(kit), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        try {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public boolean exists(String id) {
        return fileFor(id).map(path -> Files.isRegularFile(path)).orElse(false);
    }

    public Optional<Path> fileFor(String id) {
        if (id == null || !SAVED_ID.matcher(id).matches()) {
            return Optional.empty();
        }
        return Optional.of(directory.resolve(id + ".json"));
    }

    /**
     * Lowercase slug with runs of unsupported characters collapsed to one
     * underscore. Only {@code [a-z0-9_-]} survives, which keeps the id safe as
     * a filename and inside the datapack id grammar.
     */
    public static String slugify(String name) {
        if (name == null) {
            return "";
        }

        String lower = name.toLowerCase(Locale.ROOT);
        StringBuilder out = new StringBuilder(Math.min(lower.length(), MAX_SLUG_LENGTH));
        boolean pendingSeparator = false;

        for (int i = 0; i < lower.length() && out.length() < MAX_SLUG_LENGTH; i++) {
            char c = lower.charAt(i);
            boolean allowed = (c >= 'a' && c <= 'z')
                    || (c >= '0' && c <= '9')
                    || c == '_'
                    || c == '-';
            if (allowed) {
                if (pendingSeparator && out.length() > 0 && out.length() < MAX_SLUG_LENGTH) {
                    out.append('_');
                }
                pendingSeparator = false;
                out.append(c);
            } else {
                pendingSeparator = true;
            }
        }

        int start = 0;
        int end = out.length();
        while (start < end && (out.charAt(start) == '_' || out.charAt(start) == '-')) {
            start++;
        }
        while (end > start && (out.charAt(end - 1) == '_' || out.charAt(end - 1) == '-')) {
            end--;
        }
        return out.substring(start, end);
    }
}
