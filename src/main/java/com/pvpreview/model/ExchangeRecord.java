package com.pvpreview.model;

/**
 * Discrete engagement / exchange inside a match (separated by >=2.0s of combat downtime).
 */
public class ExchangeRecord {
    public int index;
    public long startMs;
    public long endMs;
    public Boolean openingHitByUs; // null if unknown
    public int hitsDealt;
    public int hitsTaken;
    public Double damageDealt;
    public Double damageTaken;
    public String dominantStrafe; // LEFT, RIGHT, BALANCED, STATIONARY
    public Double avgDistance;
    public String winner; // YOU, OPP, EVEN

    public ExchangeRecord() {
    }
}
