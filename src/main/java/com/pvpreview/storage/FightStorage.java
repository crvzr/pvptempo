package com.pvpreview.storage;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.pvpreview.model.CoachMessage;
import com.pvpreview.model.CombatEvent;
import com.pvpreview.model.CombatEventType;
import com.pvpreview.model.ExchangeRecord;
import com.pvpreview.model.FightMetrics;
import com.pvpreview.model.FightRecord;
import com.pvpreview.model.FightResult;
import com.pvpreview.model.HpSample;
import com.pvpreview.model.PvPMode;
import com.pvpreview.tracker.LocalCoachEngine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Local-first match history storage under config/pvpreview/matches/*.json.
 * Maintains matches sorted newest-first so the last played game is always at the top.
 */
public class FightStorage {
    private static final Logger LOGGER = LoggerFactory.getLogger("pvpreview");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static class OpponentSummary {
        public String opponentName;
        public int matches;
        public int wins;
        public int losses;
        public int draws;
        public Double avgHitConfirmPct;
        public Double avgExchangeWinPct;
        public Double avgDamageDiff;
        public PvPMode topMode;
        public long lastPlayedEpochMs;
    }

    public static class PlayerStats {
        public int totalMatches;
        public int wins;
        public int losses;
        public int draws;
        public Double winRatePct;
        public Double avgHitConfirmPct;
        public Double avgCooldownPct;
        public Double avgDamageDealt;
        public int bestCombo;
        public int currentWinStreak;
        public int bestWinStreak;
        public int totalStunSlamsLanded;
        public int totalStunSlamAttempts;
        public int totalMaceSmashesLanded;
        public int totalCrystalsPopped;
        public long totalDurationMs;
        public PvPMode favoriteMode = PvPMode.DUEL;
        public Map<PvPMode, int[]> modeWld = new LinkedHashMap<>();
    }

    private final Path matchesDir;
    private final Path sessionChatFile;
    private final Path scoutingFile;
    private final List<FightRecord> matches = new ArrayList<>();
    private final List<CoachMessage> sessionChat = new ArrayList<>();
    private final Map<String, ScoutEntry> scoutingCache = new LinkedHashMap<>();
    private final int maxMatches;

    public static class ScoutEntry {
        public String report;
        public int matchCount;
        public long updatedAtMs;
    }

    public FightStorage(Path configDir, int maxMatches) {
        this.matchesDir = configDir.resolve("pvpreview").resolve("matches");
        this.sessionChatFile = configDir.resolve("pvpreview").resolve("session_chat.json");
        this.scoutingFile = configDir.resolve("pvpreview").resolve("scouting.json");
        this.maxMatches = Math.max(10, maxMatches);
        loadAll();
        loadSessionChat();
        loadScoutingCache();
    }

    public synchronized void loadAll() {
        matches.clear();
        try {
            Files.createDirectories(matchesDir);
            try (Stream<Path> stream = Files.list(matchesDir)) {
                stream.filter(p -> p.toString().endsWith(".json")).forEach(path -> {
                    try {
                        String raw = Files.readString(path, StandardCharsets.UTF_8);
                        FightRecord record = GSON.fromJson(raw, FightRecord.class);
                        if (record != null && record.id != null) {
                            if (record.metrics == null) record.metrics = new FightMetrics();
                            if (record.events == null) record.events = new ArrayList<>();
                            if (record.exchanges == null) record.exchanges = new ArrayList<>();
                            if (record.hpSamples == null) record.hpSamples = new ArrayList<>();
                            if (record.coachMessages == null) record.coachMessages = new ArrayList<>();
                            if (record.coachWell == null) record.coachWell = new ArrayList<>();
                            if (record.coachBetter == null) record.coachBetter = new ArrayList<>();
                            if (record.localCoachNotes == null || record.localCoachNotes.isEmpty()) {
                                record.localCoachNotes = LocalCoachEngine.analyze(record);
                            }
                            if (record.mode == null) record.mode = PvPMode.DUEL;
                            if (record.result == null) record.result = FightResult.ENDED;
                            matches.add(record);
                        }
                    } catch (Exception e) {
                        LOGGER.warn("Skipping unreadable match file {}: {}", path.getFileName(), e.getMessage());
                    }
                });
            }
            sortMatches();
        } catch (IOException e) {
            LOGGER.warn("Failed to list matches directory: {}", e.getMessage());
        }
    }

    public synchronized void save(FightRecord record) {
        if (record == null) return;
        if (record.id == null || record.id.isBlank()) {
            record.id = record.startedAtEpochMs + "_" + UUID.randomUUID().toString().substring(0, 8);
        }
        if (record.localCoachNotes == null || record.localCoachNotes.isEmpty()) {
            record.localCoachNotes = LocalCoachEngine.analyze(record);
        }

        matches.removeIf(r -> record.id.equals(r.id));
        matches.add(record);
        sortMatches();

        writeFile(record);
        pruneExcess();
    }

    public synchronized void delete(String matchId) {
        if (matchId == null) return;
        matches.removeIf(r -> matchId.equals(r.id));
        Path file = matchesDir.resolve(sanitizeFileName(matchId) + ".json");
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            LOGGER.warn("Failed to delete match {}: {}", matchId, e.getMessage());
        }
    }

    public synchronized List<FightRecord> getAllMatches() {
        return new ArrayList<>(matches);
    }

    public synchronized FightRecord getLatestMatch() {
        return matches.isEmpty() ? null : matches.get(0);
    }

    public synchronized List<OpponentSummary> getOpponentSummaries() {
        Map<String, List<FightRecord>> grouped = new LinkedHashMap<>();
        for (FightRecord r : matches) {
            String opp = (r.opponentName == null || r.opponentName.isBlank()) ? "Unknown" : r.opponentName;
            grouped.computeIfAbsent(opp, k -> new ArrayList<>()).add(r);
        }

        List<OpponentSummary> list = new ArrayList<>();
        for (Map.Entry<String, List<FightRecord>> entry : grouped.entrySet()) {
            OpponentSummary s = new OpponentSummary();
            s.opponentName = entry.getKey();
            List<FightRecord> group = entry.getValue();
            s.matches = group.size();

            double hitSum = 0;
            int hitCount = 0;
            double exWinSum = 0;
            int exCount = 0;
            double dmgDiffSum = 0;
            int dmgDiffCount = 0;
            Map<PvPMode, Integer> modeCounts = new LinkedHashMap<>();

            for (FightRecord r : group) {
                if (r.startedAtEpochMs > s.lastPlayedEpochMs) {
                    s.lastPlayedEpochMs = r.startedAtEpochMs;
                }
                if (r.result == FightResult.WIN) s.wins++;
                else if (r.result == FightResult.LOSS) s.losses++;
                else if (r.result == FightResult.DRAW) s.draws++;

                PvPMode mode = r.mode != null ? r.mode : PvPMode.DUEL;
                modeCounts.merge(mode, 1, Integer::sum);

                if (r.metrics != null) {
                    if (r.metrics.hitConfirmRatePct != null) {
                        hitSum += r.metrics.hitConfirmRatePct;
                        hitCount++;
                    }
                    if (r.metrics.totalExchanges > 0) {
                        exWinSum += (r.metrics.exchangesWon * 100.0) / r.metrics.totalExchanges;
                        exCount++;
                    }
                    if (r.metrics.totalDamageDealt != null && r.metrics.totalDamageTaken != null) {
                        dmgDiffSum += (r.metrics.totalDamageDealt - r.metrics.totalDamageTaken);
                        dmgDiffCount++;
                    }
                }
            }

            if (hitCount > 0) s.avgHitConfirmPct = hitSum / hitCount;
            if (exCount > 0) s.avgExchangeWinPct = exWinSum / exCount;
            if (dmgDiffCount > 0) s.avgDamageDiff = dmgDiffSum / dmgDiffCount;
            s.topMode = modeCounts.entrySet().stream()
                    .max(Map.Entry.comparingByValue())
                    .map(Map.Entry::getKey)
                    .orElse(PvPMode.DUEL);
            list.add(s);
        }

        list.sort(Comparator.comparingInt((OpponentSummary o) -> o.matches).reversed()
                .thenComparingLong(o -> -o.lastPlayedEpochMs));
        return list;
    }

    /**
     * Computes lifetime player career stats across all locally saved matches.
     */
    public synchronized PlayerStats getPlayerStats() {
        PlayerStats ps = new PlayerStats();
        double hitSum = 0;
        int hitCount = 0;
        double cdSum = 0;
        int cdCount = 0;
        double dmgSum = 0;
        int dmgCount = 0;
        Map<PvPMode, Integer> modeCounts = new LinkedHashMap<>();

        for (FightRecord r : matches) {
            if (r.result == FightResult.LIVE) continue;
            ps.totalMatches++;
            ps.totalDurationMs += Math.max(0L, r.durationMs);

            PvPMode mode = r.mode != null ? r.mode : PvPMode.DUEL;
            modeCounts.merge(mode, 1, Integer::sum);
            int[] wld = ps.modeWld.computeIfAbsent(mode, k -> new int[3]);

            if (r.result == FightResult.WIN) {
                ps.wins++;
                wld[0]++;
            } else if (r.result == FightResult.LOSS) {
                ps.losses++;
                wld[1]++;
            } else if (r.result == FightResult.DRAW) {
                ps.draws++;
                wld[2]++;
            }

            if (r.metrics != null) {
                FightMetrics m = r.metrics;
                if (m.hitConfirmRatePct != null) {
                    hitSum += m.hitConfirmRatePct;
                    hitCount++;
                }
                if (m.avgAttackCooldownPct != null) {
                    cdSum += m.avgAttackCooldownPct;
                    cdCount++;
                }
                if (m.totalDamageDealt != null) {
                    dmgSum += m.totalDamageDealt;
                    dmgCount++;
                }
                if (m.longestComboDealt > ps.bestCombo) ps.bestCombo = m.longestComboDealt;
                ps.totalStunSlamsLanded += m.stunSlamsLanded;
                ps.totalStunSlamAttempts += m.stunSlamAttempts;
                ps.totalMaceSmashesLanded += m.maceSmashConfirmed;
                ps.totalCrystalsPopped += m.crystalsDetonated;
            }
        }

        // Compute win streaks chronologically (matches is stored newest-first)
        int streak = 0;
        for (int i = matches.size() - 1; i >= 0; i--) {
            FightResult res = matches.get(i).result;
            if (res == FightResult.WIN) {
                streak++;
                if (streak > ps.bestWinStreak) ps.bestWinStreak = streak;
            } else if (res == FightResult.LOSS) {
                streak = 0;
            }
        }
        ps.currentWinStreak = streak;

        int decided = ps.wins + ps.losses;
        if (decided > 0) ps.winRatePct = (ps.wins * 100.0) / decided;
        if (hitCount > 0) ps.avgHitConfirmPct = hitSum / hitCount;
        if (cdCount > 0) ps.avgCooldownPct = cdSum / cdCount;
        if (dmgCount > 0) ps.avgDamageDealt = dmgSum / dmgCount;
        ps.favoriteMode = modeCounts.entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey)
                .orElse(PvPMode.DUEL);
        return ps;
    }

    /**
     * Builds rich cross-match player memory (playstyle profile, head-to-head history,
     * and last few previous games) so the AI learns the player's habits and references prior games.
     */
    public synchronized String buildPlayerMemoryContext(FightRecord current) {
        if (current == null) return "";
        PvPMode targetMode = current.mode != null ? current.mode : PvPMode.DUEL;
        String oppName = current.opponentName != null ? current.opponentName.trim() : "";

        List<FightRecord> prevAll = new ArrayList<>();
        List<FightRecord> prevMode = new ArrayList<>();
        List<FightRecord> prevVsOpp = new ArrayList<>();

        for (FightRecord r : matches) {
            if (r == null || r.result == FightResult.LIVE) continue;
            if (current.id != null && current.id.equals(r.id)) continue;
            if (r.sample && !current.sample) continue;

            if (prevAll.size() < 20) prevAll.add(r);
            PvPMode rMode = r.mode != null ? r.mode : PvPMode.DUEL;
            if (rMode == targetMode && prevMode.size() < 10) {
                prevMode.add(r);
            }
            if (!oppName.isEmpty() && oppName.equalsIgnoreCase(r.opponentName) && prevVsOpp.size() < 5) {
                prevVsOpp.add(r);
            }
        }

        if (prevAll.isEmpty()) return "";

        StringBuilder sb = new StringBuilder();
        sb.append("PLAYER PLAYSTYLE AND PREVIOUS GAMES:\n");

        // 1. Overall & mode record + learned playstyle tendencies
        int allW = 0, allL = 0;
        double sprintSum = 0, jumpSum = 0, firstHitSum = 0, wtapSum = 0, distSum = 0;
        int sprintN = 0, jumpN = 0, firstHitN = 0, wtapN = 0, distN = 0;
        int leftHeavy = 0, rightHeavy = 0, strafeN = 0;
        for (FightRecord r : prevAll) {
            if (r.result == FightResult.WIN) allW++;
            else if (r.result == FightResult.LOSS) allL++;
            FightMetrics m = r.metrics;
            if (m == null) continue;
            if (m.sprintRatioPct != null) { sprintSum += m.sprintRatioPct; sprintN++; }
            if (m.jumpRatioPct != null) { jumpSum += m.jumpRatioPct; jumpN++; }
            if (m.firstHitAdvantagePct != null) { firstHitSum += m.firstHitAdvantagePct; firstHitN++; }
            if (m.sprintResetRatePct != null) { wtapSum += m.sprintResetRatePct; wtapN++; }
            if (m.avgAttackDistance != null) { distSum += m.avgAttackDistance; distN++; }
            if (m.leftStrafePct != null && m.rightStrafePct != null) {
                strafeN++;
                if (m.leftStrafePct > m.rightStrafePct + 20.0) leftHeavy++;
                else if (m.rightStrafePct > m.leftStrafePct + 20.0) rightHeavy++;
            }
        }

        sb.append(String.format(Locale.ROOT, "- Recent overall record (%d previous games): %dW-%dL",
                prevAll.size(), allW, allL));
        if (firstHitN > 0) sb.append(String.format(Locale.ROOT, ", avg first-hit %.0f%%", firstHitSum / firstHitN));
        if (sprintN > 0) sb.append(String.format(Locale.ROOT, ", avg sprint %.0f%%", sprintSum / sprintN));
        if (jumpN > 0) sb.append(String.format(Locale.ROOT, ", avg air/jump %.0f%%", jumpSum / jumpN));
        if (wtapN > 0) sb.append(String.format(Locale.ROOT, ", avg W-tap resets %.0f%%", wtapSum / wtapN));
        if (distN > 0) sb.append(String.format(Locale.ROOT, ", avg hit distance %.2fb", distSum / distN));
        if (strafeN >= 3) {
            if (leftHeavy >= strafeN / 2 + 1) sb.append("; habitual left-strafer (" + leftHeavy + "/" + strafeN + " games)");
            else if (rightHeavy >= strafeN / 2 + 1) sb.append("; habitual right-strafer (" + rightHeavy + "/" + strafeN + " games)");
            else sb.append("; balanced left/right strafing");
        }
        sb.append("\n");

        // 2. Mode-specific baseline & comparison vs current fight
        if (!prevMode.isEmpty()) {
            int mw = 0, ml = 0;
            double mHitSum = 0; int mHitN = 0;
            int stunLanded = 0, stunAtt = 0, stunGround = 0, stunBlock = 0;
            double swapSum = 0; int swapN = 0;
            double strSum = 0; int strN = 0, panicSum = 0, midPotSum = 0;
            double cartBowSum = 0; int cartBowN = 0;
            double cryPopSum = 0; int cryPopN = 0;
            double restockSum = 0; int restockN = 0;

            for (FightRecord r : prevMode) {
                if (r.result == FightResult.WIN) mw++;
                else if (r.result == FightResult.LOSS) ml++;
                FightMetrics m = r.metrics;
                if (m == null) continue;
                if (m.hitConfirmRatePct != null) { mHitSum += m.hitConfirmRatePct; mHitN++; }
                stunLanded += m.stunSlamsLanded;
                stunAtt += m.stunSlamAttempts;
                stunGround += m.stunSlamFailGrounded;
                stunBlock += m.maceSmashesBlocked;
                if (m.avgAxeToMaceSwapMs != null) { swapSum += m.avgAxeToMaceSwapMs; swapN++; }
                if (m.strengthUptimePct != null) { strSum += m.strengthUptimePct; strN++; }
                panicSum += m.panicPots;
                midPotSum += m.hitsTakenDuringPot;
                if (m.avgCartToBowMs != null) { cartBowSum += m.avgCartToBowMs; cartBowN++; }
                if (m.avgCrystalToPopMs != null) { cryPopSum += m.avgCrystalToPopMs; cryPopN++; }
                if (m.avgTotemRestockMs != null) { restockSum += m.avgTotemRestockMs; restockN++; }
            }

            sb.append(String.format(Locale.ROOT, "- %s baseline (last %d games): %dW-%dL",
                    targetMode.getDisplayName(), prevMode.size(), mw, ml));
            if (mHitN > 0) {
                double avgHit = mHitSum / mHitN;
                sb.append(String.format(Locale.ROOT, ", avg hit rate %.0f%%", avgHit));
                if (current.metrics != null && current.metrics.hitConfirmRatePct != null) {
                    double diff = current.metrics.hitConfirmRatePct - avgHit;
                    sb.append(String.format(Locale.ROOT, " (this game is %+.0f%% vs baseline)", diff));
                }
            }
            if (targetMode == PvPMode.SPEARMACE || targetMode == PvPMode.MACE) {
                if (stunAtt > 0) sb.append(String.format(Locale.ROOT, ", stun slams %d/%d", stunLanded, stunAtt));
                if (swapN > 0) sb.append(String.format(Locale.ROOT, ", avg axe-to-mace swap %.0fms", swapSum / swapN));
                if (stunGround >= 2) sb.append(", recurring mistake: touching ground before mace swing (" + stunGround + "x)");
                if (stunBlock >= 2) sb.append(", recurring mistake: slamming into raised shield (" + stunBlock + "x)");
            } else if (targetMode == PvPMode.NETHPOT || targetMode == PvPMode.DIAPOT) {
                if (strN > 0) sb.append(String.format(Locale.ROOT, ", avg Strength uptime %.0f%%", strSum / strN));
                if (panicSum > 0) sb.append(", total panic pots: " + panicSum);
                if (midPotSum > 0) sb.append(", total mid-pot punishes: " + midPotSum);
            } else if (targetMode == PvPMode.CART_HT || targetMode == PvPMode.CART_LT) {
                if (cartBowN > 0) sb.append(String.format(Locale.ROOT, ", avg cart-to-bow %.0fms", cartBowSum / cartBowN));
            } else if (targetMode == PvPMode.CRYSTAL) {
                if (cryPopN > 0) sb.append(String.format(Locale.ROOT, ", avg crystal-to-pop %.0fms", cryPopSum / cryPopN));
                if (restockN > 0) sb.append(String.format(Locale.ROOT, ", avg totem restock %.0fms", restockSum / restockN));
            }
            sb.append("\n");
        }

        // 3. Head-to-head history against this exact opponent
        if (!prevVsOpp.isEmpty()) {
            int ow = 0, ol = 0;
            for (FightRecord r : prevVsOpp) {
                if (r.result == FightResult.WIN) ow++;
                else if (r.result == FightResult.LOSS) ol++;
            }
            sb.append(String.format(Locale.ROOT, "- Head-to-head vs %s (%d prior games): %dW-%dL\n",
                    oppName, prevVsOpp.size(), ow, ol));
            int h2hLimit = Math.min(3, prevVsOpp.size());
            for (int i = 0; i < h2hLimit; i++) {
                FightRecord r = prevVsOpp.get(i);
                sb.append("  * ").append(describePreviousFight(r)).append("\n");
            }
        }

        // 4. Last 4 previous games in this mode (so AI can reference specific recent games)
        if (!prevMode.isEmpty()) {
            sb.append("- Recent previous ").append(targetMode.getDisplayName()).append(" games:\n");
            int n = Math.min(4, prevMode.size());
            for (int i = 0; i < n; i++) {
                sb.append("  * ").append(describePreviousFight(prevMode.get(i))).append("\n");
            }
        } else if (!prevAll.isEmpty()) {
            sb.append("- Recent previous games:\n");
            int n = Math.min(3, prevAll.size());
            for (int i = 0; i < n; i++) {
                sb.append("  * ").append(describePreviousFight(prevAll.get(i))).append("\n");
            }
        }

        // 5. Global career & all-mode progression (so AI Coach can answer questions about ANY kit or overall improvement)
        Map<PvPMode, List<FightRecord>> byModeAll = new LinkedHashMap<>();
        for (FightRecord r : matches) {
            if (r == null || r.mode == null) continue;
            byModeAll.computeIfAbsent(r.mode, k -> new ArrayList<>()).add(r);
        }
        if (!byModeAll.isEmpty()) {
            sb.append("- ALL-MODE PROGRESSION (earliest games vs recent games):\n");
            for (var entry : byModeAll.entrySet()) {
                List<FightRecord> list = entry.getValue(); // newest-first
                com.pvpreview.tactics.TierEstimator.TierResult tr =
                        com.pvpreview.tactics.TierEstimator.estimateForMode(matches, entry.getKey());
                String tierTag = tr.sampleCount() >= 3 ? (" [Est. " + tr.label() + "]") : "";
                if (list.size() >= 2) {
                    int half = Math.max(1, list.size() / 2);
                    List<FightRecord> recentHalf = list.subList(0, half);
                    List<FightRecord> earlyHalf = list.subList(list.size() - half, list.size());
                    sb.append("  * ").append(entry.getKey().getDisplayName()).append(" (").append(list.size()).append(" games)")
                            .append(tierTag).append(": early ").append(summarizeSlice(earlyHalf))
                            .append(" -> recent ").append(summarizeSlice(recentHalf)).append("\n");
                } else {
                    sb.append("  * ").append(entry.getKey().getDisplayName()).append(" (1 game): ")
                            .append(summarizeSlice(list)).append("\n");
                }
            }
        }

        return sb.toString();
    }

    private static String summarizeSlice(List<FightRecord> slice) {
        int w = 0, dec = 0;
        double hitSum = 0; int hitN = 0;
        double rstSum = 0; int rstN = 0;
        for (FightRecord r : slice) {
            if (r.result == FightResult.WIN) { w++; dec++; }
            else if (r.result == FightResult.LOSS) { dec++; }
            if (r.metrics != null) {
                if (r.metrics.hitConfirmRatePct != null) { hitSum += r.metrics.hitConfirmRatePct; hitN++; }
                if (r.metrics.sprintResetRatePct != null) { rstSum += r.metrics.sprintResetRatePct; rstN++; }
            }
        }
        StringBuilder out = new StringBuilder();
        out.append(dec > 0 ? String.format(Locale.ROOT, "%.0f%% WR", (w * 100.0) / dec) : "no decided WR");
        if (hitN > 0) out.append(String.format(Locale.ROOT, ", %.0f%% hit rate", hitSum / hitN));
        if (rstN > 0) out.append(String.format(Locale.ROOT, ", %.0f%% sprint resets", rstSum / rstN));
        return out.toString();
    }

    private static String describePreviousFight(FightRecord r) {
        String ago = formatAgo(r.startedAtEpochMs);
        String modeName = r.mode != null ? r.mode.getDisplayName() : "Duel";
        String res = r.result != null ? r.result.getLabel() : "Ended";
        String opp = (r.opponentName == null || r.opponentName.isBlank()) ? "Unknown" : r.opponentName;
        StringBuilder line = new StringBuilder();
        line.append(ago).append(" [").append(modeName).append("] vs ").append(opp)
                .append(" (").append(res).append(", ").append(r.formattedDuration());
        if (r.metrics != null) {
            if (r.metrics.hitConfirmRatePct != null) {
                line.append(String.format(Locale.ROOT, ", %.0f%% hits", r.metrics.hitConfirmRatePct));
            }
            if (r.metrics.critRatePct != null) {
                line.append(String.format(Locale.ROOT, ", %.0f%% crits", r.metrics.critRatePct));
            }
            if (r.metrics.longestComboDealt > 0) {
                line.append(", ").append(r.metrics.longestComboDealt).append(" best combo");
            }
            if (r.metrics.totalDamageDealt != null && r.metrics.totalDamageTaken != null) {
                line.append(String.format(Locale.ROOT, ", %.1f/%.1f dmg", r.metrics.totalDamageDealt, r.metrics.totalDamageTaken));
            }
            if (r.metrics.stunSlamAttempts > 0) {
                line.append(", ").append(r.metrics.stunSlamsLanded).append("/").append(r.metrics.stunSlamAttempts).append(" stun slams");
            }
        }
        line.append(")");
        if (r.coachBetter != null && !r.coachBetter.isEmpty()) {
            line.append(" — prior coach focus: ").append(r.coachBetter.get(0));
        } else if (r.localCoachNotes != null && !r.localCoachNotes.isEmpty()) {
            line.append(" — note: ").append(r.localCoachNotes.get(0));
        }
        return line.toString();
    }

    public synchronized boolean hasPriorMatch(FightRecord current) {
        if (current == null) return false;
        for (FightRecord r : matches) {
            if (r == null || r.result == FightResult.LIVE) continue;
            if (current.id != null && current.id.equals(r.id)) continue;
            if (r.sample && !current.sample) continue;
            return true;
        }
        return false;
    }

    public synchronized List<CoachMessage> getSessionChat() {
        return new ArrayList<>(sessionChat);
    }

    public synchronized void addSessionMessage(CoachMessage msg) {
        if (msg == null) return;
        sessionChat.add(msg);
        while (sessionChat.size() > 40) {
            sessionChat.remove(0);
        }
        saveSessionChat();
    }

    public synchronized void clearSessionChat() {
        sessionChat.clear();
        saveSessionChat();
    }

    private synchronized void loadSessionChat() {
        sessionChat.clear();
        if (!Files.exists(sessionChatFile)) return;
        try {
            String json = Files.readString(sessionChatFile, StandardCharsets.UTF_8);
            List<CoachMessage> loaded = GSON.fromJson(json, new TypeToken<List<CoachMessage>>() {}.getType());
            if (loaded != null) {
                for (CoachMessage m : loaded) {
                    if (m != null && m.text != null && !m.text.isBlank()) {
                        sessionChat.add(m);
                    }
                }
            }
        } catch (Exception e) {
            LOGGER.warn("Failed to load session chat: {}", e.getMessage());
        }
    }

    private synchronized void saveSessionChat() {
        try {
            Files.createDirectories(sessionChatFile.getParent());
            Files.writeString(sessionChatFile, GSON.toJson(sessionChat), StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOGGER.warn("Failed to save session chat: {}", e.getMessage());
        }
    }

    public synchronized int countMatchesVsOpponent(String opponentName) {
        if (opponentName == null || opponentName.isBlank()) return 0;
        String target = opponentName.trim();
        int count = 0;
        for (FightRecord r : matches) {
            if (r == null || r.result == FightResult.LIVE) continue;
            if (target.equalsIgnoreCase(r.opponentName)) count++;
        }
        return count;
    }

    public synchronized ScoutEntry getScoutingReport(String opponentName) {
        if (opponentName == null || opponentName.isBlank()) return null;
        return scoutingCache.get(opponentName.trim().toLowerCase(Locale.ROOT));
    }

    public synchronized void saveScoutingReport(String opponentName, int matchCount, String report) {
        if (opponentName == null || opponentName.isBlank() || report == null || report.isBlank()) return;
        ScoutEntry entry = new ScoutEntry();
        entry.report = report.trim();
        entry.matchCount = matchCount;
        entry.updatedAtMs = System.currentTimeMillis();
        scoutingCache.put(opponentName.trim().toLowerCase(Locale.ROOT), entry);
        try {
            Files.createDirectories(scoutingFile.getParent());
            Files.writeString(scoutingFile, GSON.toJson(scoutingCache), StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOGGER.warn("Failed to save scouting cache: {}", e.getMessage());
        }
    }

    private synchronized void loadScoutingCache() {
        scoutingCache.clear();
        if (!Files.exists(scoutingFile)) return;
        try {
            String json = Files.readString(scoutingFile, StandardCharsets.UTF_8);
            Map<String, ScoutEntry> loaded = GSON.fromJson(json, new TypeToken<Map<String, ScoutEntry>>() {}.getType());
            if (loaded != null) scoutingCache.putAll(loaded);
        } catch (Exception e) {
            LOGGER.warn("Failed to load scouting cache: {}", e.getMessage());
        }
    }

    public synchronized String buildOpponentScoutContext(String opponentName) {
        if (opponentName == null || opponentName.isBlank()) return "";
        String target = opponentName.trim();
        List<FightRecord> vs = new ArrayList<>();
        for (FightRecord r : matches) {
            if (r == null || r.result == FightResult.LIVE) continue;
            if (target.equalsIgnoreCase(r.opponentName) && vs.size() < 8) {
                vs.add(r);
            }
        }
        if (vs.isEmpty()) return "";
        int wins = 0, losses = 0, leftHeavy = 0, rightHeavy = 0, strafeN = 0;
        double hitSum = 0, firstSum = 0;
        int hitN = 0, firstN = 0;
        for (FightRecord r : vs) {
            if (r.result == FightResult.WIN) wins++;
            else if (r.result == FightResult.LOSS) losses++;
            FightMetrics m = r.metrics;
            if (m == null) continue;
            if (m.hitConfirmRatePct != null) { hitSum += m.hitConfirmRatePct; hitN++; }
            if (m.firstHitAdvantagePct != null) { firstSum += m.firstHitAdvantagePct; firstN++; }
            if (m.leftStrafePct != null && m.rightStrafePct != null) {
                strafeN++;
                if (m.leftStrafePct > m.rightStrafePct + 15) leftHeavy++;
                else if (m.rightStrafePct > m.leftStrafePct + 15) rightHeavy++;
            }
        }
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.ROOT, "OPPONENT SCOUTING DATA (%s, %d fights, %dW-%dL):\n", target, vs.size(), wins, losses));
        if (hitN > 0) sb.append(String.format(Locale.ROOT, "- Your avg hit rate vs them: %.0f%%\n", hitSum / hitN));
        if (firstN > 0) sb.append(String.format(Locale.ROOT, "- Your first-hit rate vs them: %.0f%%\n", firstSum / firstN));
        if (strafeN > 0) sb.append(String.format(Locale.ROOT, "- Your strafe split vs them: %d left-heavy, %d right-heavy\n", leftHeavy, rightHeavy));
        sb.append("- Recent fights vs ").append(target).append(":\n");
        for (int i = 0; i < Math.min(5, vs.size()); i++) {
            sb.append("  * ").append(describePreviousFight(vs.get(i))).append("\n");
        }
        return sb.toString();
    }

    public synchronized String buildSessionReportContext(int limit) {
        List<FightRecord> list = new ArrayList<>();
        for (FightRecord r : matches) {
            if (r == null || r.result == FightResult.LIVE || r.sample) continue;
            list.add(r);
            if (list.size() >= limit) break;
        }
        if (list.isEmpty()) return "";
        int wins = 0, losses = 0;
        double earlyHit = 0, lateHit = 0;
        int earlyN = 0, lateN = 0;
        int half = Math.max(1, list.size() / 2);
        for (int i = 0; i < list.size(); i++) {
            FightRecord r = list.get(i);
            if (r.result == FightResult.WIN) wins++;
            else if (r.result == FightResult.LOSS) losses++;
            if (r.metrics != null && r.metrics.hitConfirmRatePct != null) {
                if (i < half) { lateHit += r.metrics.hitConfirmRatePct; lateN++; }
                else { earlyHit += r.metrics.hitConfirmRatePct; earlyN++; }
            }
        }
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.ROOT, "SESSION REPORT DATA (Last %d fights: %dW-%dL):\n", list.size(), wins, losses));
        if (earlyN > 0 && lateN > 0) {
            sb.append(String.format(Locale.ROOT, "- Hit-confirm trend: %.0f%% earlier -> %.0f%% recent\n",
                    earlyHit / earlyN, lateHit / lateN));
        }
        for (int i = 0; i < Math.min(8, list.size()); i++) {
            sb.append("  * ").append(describePreviousFight(list.get(i))).append("\n");
        }
        return sb.toString();
    }

    private static String formatAgo(long epochMs) {
        long diffSec = Math.max(0L, (System.currentTimeMillis() - epochMs) / 1000L);
        if (diffSec < 60L) return diffSec + "s ago";
        if (diffSec < 3600L) return (diffSec / 60L) + "m ago";
        if (diffSec < 86400L) return (diffSec / 3600L) + "h ago";
        return (diffSec / 86400L) + "d ago";
    }

    /**
     * Builds a concise plain-English summary of the player's last N fights in the given mode
     * so the AI Coach can spot recurring habits across games.
     */
    public synchronized String buildRecentModeTrends(PvPMode mode, int limit) {
        PvPMode target = mode != null ? mode : PvPMode.DUEL;
        List<FightRecord> recent = new ArrayList<>();
        for (FightRecord r : matches) {
            if (r.result == FightResult.LIVE) continue;
            if ((r.mode != null ? r.mode : PvPMode.DUEL) == target) {
                recent.add(r);
                if (recent.size() >= limit) break;
            }
        }
        if (recent.size() < 2) return "";

        int wins = 0, losses = 0, leftHeavy = 0, rightHeavy = 0, stunLanded = 0, stunAttempts = 0;
        double hitSum = 0;
        int hitCount = 0;
        for (FightRecord r : recent) {
            if (r.result == FightResult.WIN) wins++;
            else if (r.result == FightResult.LOSS) losses++;
            if (r.metrics != null) {
                if (r.metrics.hitConfirmRatePct != null) {
                    hitSum += r.metrics.hitConfirmRatePct;
                    hitCount++;
                }
                if (r.metrics.leftStrafePct != null && r.metrics.rightStrafePct != null) {
                    if (r.metrics.leftStrafePct > r.metrics.rightStrafePct + 25.0) leftHeavy++;
                    else if (r.metrics.rightStrafePct > r.metrics.leftStrafePct + 25.0) rightHeavy++;
                }
                stunLanded += r.metrics.stunSlamsLanded;
                stunAttempts += r.metrics.stunSlamAttempts;
            }
        }

        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.ROOT,
                "RECENT %s TRENDS (last %d games): %dW-%dL",
                target.getDisplayName(), recent.size(), wins, losses));
        if (hitCount > 0) {
            sb.append(String.format(Locale.ROOT, ", average hit rate %.0f%%", hitSum / hitCount));
        }
        if ((target == PvPMode.SPEARMACE || target == PvPMode.MACE) && stunAttempts > 0) {
            sb.append(String.format(Locale.ROOT, ", stun slams %d/%d", stunLanded, stunAttempts));
        }
        if (leftHeavy >= recent.size() / 2 + 1) {
            sb.append(", tends to strafe left heavily across games");
        } else if (rightHeavy >= recent.size() / 2 + 1) {
            sb.append(", tends to strafe right heavily across games");
        }
        sb.append(".\n");
        return sb.toString();
    }

    /**
     * Generates a realistic sample match (SpearMace or NethPot) so the user can immediately
     * preview the full interface & test the Gemini Coach even before entering a server.
     */
    public synchronized FightRecord createSampleMatch() {
        long now = System.currentTimeMillis();
        FightRecord r = new FightRecord();
        r.id = "sample_" + now;
        r.startedAtEpochMs = now - 54_000L;
        r.durationMs = 48_400L;
        r.opponentName = "SampleDuelist";
        r.opponentUuid = "00000000-0000-0000-0000-000000000001";
        r.serverAddress = "local.sample";
        r.mode = PvPMode.SPEARMACE;
        r.result = FightResult.WIN;
        r.sample = true;
        r.finalSelfHp = 13.5;
        r.finalOppHp = 0.0;

        FightMetrics m = r.metrics;
        m.totalSwings = 34;
        m.entityAttacks = 29;
        m.confirmedHits = 21;
        m.confirmedMisses = 8;
        m.unresolvedAttempts = 5;
        m.hitConfirmRatePct = 72.4;
        m.avgConfirmLatencyMs = 46.0;
        m.avgAttackCooldownPct = 91.5;
        m.fullChargeSwingPct = 82.8;
        m.critHits = 7;
        m.critRatePct = 33.3;
        m.sprintResetHits = 11;
        m.sprintResetRatePct = 52.4;

        m.totalExchanges = 5;
        m.exchangesWon = 3;
        m.exchangesLost = 1;
        m.exchangesEven = 1;
        m.firstHitAdvantagePct = 60.0;
        m.longestComboDealt = 4;
        m.longestComboTaken = 2;
        m.avgComboLength = 2.1;
        m.totalDamageDealt = 58.5;
        m.totalDamageTaken = 34.0;
        m.dpsDealt = 1.21;

        m.avgAttackDistance = 3.18;
        m.minHitDistance = 1.92;
        m.maxHitDistance = 4.38;
        m.idealRangePct = 71.0;
        m.overextensions = 3;
        m.outOfReachSwings = 4;
        m.sprintRatioPct = 68.5;
        m.jumpRatioPct = 24.0;
        m.leftStrafePct = 64.0;
        m.rightStrafePct = 18.0;
        m.strafeSwitches = 7;
        m.maxRepeatedStrafeExchanges = 3;
        m.repeatedStrafeSide = "LEFT";
        m.knockbacksTaken = 6;
        m.avgKbRecoveryMs = 640.0;
        m.avgKbSpacingDelta = 1.85;
        m.crosshairOnTargetPct = 76.2;
        m.avgAimOffsetDeg = 6.4;

        m.hitsTaken = 13;
        m.shieldBlocks = 2;
        m.selfTotemsPopped = 0;
        m.oppTotemsPopped = 1;
        m.lowestSelfHp = 6.5;
        m.timesBelowFourHearts = 1;
        m.lowestArmorDurabilityPct = 86.0;
        m.potionsThrown = 2;
        m.avgPotSelfHp = 7.5;
        m.avgPotOppDistance = 4.6;
        m.riskyClosePots = 0;
        m.gapplesEaten = 1;
        m.pearlsThrown = 1;

        m.maceSmashes = 4;
        m.maceSmashConfirmed = 3;
        m.maceSmashesBlocked = 0;
        m.stunSlamAttempts = 2;
        m.stunSlamsLanded = 1;
        m.stunSlamsMissed = 1;
        m.avgMaceFallHeight = 5.8;
        m.maxMaceFallHeight = 8.4;
        m.windChargesUsed = 5;
        m.spearThrusts = 11;
        m.spearCharges = 3;
        m.spearToMaceSwaps = 3;
        m.opponentHpVerified = true;
        m.totalTelemetryTicks = 968;

        addSampleEvent(r, CombatEventType.FIGHT_START, 0, "Engaged SampleDuelist [SpearMace]", 4.2, 20.0, 20.0, null);
        addSampleEvent(r, CombatEventType.SPEAR_THRUST, 3420, "Spear thrust (100% cd, sprint)", 3.84, null, null, null);
        addSampleEvent(r, CombatEventType.HIT_CONFIRMED, 3465, "Confirmed spear poke (-4.0 HP)", 3.80, 20.0, 16.0, 45);
        addSampleEvent(r, CombatEventType.KNOCKBACK, 3610, "Spacing opened +1.9b", 5.20, null, null, null);
        addSampleEvent(r, CombatEventType.WIND_CHARGE, 8150, "Wind charge vertical boost (+6.2b)", 4.40, null, null, null);
        addSampleEvent(r, CombatEventType.MACE_SMASH, 9020, "Mace smash from 6.1b fall", 2.95, 16.0, 4.5, 42);
        addSampleEvent(r, CombatEventType.TOTEM_POP, 9080, "Opponent popped Totem of Undying", 3.10, null, null, null);
        addSampleEvent(r, CombatEventType.DAMAGE_TAKEN, 16400, "Took hit (-4.5 HP)", 2.72, 18.0, 13.5, null);
        addSampleEvent(r, CombatEventType.MISS, 22300, "Missed swing out of reach (4.8b)", 4.80, null, null, null);
        addSampleEvent(r, CombatEventType.POTION, 28100, "Splash Potion @ 6.5 HP (opp 4.9b)", 4.90, 6.5, 14.5, null);
        addSampleEvent(r, CombatEventType.SPEAR_CHARGE, 39500, "Charged spear hit -> mace swap", 3.65, 11.0, 5.5, 48);
        addSampleEvent(r, CombatEventType.MACE_SMASH, 47950, "Finishing mace smash (8.4b fall)", 2.88, 9.5, 0.0, 40);
        addSampleEvent(r, CombatEventType.FIGHT_END, 48400, "Match ended: WIN", 2.90, 13.5, 0.0, null);

        for (int i = 0; i < 5; i++) {
            ExchangeRecord ex = new ExchangeRecord();
            ex.index = i + 1;
            ex.startMs = i * 9500L + 1500L;
            ex.endMs = ex.startMs + 5200L;
            ex.openingHitByUs = (i != 2 && i != 3);
            ex.hitsDealt = (i == 2) ? 2 : 4 + (i % 2);
            ex.hitsTaken = (i == 2) ? 4 : 2;
            ex.damageDealt = ex.hitsDealt * 2.8;
            ex.damageTaken = ex.hitsTaken * 2.5;
            ex.dominantStrafe = (i < 3) ? "LEFT" : "RIGHT";
            ex.avgDistance = 2.9 + (i * 0.15);
            ex.winner = ex.hitsDealt > ex.hitsTaken ? "YOU" : (ex.hitsTaken > ex.hitsDealt ? "OPP" : "EVEN");
            r.exchanges.add(ex);
        }

        double[] selfCurve = {20, 20, 18, 16, 13.5, 10, 6.5, 14.5, 16, 14, 13.5};
        double[] oppCurve  = {20, 16, 14, 4.5, 14, 11, 13, 11, 5.5, 9.5, 0.0};
        for (int i = 0; i < selfCurve.length; i++) {
            r.hpSamples.add(new HpSample(i * 4840L, selfCurve[i], oppCurve[i], 2.8 + (i % 3) * 0.6));
        }

        r.localCoachNotes = LocalCoachEngine.analyze(r);
        save(r);
        return r;
    }

    private void addSampleEvent(FightRecord r, CombatEventType type, long ms, String detail,
                                Double dist, Double hpBefore, Double hpAfter, Integer lat) {
        CombatEvent e = new CombatEvent(type, ms, detail);
        e.distance = dist;
        e.hpBefore = hpBefore;
        e.hpAfter = hpAfter;
        e.confirmLatencyMs = lat;
        r.events.add(e);
    }

    private void writeFile(FightRecord record) {
        try {
            Files.createDirectories(matchesDir);
            Path file = matchesDir.resolve(sanitizeFileName(record.id) + ".json");
            Files.writeString(file, GSON.toJson(record), StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOGGER.warn("Failed to persist match {}: {}", record.id, e.getMessage());
        }
    }

    private void pruneExcess() {
        while (matches.size() > maxMatches) {
            FightRecord oldest = null;
            for (int i = matches.size() - 1; i >= 0; i--) {
                if (!matches.get(i).pinned) {
                    oldest = matches.get(i);
                    break;
                }
            }
            if (oldest == null) break;
            delete(oldest.id);
        }
    }

    private void sortMatches() {
        matches.sort(Comparator.comparingLong((FightRecord r) -> r.startedAtEpochMs).reversed());
    }

    private static String sanitizeFileName(String id) {
        return id.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]", "_");
    }
}
