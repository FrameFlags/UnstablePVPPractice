package com.frameflags.unstablepvppractice.primebot.perception.tracking;

import net.minecraft.util.math.Vec3d;
import com.frameflags.unstablepvppractice.primebot.perception.filter.FilterState;
import com.frameflags.unstablepvppractice.primebot.perception.filter.KalmanFilter3D;
import com.frameflags.unstablepvppractice.primebot.perception.spatial.VisibilityStatus;

import java.util.*;

/**
 * Tracks the temporal and kinematic history of an individual entity across ticks.
 * Maintains a dedicated Kalman filter, position history ring buffer, and multi-signal velocity estimator.
 */
public final class TrackedEntity {

    public static final int HISTORY_CAPACITY = 20;

    public record HistoryEntry(Vec3d pos, Vec3d rawVel, long tick) {}

    private final int entityId;
    private final UUID uuid;
    private final String entityType;
    private final KalmanFilter3D filter;
    private final Deque<HistoryEntry> history = new ArrayDeque<>(HISTORY_CAPACITY);

    private Vec3d lastObservedPos;
    private Vec3d lastObservedVel;
    private VelocityEstimator.VelocityReport lastVelocityReport;
    private VisibilityStatus lastVisibility = VisibilityStatus.VISIBLE;
    private final long firstSeenTick;
    private long lastSeenTick;
    private long lastVisibleTick;
    private boolean active = true;

    public TrackedEntity(int entityId, UUID uuid, String entityType, Vec3d initialPos, Vec3d initialVel, long tick) {
        this.entityId = entityId;
        this.uuid = uuid;
        this.entityType = entityType != null ? entityType : "unknown";
        this.firstSeenTick = tick;
        this.lastSeenTick = tick;
        this.lastVisibleTick = tick;
        this.lastObservedPos = initialPos != null ? initialPos : Vec3d.ZERO;
        this.lastObservedVel = initialVel != null ? initialVel : Vec3d.ZERO;

        this.filter = new KalmanFilter3D();
        this.filter.reset(this.lastObservedPos, this.lastObservedVel, tick);

        this.history.addLast(new HistoryEntry(this.lastObservedPos, this.lastObservedVel, tick));
        this.lastVelocityReport = VelocityEstimator.estimate(
            this.lastObservedVel,
            this.lastObservedPos,
            this.lastObservedPos,
            1.0,
            this.filter.getState()
        );
    }

    /**
     * Updates tracked entity state with new observation from the current tick.
     */
    public void update(Vec3d currentPos, Vec3d rawVel, long tick, VisibilityStatus visibility) {
        Vec3d prevPos = this.lastObservedPos;
        double dt = Math.max(1.0, tick - this.lastSeenTick);

        this.lastObservedPos = currentPos != null ? currentPos : Vec3d.ZERO;
        this.lastObservedVel = rawVel != null ? rawVel : Vec3d.ZERO;
        this.lastSeenTick = tick;
        this.lastVisibility = visibility != null ? visibility : VisibilityStatus.VISIBLE;

        if (this.lastVisibility == VisibilityStatus.VISIBLE) {
            this.lastVisibleTick = tick;
        }

        // Update Kalman filter
        this.filter.update(this.lastObservedPos, tick);
        FilterState fState = this.filter.getState();

        // Multi-signal velocity synthesis
        this.lastVelocityReport = VelocityEstimator.estimate(
            this.lastObservedVel,
            prevPos,
            this.lastObservedPos,
            dt,
            fState
        );

        // Append to history buffer
        if (this.history.size() >= HISTORY_CAPACITY) {
            this.history.removeFirst();
        }
        this.history.addLast(new HistoryEntry(this.lastObservedPos, this.lastObservedVel, tick));
    }

    /**
     * Predicts future position ahead by specified delta ticks using filtered kinematics.
     */
    public Vec3d predictPosition(double deltaTicks) {
        if (deltaTicks <= 0.0) return this.lastObservedPos;
        return this.lastObservedPos.add(this.getAuthoritativeVelocity().multiply(deltaTicks));
    }

    public int getEntityId() {
        return entityId;
    }

    public UUID getUuid() {
        return uuid;
    }

    public String getEntityType() {
        return entityType;
    }

    public Vec3d getLastObservedPos() {
        return lastObservedPos;
    }

    public Vec3d getLastObservedVel() {
        return lastObservedVel;
    }

    public Vec3d getEstimatedVelocity() {
        return lastVelocityReport != null ? lastVelocityReport.authoritativeVelocity() : lastObservedVel;
    }

    public Vec3d getAuthoritativeVelocity() {
        return getEstimatedVelocity();
    }

    public VelocityEstimator.VelocityReport getLastVelocityReport() {
        return lastVelocityReport;
    }

    public FilterState getFilterState() {
        return filter.getState();
    }

    public VisibilityStatus getLastVisibility() {
        return lastVisibility;
    }

    public long getFirstSeenTick() {
        return firstSeenTick;
    }

    public long getLastSeenTick() {
        return lastSeenTick;
    }

    public long getLastVisibleTick() {
        return lastVisibleTick;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public boolean isStale(long currentTick, long maxStaleTicks) {
        return (currentTick - lastSeenTick) > maxStaleTicks;
    }

    public List<HistoryEntry> getHistory() {
        return List.copyOf(history);
    }
}
