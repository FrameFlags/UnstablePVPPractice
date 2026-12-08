package com.frameflags.unstablepvppractice.primebot.perception.tracking;

import net.minecraft.util.math.Vec3d;
import com.frameflags.unstablepvppractice.primebot.perception.spatial.VisibilityStatus;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Registry and lifecycle manager for tracked entities observed by PrimeBot.
 * Handles continuous track creation, kinematic updates, staleness purging, and spatial indexing.
 */
public final class EntityTracker {

    public static final long DEFAULT_STALE_TICKS = 40L; // 2 seconds

    private final Map<Integer, TrackedEntity> trackedById = new ConcurrentHashMap<>();
    private final Map<UUID, TrackedEntity> trackedByUuid = new ConcurrentHashMap<>();

    /**
     * Updates an existing track or instantiates a new {@link TrackedEntity} if first observed.
     */
    public TrackedEntity trackOrUpdate(
            int entityId,
            UUID uuid,
            String entityType,
            Vec3d currentPos,
            Vec3d rawVel,
            long tick,
            VisibilityStatus visibility) {

        TrackedEntity tracked = trackedById.get(entityId);
        if (tracked == null && uuid != null) {
            tracked = trackedByUuid.get(uuid);
        }

        if (tracked == null) {
            tracked = new TrackedEntity(entityId, uuid, entityType, currentPos, rawVel, tick);
            trackedById.put(entityId, tracked);
            if (uuid != null) {
                trackedByUuid.put(uuid, tracked);
            }
        } else {
            // Update entity ID if reassigned
            if (tracked.getEntityId() != entityId) {
                trackedById.remove(tracked.getEntityId());
                trackedById.put(entityId, tracked);
            }
            tracked.update(currentPos, rawVel, tick, visibility);
        }

        return tracked;
    }

    public Optional<TrackedEntity> get(int entityId) {
        return Optional.ofNullable(trackedById.get(entityId));
    }

    public Optional<TrackedEntity> getByUuid(UUID uuid) {
        if (uuid == null) return Optional.empty();
        return Optional.ofNullable(trackedByUuid.get(uuid));
    }

    public boolean isTracked(int entityId) {
        return trackedById.containsKey(entityId);
    }

    public void remove(int entityId) {
        TrackedEntity removed = trackedById.remove(entityId);
        if (removed != null && removed.getUuid() != null) {
            trackedByUuid.remove(removed.getUuid());
        }
    }

    public void purgeStale(long currentTick, long maxStaleTicks) {
        trackedById.values().removeIf(tracked -> {
            if (tracked.isStale(currentTick, maxStaleTicks)) {
                if (tracked.getUuid() != null) {
                    trackedByUuid.remove(tracked.getUuid());
                }
                return true;
            }
            return false;
        });
    }

    public Collection<TrackedEntity> getAllTracked() {
        return Collections.unmodifiableCollection(trackedById.values());
    }

    public int getTrackedCount() {
        return trackedById.size();
    }

    public void clear() {
        trackedById.clear();
        trackedByUuid.clear();
    }
}
