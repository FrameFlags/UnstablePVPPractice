package com.frameflags.unstablepvppractice;

/** Fight modes (bot counts) available for each fight type. */
public enum FightMode {
    ONE_V_ONE("1v1", 1),
    ONE_V_TEN("1v10", 10),
    ONE_V_HUNDRED("1v100", 100),
    ONE_V_THOUSAND("1v1000 Final", 1000);

    public final String displayName;
    public final int botCount;

    FightMode(String displayName, int botCount) {
        this.displayName = displayName;
        this.botCount = botCount;
    }

    public static FightMode fromId(int id) {
        FightMode[] vals = values();
        int idx = id - 1;
        if (idx < 0 || idx >= vals.length) return ONE_V_ONE;
        return vals[idx];
    }
}
