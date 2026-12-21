package com.pvpreview.tactics;

import com.pvpreview.PvPReviewClient;
import com.pvpreview.config.ModConfig;
import com.pvpreview.model.FightMetrics;
import com.pvpreview.model.FightRecord;
import com.pvpreview.model.PvPMode;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Structured, step-by-step personalized training path built from the player's real stats & tier.
 * Automatically tracks drill reps and finished matches, marks steps complete once done (or >=80%),
 * and sends a clear in-game chat notification.
 */
public final class TrainingRoutineManager {

    public static class RoutineStep {
        public String type;      // "DRILL" or "MATCH"
        public String tacticId;  // TacticCatalog id (for DRILL steps) or ""
        public String title;
        public String reason;
        public int target;
        public int progress;
        public boolean completed;

        public RoutineStep() {}

        public RoutineStep(String type, String tacticId, String title, String reason, int target) {
            this.type = type;
            this.tacticId = tacticId;
            this.title = title;
            this.reason = reason;
            this.target = Math.max(1, target);
            this.progress = 0;
            this.completed = false;
        }

        public int completionThreshold() {
            // Completing the target or >=80% of it (e.g. 4/5, 3/4) counts as done
            return target >= 4 ? (int) Math.ceil(target * 0.8) : target;
        }
    }

    public static final String[] TIERS = {
            "LT5", "HT5", "LT4", "HT4", "LT3", "HT3", "LT2", "HT2", "LT1", "HT1"
    };

    public static final PvPMode[] PLAN_MODES = {
            PvPMode.SPEARMACE, PvPMode.MACE, PvPMode.CART_LT, PvPMode.CRYSTAL,
            PvPMode.SWORD, PvPMode.AXE, PvPMode.NETHPOT, PvPMode.UHC, PvPMode.SMP
    };

    public static int tierIndex(String tier) {
        if (tier == null) return 2; // LT4 default
        for (int i = 0; i < TIERS.length; i++) {
            if (TIERS[i].equalsIgnoreCase(tier.trim())) return i;
        }
        return 2;
    }

    public static class TrainingDay {
        public int dayNumber;
        public String phase;
        public String focusTitle;
        public boolean completed;
        public List<RoutineStep> steps = new ArrayList<>();

        public TrainingDay() {}

        public TrainingDay(int dayNumber, String phase, String focusTitle) {
            this.dayNumber = dayNumber;
            this.phase = phase;
            this.focusTitle = focusTitle;
            this.completed = false;
        }

        public int completedSteps() {
            int c = 0;
            if (steps != null) {
                for (RoutineStep s : steps) {
                    if (s != null && s.completed) c++;
                }
            }
            return c;
        }
    }

    public static class TrainingRoutine {
        public String goalId;
        public String startTier;
        public String goalTier;
        public boolean customPlan;
        public String modeId;
        public String modeName;
        public String tierPath;
        public long generatedAtMs;
        public int totalDays = 1;
        public int currentDay = 1;
        public List<TrainingDay> days = new ArrayList<>();
        public List<RoutineStep> steps = new ArrayList<>();

        public TrainingDay activeDay() {
            if (days == null || days.isEmpty()) return null;
            int idx = Math.max(0, Math.min(days.size() - 1, currentDay - 1));
            return days.get(idx);
        }

        public TrainingDay dayAt(int dayNum) {
            if (days == null || days.isEmpty()) return null;
            int idx = Math.max(0, Math.min(days.size() - 1, dayNum - 1));
            return days.get(idx);
        }

        public int completedDaysCount() {
            int c = 0;
            if (days != null) {
                for (TrainingDay d : days) {
                    if (d != null && d.completed) c++;
                }
            }
            return c;
        }

        public int completedCount() {
            TrainingDay ad = activeDay();
            if (ad != null && ad.steps != null) return ad.completedSteps();
            int c = 0;
            if (steps != null) {
                for (RoutineStep s : steps) {
                    if (s != null && s.completed) c++;
                }
            }
            return c;
        }

        public boolean isAllDone() {
            if (days != null && !days.isEmpty()) {
                return completedDaysCount() >= days.size();
            }
            return steps != null && !steps.isEmpty() && completedCount() >= steps.size();
        }
    }

    private TrainingRoutineManager() {}

    public static TrainingRoutine getOrCreate(ModConfig cfg, List<FightRecord> matches, PvPMode preferredMode) {
        if (cfg == null) return generate(matches, preferredMode);
        if (cfg.trainingRoutine != null
                && cfg.trainingRoutine.days != null && !cfg.trainingRoutine.days.isEmpty()
                && cfg.trainingRoutine.steps != null && !cfg.trainingRoutine.steps.isEmpty()) {
            return cfg.trainingRoutine;
        }
        TrainingRoutine r = (cfg.trainingRoutine != null && cfg.trainingRoutine.customPlan)
                ? regenerate(cfg, matches, preferredMode)
                : generate(matches, preferredMode);
        cfg.trainingRoutine = r;
        cfg.save();
        return r;
    }

    public static TrainingRoutine regenerate(ModConfig cfg, List<FightRecord> matches, PvPMode preferredMode) {
        if (cfg != null && cfg.trainingRoutine != null && cfg.trainingRoutine.customPlan) {
            PvPMode m = preferredMode;
            try {
                if (cfg.trainingRoutine.modeId != null) m = PvPMode.valueOf(cfg.trainingRoutine.modeId);
            } catch (Exception ignored) {}
            return createCustomPlan(cfg, matches, m != null ? m : PvPMode.SPEARMACE,
                    cfg.trainingRoutine.startTier, cfg.trainingRoutine.goalTier);
        }
        TrainingRoutine r = generate(matches, preferredMode);
        if (cfg != null) {
            cfg.trainingRoutine = r;
            cfg.save();
        }
        return r;
    }

    public static TrainingRoutine createCustomPlan(ModConfig cfg, List<FightRecord> matches,
                                                   PvPMode mode, String startTier, String goalTier) {
        PvPMode m = mode != null ? mode : PvPMode.SPEARMACE;
        int sIdx = Math.max(0, Math.min(TIERS.length - 2, tierIndex(startTier)));
        int gIdx = Math.max(sIdx + 1, Math.min(TIERS.length - 1, tierIndex(goalTier)));
        TrainingRoutine r = buildPlanForTierJump(matches, m, TIERS[sIdx], TIERS[gIdx], gIdx, true);
        if (cfg != null) {
            cfg.trainingRoutine = r;
            cfg.save();
        }
        return r;
    }

    public static TrainingRoutine generate(List<FightRecord> matches, PvPMode preferredMode) {
        PvPMode mode = pickTargetMode(matches, preferredMode);
        TierEstimator.TierResult modeTier = TierEstimator.estimateForMode(matches, mode);
        TierEstimator.TierResult overallTier = TierEstimator.estimateOverall(matches);
        TierEstimator.TierResult cur = !"Unranked".equals(modeTier.label()) ? modeTier : overallTier;
        String startLabel = "Unranked".equals(cur.label()) ? "LT4" : cur.label();
        String nextTier = TierEstimator.nextTierLabel(startLabel);
        int gIdx = Math.max(tierIndex(startLabel) + 1, tierIndex(nextTier));
        return buildPlanForTierJump(matches, mode, startLabel, TIERS[Math.min(TIERS.length - 1, gIdx)], gIdx, false);
    }

    public static int recommendedDaysForGap(int startIdx, int goalIdx) {
        int gap = Math.max(1, goalIdx - startIdx);
        if (gap <= 1) return 7;
        if (gap <= 2) return 14;
        if (gap <= 4) return 21;
        return 30;
    }

    private static TrainingRoutine buildPlanForTierJump(List<FightRecord> matches, PvPMode mode,
                                                        String startTier, String goalTier, int goalIdx, boolean custom) {
        int startIdx = tierIndex(startTier);
        int totalDays = recommendedDaysForGap(startIdx, goalIdx);

        TrainingRoutine routine = new TrainingRoutine();
        routine.customPlan = custom;
        routine.startTier = startTier;
        routine.goalTier = goalTier;
        routine.goalId = mode.name();
        routine.modeId = mode.name();
        routine.modeName = mode.getDisplayName();
        routine.tierPath = startTier + " to " + goalTier;
        routine.generatedAtMs = System.currentTimeMillis();
        routine.totalDays = totalDays;
        routine.currentDay = 1;

        boolean highTier = goalIdx >= 7;                 // HT2, LT1, HT1
        boolean midTier = goalIdx >= 4 && goalIdx < 7;   // LT3, HT3, LT2
        int tierBaseReps = highTier ? 16 : (midTier ? 12 : 8);
        int tierBaseDuels = highTier ? 12 : (midTier ? 10 : 7);

        // Aggregate recent stats for this mode to enrich day reasons
        double hitSum = 0, hitN = 0;
        double resetSum = 0, resetN = 0;
        int stunLand = 0, stunAtt = 0;
        int cartDet = 0, cartPlc = 0;
        int crysDet = 0, crysPlc = 0;
        if (matches != null) {
            int counted = 0;
            for (FightRecord f : matches) {
                if (f == null || f.metrics == null) continue;
                if (f.mode != mode && matches.size() >= 3) continue;
                FightMetrics m = f.metrics;
                if (m.hitConfirmRatePct != null) { hitSum += m.hitConfirmRatePct; hitN++; }
                if (m.sprintResetRatePct != null) { resetSum += m.sprintResetRatePct; resetN++; }
                stunLand += m.stunSlamsLanded;
                stunAtt += m.stunSlamAttempts;
                cartDet += m.tntCartsDetonated;
                cartPlc += m.tntCartsPlaced;
                crysDet += m.crystalsDetonated;
                crysPlc += m.crystalsPlaced;
                if (++counted >= 15) break;
            }
        }

        double hitAvg = hitN > 0 ? hitSum / hitN : -1;
        double resetAvg = resetN > 0 ? resetSum / resetN : -1;

        for (int dayNum = 1; dayNum <= totalDays; dayNum++) {
            double progressFrac = (dayNum - 1) / (double) Math.max(1, totalDays - 1);
            int phaseIdx = progressFrac < 0.34 ? 1 : (progressFrac < 0.68 ? 2 : 3);
            String phaseName = switch (phaseIdx) {
                case 1 -> "Phase 1 · Foundations";
                case 2 -> "Phase 2 · Speed & Chains";
                default -> "Phase 3 · " + goalTier + " Push";
            };
            boolean isBenchmarkDay = (dayNum % 7 == 0) || (dayNum == totalDays);
            int cycle = (dayNum - 1) % 4;
            // Progressive overload: reps & match volume climb across the program
            int phaseBonus = (phaseIdx - 1) * 4;
            int pReps = tierBaseReps + phaseBonus + (isBenchmarkDay ? 4 : 0);
            int sReps = Math.max(6, Math.round(pReps * 0.75f));
            int duels = tierBaseDuels + (phaseIdx - 1) * 3 + (isBenchmarkDay ? 5 : 0);

            String focusTitle;
            if (isBenchmarkDay) {
                focusTitle = dayNum == totalDays ? (goalTier + " Final Benchmark") : ("Week " + (dayNum / 7) + " Tier Check");
            } else {
                focusTitle = switch (cycle) {
                    case 0 -> "Core Mechanics & Clean Reps";
                    case 1 -> "Tempo & Swap Speed";
                    case 2 -> "Counter-Play & Defence";
                    default -> "Match Conversion & Review";
                };
            }

            TrainingDay day = new TrainingDay(dayNum, phaseName, focusTitle);

            if (mode == PvPMode.SPEARMACE || mode == PvPMode.MACE) {
                String stunReason = (dayNum == 1 && stunAtt > 0)
                        ? String.format(Locale.ROOT, "Current stun slam rate: %.0f%% (%d/%d) — %s requires consistent air-breaks", (stunLand * 100.0) / stunAtt, stunLand, stunAtt, goalTier)
                        : (phaseIdx == 1 ? "Lock in clean falling axe-to-mace timing before touching ground"
                        : (phaseIdx == 2 ? "Chain drops faster — aim for sub-170ms axe-to-mace swap"
                        : "Tournament consistency: land clean air-breaks under pressure for " + goalTier));
                day.steps.add(new RoutineStep("DRILL", "stun_slam", "Land " + pReps + " Stun Slams", stunReason, pReps));
                if (cycle == 1 || cycle == 3 || isBenchmarkDay || mode == PvPMode.SPEARMACE) {
                    day.steps.add(new RoutineStep("DRILL", "lunge_swap", "Hit " + sReps + " Lunge Swaps",
                            phaseIdx >= 2 ? "0-tick spear attribute swaps to close gaps immediately" : "Build rhythm on fast-slot to spear 0-tick swaps", sReps));
                }
                if (cycle == 2 || isBenchmarkDay || highTier) {
                    day.steps.add(new RoutineStep("DRILL", "shield_stun", "Land " + sReps + " Shield Stuns",
                            "Punish grounded shield holds cleanly between air drops", sReps));
                }
                if (cycle == 0 || cycle == 2) {
                    day.steps.add(new RoutineStep("DRILL", "jump_reset", "Hit " + Math.max(6, sReps - 2) + " Jump Resets",
                            "Cut incoming knockback on the hit tick so you stay in slam range", Math.max(6, sReps - 2)));
                }
                String matchNote = isBenchmarkDay
                        ? "Benchmark block: review worst HP drop after every loss and push 60%+ win rate"
                        : (cycle == 3 ? "Focus on converting every shield break into immediate follow-up damage"
                        : "Apply today's drill timing in live " + mode.getDisplayName() + " fights");
                day.steps.add(new RoutineStep("MATCH", "", "Play " + duels + " " + mode.getDisplayName() + " duels", matchNote, duels));
            } else if (mode == PvPMode.CART_HT || mode == PvPMode.CART_LT) {
                String cartReason = (dayNum == 1 && cartPlc > 0)
                        ? String.format(Locale.ROOT, "Current cart detonation rate: %.0f%% (%d/%d) — speed up for %s", (cartDet * 100.0) / cartPlc, cartDet, cartPlc, goalTier)
                        : (phaseIdx == 1 ? "Clean rail placement into instant Flame bow ignition"
                        : "Cut rail-to-cart-to-ignition below 300ms for " + goalTier);
                day.steps.add(new RoutineStep("DRILL", "prerail", "Complete " + pReps + " Pre-Rail setups", cartReason, pReps));
                day.steps.add(new RoutineStep("DRILL", "instacart", "Land " + sReps + " Instacarts",
                        "Fire Flame bow -> rail -> TNT cart without telegraphing", sReps));
                if (cycle == 1 || cycle == 2 || isBenchmarkDay || midTier || highTier) {
                    day.steps.add(new RoutineStep("DRILL", "xbow_cart", "Hit " + sReps + " Xbow Carts",
                            "Pre-loaded crossbow burst through FNS for instant lethal threat", sReps));
                }
                String matchNote = isBenchmarkDay
                        ? "Benchmark block: check your Cart detonation % and aim for 70%+ conversion"
                        : "Carry today's rail-to-ignition speed into live Cart rounds";
                day.steps.add(new RoutineStep("MATCH", "", "Play " + duels + " Cart duels", matchNote, duels));
            } else if (mode == PvPMode.CRYSTAL) {
                String crysReason = (dayNum == 1 && crysPlc > 0)
                        ? String.format(Locale.ROOT, "Current crystal pop rate: %.0f%% (%d/%d) — tighten speed for %s", (crysDet * 100.0) / crysPlc, crysDet, crysPlc, goalTier)
                        : "Foot-level obby into instant crystal pop — zero hesitation";
                day.steps.add(new RoutineStep("DRILL", "crystal_combo", "Land " + pReps + " Crystal Combos", crysReason, pReps));
                day.steps.add(new RoutineStep("DRILL", "anchor_bomb", "Land " + sReps + " Anchor Bombs",
                        phaseIdx >= 2 ? "Mix anchor pressure seamlessly between crystal chains" : "Clean 1-charge glowstone into instant off-slot detonate", sReps));
                if (cycle == 2 || isBenchmarkDay || highTier) {
                    day.steps.add(new RoutineStep("DRILL", "hit_select", "Hit " + Math.max(6, sReps - 2) + " Hit Selects",
                            "Win melee spacing before forcing pop windows", Math.max(6, sReps - 2)));
                }
                day.steps.add(new RoutineStep("MATCH", "", "Play " + duels + " Crystal duels",
                        isBenchmarkDay ? "Benchmark block: track pop speed and zero missed totem restocks"
                                : "Apply today's crystal + anchor tempo in live fights", duels));
            } else if (mode == PvPMode.AXE || mode == PvPMode.UHC) {
                day.steps.add(new RoutineStep("DRILL", "shield_stun", "Land " + pReps + " Shield Stuns",
                        phaseIdx == 1 ? "Consistent axe double-taps to disable shields on first contact"
                                : "Instant shield breaks into clean crit follow-ups for " + goalTier, pReps));
                String wReason = (dayNum == 1 && resetAvg >= 0)
                        ? String.format(Locale.ROOT, "Sprint resets at %.0f%% — build consistency for %s", resetAvg, goalTier)
                        : "Hold max reach and control knockback between axe cooldowns";
                day.steps.add(new RoutineStep("DRILL", "w_tap", "Land " + sReps + " W-Taps", wReason, sReps));
                if (cycle == 1 || cycle == 2 || isBenchmarkDay || midTier || highTier) {
                    day.steps.add(new RoutineStep("DRILL", "jump_reset", "Hit " + Math.max(6, sReps - 2) + " Jump Resets",
                            "Cut incoming knockback on the hit tick to hold positioning", Math.max(6, sReps - 2)));
                }
                day.steps.add(new RoutineStep("MATCH", "", "Play " + duels + " " + mode.getDisplayName() + " duels",
                        isBenchmarkDay ? "Benchmark block: win shield trades and avoid eating unblocked crits"
                                : "Focus on shield timing and punishing every disable", duels));
            } else {
                // Sword, NethPot, DiaPot, SMP, Duel
                String wReason = (dayNum == 1 && resetAvg >= 0)
                        ? String.format(Locale.ROOT, "Sprint resets at %.0f%% — build %s consistency", resetAvg, goalTier)
                        : "Core spacing mechanic — release Forward on the exact hit tick";
                day.steps.add(new RoutineStep("DRILL", "w_tap", "Land " + pReps + " W-Taps", wReason, pReps));
                if (cycle == 0 || cycle == 3) {
                    day.steps.add(new RoutineStep("DRILL", "s_tap", "Land " + sReps + " S-Taps",
                            "Quick Back-tap on hit to freeze momentum at ideal 2.8b reach", sReps));
                }
                if (cycle == 1 || cycle == 2 || isBenchmarkDay || midTier || highTier) {
                    String hitReason = (dayNum == 1 && hitAvg >= 0)
                            ? String.format(Locale.ROOT, "Hit confirm at %.0f%% — bait first hit to steal combos for %s", hitAvg, goalTier)
                            : "Bait their first swing and instant counter-hit to take combo control";
                    day.steps.add(new RoutineStep("DRILL", "hit_select", "Land " + sReps + " Hit Selects", hitReason, sReps));
                }
                if (cycle == 2 || isBenchmarkDay || highTier) {
                    day.steps.add(new RoutineStep("DRILL", "jump_reset", "Hit " + Math.max(6, sReps - 2) + " Jump Resets",
                            "Tap Jump on the exact hit tick to cut horizontal knockback", Math.max(6, sReps - 2)));
                }
                day.steps.add(new RoutineStep("MATCH", "", "Play " + duels + " " + mode.getDisplayName() + " duels",
                        isBenchmarkDay ? "Benchmark block: review worst HP drop after every loss and track Progress tab"
                                : "Focus on clean spacing, first-hit control, and today's drills", duels));
            }

            routine.days.add(day);
        }

        // Sync top-level steps to Day 1 for compatibility
        if (!routine.days.isEmpty()) {
            routine.steps = routine.days.get(0).steps;
        }
        return routine;
    }

    /**
     * Called whenever a PracticeDrillEngine attempt succeeds.
     */
    public static void onDrillSuccess(Minecraft mc, String tacticId) {
        if (tacticId == null || tacticId.isBlank()) return;
        ModConfig cfg = PvPReviewClient.getConfig();
        if (cfg == null || cfg.trainingRoutine == null || cfg.trainingRoutine.steps == null) return;

        TrainingRoutine routine = cfg.trainingRoutine;
        TrainingDay ad = routine.activeDay();
        List<RoutineStep> activeSteps = (ad != null && ad.steps != null) ? ad.steps : routine.steps;
        if (activeSteps == null) return;
        routine.steps = activeSteps;
        boolean changed = false;
        for (int i = 0; i < activeSteps.size(); i++) {
            RoutineStep step = activeSteps.get(i);
            if (step == null || step.completed) continue;
            if ("DRILL".equals(step.type) && tacticId.equalsIgnoreCase(step.tacticId)) {
                step.progress = Math.min(step.target, step.progress + 1);
                changed = true;
                if (step.progress >= step.completionThreshold()) {
                    completeStep(mc, cfg, routine, i);
                }
                break;
            }
        }
        if (changed) {
            cfg.save();
        }
    }

    /**
     * Called whenever CombatTracker saves a finished duel.
     */
    public static void onFightFinished(Minecraft mc, FightRecord fight) {
        if (fight == null) return;
        ModConfig cfg = PvPReviewClient.getConfig();
        if (cfg == null || cfg.trainingRoutine == null || cfg.trainingRoutine.steps == null) return;

        TrainingRoutine routine = cfg.trainingRoutine;
        TrainingDay ad = routine.activeDay();
        List<RoutineStep> activeSteps = (ad != null && ad.steps != null) ? ad.steps : routine.steps;
        if (activeSteps == null) return;
        routine.steps = activeSteps;
        boolean changed = false;
        FightMetrics m = fight.metrics;

        // 1) Credit live-match execution towards DRILL steps too (e.g. landing stun slams in real duels)
        if (m != null) {
            for (int i = 0; i < activeSteps.size(); i++) {
                RoutineStep step = activeSteps.get(i);
                if (step == null || step.completed || !"DRILL".equals(step.type)) continue;
                int gained = liveCreditForTactic(step.tacticId, m);
                if (gained > 0) {
                    step.progress = Math.min(step.target, step.progress + gained);
                    changed = true;
                    if (step.progress >= step.completionThreshold()) {
                        completeStep(mc, cfg, routine, i);
                    }
                }
            }
        }

        // 2) Credit MATCH steps
        for (int i = 0; i < activeSteps.size(); i++) {
            RoutineStep step = activeSteps.get(i);
            if (step == null || step.completed || !"MATCH".equals(step.type)) continue;
            step.progress = Math.min(step.target, step.progress + 1);
            changed = true;
            if (step.progress >= step.completionThreshold()) {
                completeStep(mc, cfg, routine, i);
            }
            break;
        }

        if (changed) {
            cfg.save();
        }
    }

    private static int liveCreditForTactic(String tacticId, FightMetrics m) {
        if (tacticId == null || m == null) return 0;
        return switch (tacticId) {
            case "stun_slam" -> m.stunSlamsLanded;
            case "lunge_swap" -> m.spearToMaceSwaps;
            case "shield_stun" -> m.shieldDisablesDealt;
            case "xbow_cart", "instacart", "prerail" -> m.tntCartsDetonated;
            case "crystal_combo" -> m.crystalsDetonated;
            case "anchor_bomb" -> m.anchorsDetonated;
            case "w_tap", "s_tap" -> m.sprintResetHits >= 4 ? 2 : (m.sprintResetHits >= 2 ? 1 : 0);
            default -> 0;
        };
    }

    private static void completeStep(Minecraft mc, ModConfig cfg, TrainingRoutine routine, int stepIdx) {
        TrainingDay activeDay = routine.activeDay();
        List<RoutineStep> activeSteps = activeDay != null ? activeDay.steps : routine.steps;
        if (activeSteps == null || stepIdx < 0 || stepIdx >= activeSteps.size()) return;
        RoutineStep step = activeSteps.get(stepIdx);
        step.completed = true;
        int total = activeSteps.size();

        RoutineStep nextStep = null;
        for (RoutineStep s : activeSteps) {
            if (s != null && !s.completed) {
                nextStep = s;
                break;
            }
        }

        boolean wasActiveDrill = step.tacticId != null && !step.tacticId.isBlank()
                && step.tacticId.equals(cfg.activeTrainingTactic);

        String msg;
        if (nextStep == null) {
            if (wasActiveDrill) {
                cfg.activeTrainingTactic = "";
                TacticCatalog.resetStreak();
            }
            if (activeDay != null) {
                activeDay.completed = true;
                int totalDays = Math.max(1, routine.days != null ? routine.days.size() : routine.totalDays);
                if (routine.currentDay < totalDays) {
                    int finishedDay = routine.currentDay;
                    routine.currentDay++;
                    TrainingDay nextDay = routine.activeDay();
                    if (nextDay != null && nextDay.steps != null) {
                        routine.steps = nextDay.steps;
                    }
                    String nextFocus = nextDay != null && nextDay.focusTitle != null ? nextDay.focusTitle : ("Day " + routine.currentDay);
                    msg = "§8[§cTempo Practice§8] §a✔ Day " + finishedDay + "/" + totalDays + " complete! §eUnlocked Day "
                            + routine.currentDay + ": §f" + nextFocus;
                } else {
                    msg = "§8[§cTempo Practice§8] §a★ Full " + totalDays + "-day " + routine.modeName + " plan complete ("
                            + routine.tierPath + ")! §7Open §f; → Practice §7to set your next goal.";
                }
            } else {
                msg = "§8[§cTempo Practice§8] §a✔ Routine complete! §7Open §f; → Practice §7for your next plan.";
            }
        } else {
            if (wasActiveDrill) {
                if ("DRILL".equals(nextStep.type) && nextStep.tacticId != null && !nextStep.tacticId.isBlank()) {
                    cfg.activeTrainingTactic = nextStep.tacticId;
                } else {
                    // Next step is a match/non-drill step — stop firing drill chat feedback
                    cfg.activeTrainingTactic = "";
                }
                TacticCatalog.resetStreak();
            }
            String dayTag = activeDay != null ? ("Day " + activeDay.dayNumber + " · ") : "";
            msg = "§8[§cTempo Practice§8] §a✔ " + dayTag + "Step " + (stepIdx + 1) + "/" + total + " done: §f" + step.title
                    + " §7(" + step.progress + "/" + step.target + ") §8· §eNext: §f" + nextStep.title;
        }
        sendChat(mc, msg);
    }

    private static void sendChat(Minecraft mc, String msg) {
        if (mc == null) return;
        mc.execute(() -> {
            if (mc.player != null) {
                mc.player.displayClientMessage(Component.literal(msg), false);
            }
        });
    }

    private static PvPMode pickTargetMode(List<FightRecord> matches, PvPMode preferred) {
        if (preferred != null && preferred != PvPMode.DUEL) return preferred;
        if (matches == null || matches.isEmpty()) return PvPMode.SWORD;
        Map<PvPMode, Integer> counts = new EnumMap<>(PvPMode.class);
        int limit = Math.min(15, matches.size());
        for (int i = 0; i < limit; i++) {
            PvPMode m = matches.get(i).mode;
            if (m != null) counts.merge(m, 1, Integer::sum);
        }
        PvPMode best = matches.get(0).mode != null ? matches.get(0).mode : PvPMode.SWORD;
        int bestCnt = 0;
        for (Map.Entry<PvPMode, Integer> e : counts.entrySet()) {
            if (e.getValue() > bestCnt) {
                bestCnt = e.getValue();
                best = e.getKey();
            }
        }
        return best;
    }
}
