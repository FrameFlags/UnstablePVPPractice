package com.frameflags.unstablepvppractice;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.PersistentState;
import net.minecraft.world.PersistentStateManager;

import java.util.UUID;

/**
 * Durable home for paused practice matches. One entry per player, written to
 * the overworld's data folder through vanilla's save lifecycle.
 *
 * <p>{@code markDirty()} only schedules a save; durability comes from the
 * normal world save. Entries are therefore written on every meaningful state
 * change, not just on disconnect.</p>
 */
public final class PracticeSessionStore extends PersistentState {
    public static final String ID = "unstablepvppractice";

    private NbtCompound sessions = new NbtCompound();

    private static PracticeSessionStore fromNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup registries) {
        PracticeSessionStore store = new PracticeSessionStore();
        store.sessions = nbt.getCompound("sessions");
        return store;
    }

    public static PracticeSessionStore get(MinecraftServer server) {
        PersistentStateManager manager = server.getOverworld().getPersistentStateManager();
        return manager.getOrCreate(new PersistentState.Type<>(
                PracticeSessionStore::new, PracticeSessionStore::fromNbt, null), ID);
    }

    @Override
    public NbtCompound writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup registryLookup) {
        nbt.put("sessions", sessions);
        return nbt;
    }

    /** The saved match for this player, or null. */
    public NbtCompound get(UUID playerId) {
        String key = playerId.toString();
        return sessions.contains(key) ? sessions.getCompound(key) : null;
    }

    public void put(UUID playerId, NbtCompound snapshot) {
        sessions.put(playerId.toString(), snapshot);
        markDirty();
    }

    public void remove(UUID playerId) {
        String key = playerId.toString();
        if (sessions.contains(key)) {
            sessions.remove(key);
            markDirty();
        }
    }
}
