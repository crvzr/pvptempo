package com.pvpreview.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Complete locally persisted PvP match record.
 */
public class FightRecord {
    public String id;
    public long startedAtEpochMs;
    public long durationMs;
    public String opponentName;
    public String opponentUuid;
    public String serverAddress;
    public PvPMode mode = PvPMode.DUEL;
    public FightResult result = FightResult.ENDED;
    public boolean pinned;
    public boolean sample;

    public Double finalSelfHp;
    public Double finalOppHp;

    public FightMetrics metrics = new FightMetrics();
    public List<CombatEvent> events = new ArrayList<>();
    public List<ExchangeRecord> exchanges = new ArrayList<>();
    public List<HpSample> hpSamples = new ArrayList<>();
    public List<String> localCoachNotes = new ArrayList<>();
    public List<String> coachWell = new ArrayList<>();
    public List<String> coachBetter = new ArrayList<>();
    public boolean aiReviewed;
    public List<CoachMessage> coachMessages = new ArrayList<>();

    public FightRecord() {
    }

    public String formattedDuration() {
        long totalSec = Math.max(0, durationMs) / 1000;
        long mins = totalSec / 60;
        long secs = totalSec % 60;
        return String.format("%d:%02d", mins, secs);
    }
}
