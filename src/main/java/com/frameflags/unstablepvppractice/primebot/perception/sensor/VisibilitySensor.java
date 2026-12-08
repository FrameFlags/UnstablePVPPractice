package com.frameflags.unstablepvppractice.primebot.perception.sensor;

import net.minecraft.entity.Entity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.world.World;
import com.frameflags.unstablepvppractice.primebot.bot.PrimeBotPlayerEntity;
import com.frameflags.unstablepvppractice.primebot.perception.spatial.DistanceMath;
import com.frameflags.unstablepvppractice.primebot.perception.spatial.RaycastUtil;
import com.frameflags.unstablepvppractice.primebot.perception.spatial.VisibilityStatus;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Sensor responsible for evaluating visual line of sight and occlusion against world geometry.
 */
public final class VisibilitySensor {

    public static final double DEFAULT_MAX_VISUAL_DISTANCE = 48.0;

    private final double maxVisualDistance;
    private final Map<Integer, CachedVisibility> cache = new ConcurrentHashMap<>();

    private record CachedVisibility(VisibilityStatus status, long tick) {}

    public VisibilitySensor() {
        this(DEFAULT_MAX_VISUAL_DISTANCE);
    }

    public VisibilitySensor(double maxVisualDistance) {
        this.maxVisualDistance = maxVisualDistance;
    }

    /**
     * Determines visibility of target from bot, utilizing per-tick raycast caching.
     */
    public VisibilityStatus checkVisibility(World world, PrimeBotPlayerEntity bot, Entity target, long currentTick) {
        if (world == null || bot == null || target == null || !target.isAlive()) {
            return VisibilityStatus.INVALID;
        }

        ServerPlayerEntity entity = bot.getEntity();
        if (entity == null) {
            return VisibilityStatus.INVALID;
        }

        if (entity == target) {
            return VisibilityStatus.VISIBLE;
        }

        // Range check
        double distSq = DistanceMath.squaredDistance3D(entity.getEyePos(), target.getEyePos());
        if (distSq > maxVisualDistance * maxVisualDistance) {
            return VisibilityStatus.OUT_OF_RANGE;
        }

        // Cache lookup
        CachedVisibility cached = cache.get(target.getId());
        if (cached != null && cached.tick() == currentTick) {
            return cached.status();
        }

        // Raycast evaluation
        boolean canSee = RaycastUtil.canSeeEntity(world, entity, target);
        VisibilityStatus status = canSee ? VisibilityStatus.VISIBLE : VisibilityStatus.OCCLUDED;

        cache.put(target.getId(), new CachedVisibility(status, currentTick));
        return status;
    }

    /**
     * Clears cache entries older than the current tick.
     */
    public void purgeOldCache(long currentTick) {
        cache.values().removeIf(c -> currentTick - c.tick() > 2);
    }

    public void clear() {
        cache.clear();
    }
}
