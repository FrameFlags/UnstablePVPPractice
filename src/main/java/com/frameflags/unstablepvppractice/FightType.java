package com.frameflags.unstablepvppractice;

/** Practice/fight types available in the mod. */
public enum FightType {
    NETH_POT("NethPot", "Netherite pot PvP - SMP/NethPot practice.", "nethpot", "nethpot");

    public final String displayName;
    public final String description;
    /** Default player kit id for this practice. */
    public final String defaultKitId;
    /** Default bot kit id for this practice. */
    public final String botKitId;

    FightType(String displayName, String description, String defaultKitId, String botKitId) {
        this.displayName = displayName;
        this.description = description;
        this.defaultKitId = defaultKitId;
        this.botKitId = botKitId;
    }

    public static FightType fromId(int id) {
        return NETH_POT;
    }

    public String[] allowedKitIds() {
        return new String[]{"nethpot", "smp", "diamondpot", "crystal"};
    }
}
