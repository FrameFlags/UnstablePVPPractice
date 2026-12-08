package com.frameflags.unstablepvppractice.primebot.navigation;

/**
 * What the navigation controller is doing this tick.
 *
 * <p>{@link #SUSPENDED} is distinct from {@link #IDLE}: idle means there is no
 * route and the controller owns no movement; suspended means another system
 * (the mace opener, a glide, death) owns movement and navigation must not
 * write inputs at all.
 */
public enum NavigationStatus {

    /** No target, no search, no movement writes. */
    IDLE,

    /** A target exists; the solver is spending its per-tick node budget. */
    SEARCHING,

    /** A complete route exists and the controller is following waypoints. */
    FOLLOWING,

    /** The last search failed; waiting out the retry cooldown. */
    COOLDOWN,

    /** Another system owns movement; navigation holds its target untouched. */
    SUSPENDED
}
