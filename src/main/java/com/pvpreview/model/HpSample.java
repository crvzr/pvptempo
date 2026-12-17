package com.pvpreview.model;

/**
 * Periodic snapshot of HP and spacing for timeline sparkline rendering.
 */
public class HpSample {
    public long relMs;
    public Double selfHp;
    public Double oppHp;
    public Double distance;

    public HpSample() {
    }

    public HpSample(long relMs, Double selfHp, Double oppHp, Double distance) {
        this.relMs = relMs;
        this.selfHp = selfHp;
        this.oppHp = oppHp;
        this.distance = distance;
    }
}
