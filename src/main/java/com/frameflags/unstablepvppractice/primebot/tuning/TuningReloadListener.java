package com.frameflags.unstablepvppractice.primebot.tuning;

import net.fabricmc.fabric.api.resource.IdentifiableResourceReloadListener;

import net.minecraft.resource.ResourceManager;
import net.minecraft.resource.SynchronousResourceReloader;
import net.minecraft.util.Identifier;

/**
 * Fabric bridge for {@link TuningLoader}.
 *
 * <p>Registered against server data, so a plain {@code /reload} is enough to
 * pick up a datapack edit. The listener is synchronous: the registry is fully
 * built before the server publishes it.
 */
public final class TuningReloadListener
        implements IdentifiableResourceReloadListener, SynchronousResourceReloader {

    public static final Identifier ID = Identifier.of("primebot", "tuning");

    private final TuningLoader loader;

    public TuningReloadListener(TuningLoader loader) {
        this.loader = loader;
    }

    @Override
    public Identifier getFabricId() {
        return ID;
    }

    @Override
    public void reload(ResourceManager manager) {
        TuningRegistry.install(loader.reload(manager));
    }
}
