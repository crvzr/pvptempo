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

    public enum PlanGoal {
        AUTO("AUTO", "Auto", null),
        SPEARMACE("SPEARMACE", "SpearMace", PvPMode.SPEARMACE),
        CART("CART", "Cart", PvPMode.CART_LT),
        CRYSTAL("CRYSTAL", "Crystal", PvPMode.CRYSTAL),
        SWORD("SWORD", "Sword", PvPMode.SWORD),
        AXE("AXE", "Axe", PvPMode.AXE),
        POT("POT", "Pot", PvPMode.NETHPOT);

        public final String id;
        public final String label;
        public final PvPMode forcedMode;

        PlanGoal(String id, String label, PvPMode forcedMode) {
            this.id = id;
            this.label = label;
            this.forcedMode = forcedMode;
        }

        public static PlanGoal fromId(String id) {
            if (id == null || id.isBlank()) return AUTO;
            for (PlanGoal g : values()) {
                if (g.id.equalsIgnoreCase(id)) return g;
            }
            return AUTO;
        }
    }

    public static class TrainingRoutine {
        public String goalId;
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
        PlanGoal curGoal = (cfg != null && cfg.trainingRoutine != null)
                ? PlanGoal.fromId(cfg.trainingRoutine.goalId) : PlanGoal.AUTO;
        return selectGoal(cfg, matches, preferredMode, curGoal);
    }

    public static TrainingRoutine selectGoal(ModConfig cfg, List<FightRecord> matches, PvPMode preferredMode, PlanGoal goal) {
        PlanGoal g = goal != null ? goal : PlanGoal.AUTO;
        TrainingRoutine r = generate(matches, g.forcedMode != null ? g.forcedMode : preferredMode, g);
        if (cfg != null) {
            cfg.trainingRoutine = r;
            cfg.save();
        }
        return r;
    }

    public static TrainingRoutine generate(List<FightRecord> matches, PvPMode preferredMode) {
        return generate(matches, preferredMode, PlanGoal.AUTO);
    }

    public static TrainingRoutine generate(List<FightRecord> matches, PvPMode preferredMode, PlanGoal goal) {
        PlanGoal g = goal != null ? goal : PlanGoal.AUTO;
        PvPMode mode = g.forcedMode != null ? g.forcedMode : pickTargetMode(matches, preferredMode);
        TierEstimator.TierResult modeTier = TierEstimator.estimateForMode(matches, mode);
        TierEstimator.TierResult overallTier = TierEstimator.estimateOverall(matches);
        TierEstimator.TierResult cur = !"Unranked".equals(modeTier.label()) ? modeTier : overallTier;
        String nextTier = TierEstimator.nextTierLabel(cur.label());

        TrainingRoutine routine = new TrainingRoutine();
        routine.goalId = g.id;
        routine.modeId = mode.name();
        routine.modeName = mode.getDisplayName();
        routine.tierPath = cur.label() + " -> " + nextTier;
        routine.generatedAtMs = System.currentTimeMillis();

        // Aggregate recent stats for this mode to pick the most relevant drills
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
                    ? String.format(Locale.ROOT, "Your stun slam rate is %.0f%% (%d/%d) — LT1/HT1 hits 60-75%%", (stunLand * 100.0) / stunAtt, stunLand, stunAtt)
                    : "Core finisher for " + mode.getDisplayName() + " (LT1/HT1 converts 60-75%)";
            routine.steps.add(new RoutineStep("DRILL", "stun_slam", "Land 5 Stun Slams in Practice", stunReason, 5));
            routine.steps.add(new RoutineStep("DRILL", "lunge_swap", "Hit 4 Spear-to-Mace Swaps", "Builds fast mid-air swap timing under 180ms", 4));
            routine.steps.add(new RoutineStep("MATCH", "", "Play 3 " + mode.getDisplayName() + " duels", "Apply your stun slam & swap timing against real opponents", 3));
        } else if (mode == PvPMode.CART_HT || mode == PvPMode.CART_LT) {
            String cartReason = cartPlc > 0
                    ? String.format(Locale.ROOT, "Cart detonation rate is %.0f%% (%d/%d) — LT1/HT1 hits 70-85%%", (cartDet * 100.0) / cartPlc, cartDet, cartPlc)
                    : "Fast rail-to-cart-to-bow ignition is the #1 win condition in Cart";
            routine.steps.add(new RoutineStep("DRILL", "xbow_cart", "Hit 5 Crossbow Cart detonations", cartReason, 5));
            routine.steps.add(new RoutineStep("DRILL", "prerail", "Complete 4 Pre-Rail setups", "Cuts cart-to-bow ignition below 320ms", 4));
            routine.steps.add(new RoutineStep("MATCH", "", "Play 3 " + mode.getDisplayName() + " duels", "Bring your ignition speed into live matches", 3));
        } else if (mode == PvPMode.CRYSTAL) {
            String crysReason = crysPlc > 0
                    ? String.format(Locale.ROOT, "Crystal pop rate is %.0f%% (%d/%d) — tighten obby-to-pop speed", (crysDet * 100.0) / crysPlc, crysDet, crysPlc)
                    : "Fast obby-to-crystal placement and pop speed";
            routine.steps.add(new RoutineStep("DRILL", "crystal_combo", "Land 5 Crystal Combos", crysReason, 5));
            routine.steps.add(new RoutineStep("DRILL", "anchor_bomb", "Land 4 Anchor Bombs", "Adds fast off-tempo burst pressure", 4));
            routine.steps.add(new RoutineStep("MATCH", "", "Play 3 Crystal duels", "Test your pace and totem restock speed live", 3));
        } else if (mode == PvPMode.AXE || mode == PvPMode.UHC) {
            routine.steps.add(new RoutineStep("DRILL", "shield_stun", "Land 5 Shield Stuns", "Clean axe double-taps win shield trades immediately", 5));
            String moveReason = resetAvg >= 0
                    ? String.format(Locale.ROOT, "Sprint resets at %.0f%% (LT1/HT1: 55-68%%)", resetAvg)
                    : "Hold max reach and control knockback between cooldowns";
            routine.steps.add(new RoutineStep("DRILL", "w_tap", "Land 5 W-Tap resets", moveReason, 5));
            routine.steps.add(new RoutineStep("MATCH", "", "Play 3 " + mode.getDisplayName() + " duels", "Focus on punishing every shield disable", 3));
        } else {
            // Sword, NethPot, DiaPot, SMP, Duel
            String wReason = resetAvg >= 0
                    ? String.format(Locale.ROOT, "Sprint resets at %.0f%% — LT1/HT1 hits 55-68%%", resetAvg)
                    : "Clean sprint resets hold combo spacing (LT1/HT1: 55-68%)";
            String hitReason = hitAvg >= 0
                    ? String.format(Locale.ROOT, "Hit confirm at %.0f%% — LT1/HT1 hits 74-82%%", hitAvg)
                    : "Baiting the first hit steals trades against aggressive players";
            routine.steps.add(new RoutineStep("DRILL", "w_tap", "Land 5 W-Tap resets", wReason, 5));
            routine.steps.add(new RoutineStep("DRILL", "hit_select", "Land 4 Hit Selects", hitReason, 4));
            routine.steps.add(new RoutineStep("MATCH", "", "Play 3 " + mode.getDisplayName() + " duels", "Focus on first-hit control and clean spacing", 3));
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
