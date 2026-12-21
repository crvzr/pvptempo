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

    public static class TrainingRoutine {
        public String goalId;
        public String startTier;
        public String goalTier;
        public boolean customPlan;
        public String modeId;
        public String modeName;
        public String tierPath;
        public long generatedAtMs;
        public List<RoutineStep> steps = new ArrayList<>();

        public int completedCount() {
            int c = 0;
            if (steps != null) {
                for (RoutineStep s : steps) {
                    if (s != null && s.completed) c++;
                }
            }
            return c;
        }

        public boolean isAllDone() {
            return steps != null && !steps.isEmpty() && completedCount() >= steps.size();
        }
    }

    private TrainingRoutineManager() {}

    public static TrainingRoutine getOrCreate(ModConfig cfg, List<FightRecord> matches, PvPMode preferredMode) {
        if (cfg == null) return generate(matches, preferredMode);
        if (cfg.trainingRoutine != null && cfg.trainingRoutine.steps != null && !cfg.trainingRoutine.steps.isEmpty()) {
            return cfg.trainingRoutine;
        }
        TrainingRoutine r = generate(matches, preferredMode);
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

    private static TrainingRoutine buildPlanForTierJump(List<FightRecord> matches, PvPMode mode,
                                                        String startTier, String goalTier, int goalIdx, boolean custom) {
        TrainingRoutine routine = new TrainingRoutine();
        routine.customPlan = custom;
        routine.startTier = startTier;
        routine.goalTier = goalTier;
        routine.goalId = mode.name();
        routine.modeId = mode.name();
        routine.modeName = mode.getDisplayName();
        routine.tierPath = startTier + " -> " + goalTier;
        routine.generatedAtMs = System.currentTimeMillis();

        // Scale drill volume & complexity to the selected goal tier
        boolean highTier = goalIdx >= 7;                 // HT2, LT1, HT1
        boolean midTier = goalIdx >= 4 && goalIdx < 7;   // LT3, HT3, LT2
        int primaryReps = highTier ? 8 : (midTier ? 6 : 4);
        int secondaryReps = highTier ? 6 : (midTier ? 5 : 3);
        int duelTarget = highTier ? 5 : (midTier ? 3 : 2);

        // Aggregate recent stats for this mode to enrich reasons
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

        if (mode == PvPMode.SPEARMACE || mode == PvPMode.MACE) {
            String stunReason = stunAtt > 0
                    ? String.format(Locale.ROOT, "Your stun slam rate is %.0f%% (%d/%d) — %s needs clean air-breaks", (stunLand * 100.0) / stunAtt, stunLand, stunAtt, goalTier)
                    : "Core finisher to climb from " + startTier + " to " + goalTier;
            routine.steps.add(new RoutineStep("DRILL", "stun_slam", "Land " + primaryReps + " Stun Slams", stunReason, primaryReps));
            if (mode == PvPMode.SPEARMACE || midTier || highTier) {
                routine.steps.add(new RoutineStep("DRILL", "lunge_swap", "Hit " + secondaryReps + " Lunge Swaps",
                        highTier ? "0-tick attribute swaps are mandatory at " + goalTier : "Builds fast spear-to-mace momentum chains", secondaryReps));
            }
            if (highTier) {
                routine.steps.add(new RoutineStep("DRILL", "shield_stun", "Land " + secondaryReps + " Shield Stuns",
                        "Punish grounded shield holds immediately between drops", secondaryReps));
            }
            routine.steps.add(new RoutineStep("MATCH", "", "Play " + duelTarget + " " + mode.getDisplayName() + " duels",
                    "Convert your " + goalTier + " drill timing in live fights", duelTarget));
        } else if (mode == PvPMode.CART_HT || mode == PvPMode.CART_LT) {
            String cartReason = cartPlc > 0
                    ? String.format(Locale.ROOT, "Cart detonation rate is %.0f%% (%d/%d) — tighten speed for %s", (cartDet * 100.0) / cartPlc, cartDet, cartPlc, goalTier)
                    : "Fast rail-to-cart ignition is the #1 win condition for " + goalTier;
            routine.steps.add(new RoutineStep("DRILL", "prerail", "Complete " + primaryReps + " Pre-Rail setups", cartReason, primaryReps));
            routine.steps.add(new RoutineStep("DRILL", "instacart", "Land " + secondaryReps + " Instacarts",
                    "Bow -> rail -> TNT cart ignition without telegraphing", secondaryReps));
            if (midTier || highTier) {
                routine.steps.add(new RoutineStep("DRILL", "xbow_cart", "Hit " + secondaryReps + " Xbow Carts",
                        "Instant loaded-crossbow burst required at " + goalTier, secondaryReps));
            }
            routine.steps.add(new RoutineStep("MATCH", "", "Play " + duelTarget + " Cart duels",
                    "Bring your ignition speed into live rounds", duelTarget));
        } else if (mode == PvPMode.CRYSTAL) {
            String crysReason = crysPlc > 0
                    ? String.format(Locale.ROOT, "Crystal pop rate is %.0f%% (%d/%d) — sharpen speed for %s", (crysDet * 100.0) / crysPlc, crysDet, crysPlc, goalTier)
                    : "Foot-level obby into instant crystal pop for " + goalTier;
            routine.steps.add(new RoutineStep("DRILL", "crystal_combo", "Land " + primaryReps + " Crystal Combos", crysReason, primaryReps));
            routine.steps.add(new RoutineStep("DRILL", "anchor_bomb", "Land " + secondaryReps + " Anchor Bombs",
                    highTier ? "Mix anchor pressure between crystal chains at " + goalTier : "Fast off-tempo burst pressure", secondaryReps));
            if (highTier) {
                routine.steps.add(new RoutineStep("DRILL", "hit_select", "Hit " + secondaryReps + " Hit Selects",
                        "Control melee spacing before forcing pop windows", secondaryReps));
            }
            routine.steps.add(new RoutineStep("MATCH", "", "Play " + duelTarget + " Crystal duels",
                    "Test your pop speed and totem restock live", duelTarget));
        } else if (mode == PvPMode.AXE || mode == PvPMode.UHC) {
            routine.steps.add(new RoutineStep("DRILL", "shield_stun", "Land " + primaryReps + " Shield Stuns",
                    "Clean axe double-taps win shield trades up to " + goalTier, primaryReps));
            String moveReason = resetAvg >= 0
                    ? String.format(Locale.ROOT, "Sprint resets at %.0f%% — push consistency for %s", resetAvg, goalTier)
                    : "Hold max reach and control knockback between cooldowns";
            routine.steps.add(new RoutineStep("DRILL", "w_tap", "Land " + secondaryReps + " W-Taps", moveReason, secondaryReps));
            if (midTier || highTier) {
                routine.steps.add(new RoutineStep("DRILL", "jump_reset", "Hit " + secondaryReps + " Jump Resets",
                        "Cut incoming knockback on hit tick at " + goalTier, secondaryReps));
            }
            routine.steps.add(new RoutineStep("MATCH", "", "Play " + duelTarget + " " + mode.getDisplayName() + " duels",
                    "Focus on shield timing and clean crit windows", duelTarget));
        } else {
            // Sword, NethPot, DiaPot, SMP, Duel
            String wReason = resetAvg >= 0
                    ? String.format(Locale.ROOT, "Sprint resets at %.0f%% — push toward %s consistency", resetAvg, goalTier)
                    : "Core spacing mechanic to climb from " + startTier + " to " + goalTier;
            routine.steps.add(new RoutineStep("DRILL", "w_tap", "Land " + primaryReps + " W-Taps", wReason, primaryReps));
            if (midTier || highTier) {
                String hitReason = hitAvg >= 0
                        ? String.format(Locale.ROOT, "Hit confirm at %.0f%% — bait first hit to steal combos for %s", hitAvg, goalTier)
                        : "Steal combo priority against aggressive " + goalTier + " players";
                routine.steps.add(new RoutineStep("DRILL", "hit_select", "Land " + secondaryReps + " Hit Selects", hitReason, secondaryReps));
                routine.steps.add(new RoutineStep("DRILL", "jump_reset", "Hit " + secondaryReps + " Jump Resets",
                        "Kill horizontal knockback on the hit tick", secondaryReps));
            } else {
                routine.steps.add(new RoutineStep("DRILL", "s_tap", "Land " + secondaryReps + " S-Taps",
                        "Freeze momentum at max reach to hold combos", secondaryReps));
            }
            routine.steps.add(new RoutineStep("MATCH", "", "Play " + duelTarget + " " + mode.getDisplayName() + " duels",
                    "Apply your " + goalTier + " drills in live fights", duelTarget));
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
        boolean changed = false;
        for (int i = 0; i < routine.steps.size(); i++) {
            RoutineStep step = routine.steps.get(i);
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
        boolean changed = false;
        FightMetrics m = fight.metrics;

        // 1) Credit live-match execution towards DRILL steps too (e.g. landing stun slams in real duels)
        if (m != null) {
            for (int i = 0; i < routine.steps.size(); i++) {
                RoutineStep step = routine.steps.get(i);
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
        for (int i = 0; i < routine.steps.size(); i++) {
            RoutineStep step = routine.steps.get(i);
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
        RoutineStep step = routine.steps.get(stepIdx);
        step.completed = true;
        int total = routine.steps.size();
        int done = routine.completedCount();

        // Find next incomplete step
        RoutineStep nextStep = null;
        for (RoutineStep s : routine.steps) {
            if (s != null && !s.completed) {
                nextStep = s;
                break;
            }
        }

        String msg;
        if (nextStep == null) {
            msg = "§8[§cTempo Practice§8] §a✔ Routine complete (" + done + "/" + total + ")! §7Open §f; → Practice §7for your next plan.";
        } else {
            // Auto-advance active drill if the completed step was active and next step is a drill
            if ("DRILL".equals(nextStep.type) && nextStep.tacticId != null && !nextStep.tacticId.isBlank()
                    && step.tacticId != null && step.tacticId.equals(cfg.activeTrainingTactic)) {
                cfg.activeTrainingTactic = nextStep.tacticId;
            }
            msg = "§8[§cTempo Practice§8] §a✔ Step " + (stepIdx + 1) + "/" + total + " done: §f" + step.title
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
