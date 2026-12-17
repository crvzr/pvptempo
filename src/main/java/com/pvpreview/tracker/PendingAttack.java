package com.pvpreview.tracker;

/**
 * Represents a client-side attack swing awaiting server hit confirmation within a short window.
 */
public class PendingAttack {
    public final long attackEpochMs;
    public final long relMs;
    public final int targetEntityId; // -1 for air whiff
    public final String weaponId;
    public final double cooldownPct;
    public final Double distance;
    public final boolean sprinting;
    public final boolean critCondition;
    public final double fallHeight;
    public final boolean isMace;
    public final boolean isSpear;
    public final boolean isAxe;
    public final int targetHurtTimeAtSwing;
    public final Double targetHpAtSwing;
    public final boolean sprintResetRecent;
    public final boolean stunSlamFollowup;
    public final boolean targetBlockingAtSwing;

    public boolean resolved;

    public PendingAttack(long attackEpochMs, long relMs, int targetEntityId, String weaponId,
                         double cooldownPct, Double distance, boolean sprinting, boolean critCondition,
                         double fallHeight, boolean isMace, boolean isSpear, boolean isAxe,
                         int targetHurtTimeAtSwing, Double targetHpAtSwing, boolean sprintResetRecent,
                         boolean stunSlamFollowup, boolean targetBlockingAtSwing) {
        this.attackEpochMs = attackEpochMs;
        this.relMs = relMs;
        this.targetEntityId = targetEntityId;
        this.weaponId = weaponId;
        this.cooldownPct = cooldownPct;
        this.distance = distance;
        this.sprinting = sprinting;
        this.critCondition = critCondition;
        this.fallHeight = fallHeight;
        this.isMace = isMace;
        this.isSpear = isSpear;
        this.isAxe = isAxe;
        this.targetHurtTimeAtSwing = targetHurtTimeAtSwing;
        this.targetHpAtSwing = targetHpAtSwing;
        this.sprintResetRecent = sprintResetRecent;
        this.stunSlamFollowup = stunSlamFollowup;
        this.targetBlockingAtSwing = targetBlockingAtSwing;
    }
}
