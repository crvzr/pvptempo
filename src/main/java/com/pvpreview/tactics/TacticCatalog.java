package com.pvpreview.tactics;

import com.pvpreview.model.FightMetrics;
import com.pvpreview.model.FightRecord;
import com.pvpreview.model.PvPMode;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Locale;

/**
 * Curated Minecraft PvP Tactics library + live singleplayer/multiplayer drill feedback.
 */
public final class TacticCatalog {

    public record Tactic(
            String id,
            String category,
            String name,
            String modes,
            String summary,
            String howTo,
            String commonMistake,
            String goalHint
    ) {}

    public static final List<Tactic> ALL = List.of(
            // ── SWORD ──
            new Tactic(
                    "w_tap",
                    "Sword",
                    "W-Tapping",
                    "Sword · Pot · SMP",
                    "Sprint-reset right as your hit lands for full knockback.",
                    "1. Sprint in, swing on full bar\n2. Release Forward right as hit lands\n3. Press Forward again to hold spacing",
                    "Holding Forward nonstop",
                    "Hit lands -> release Forward -> press Forward"
            ),
            new Tactic(
                    "s_tap",
                    "Sword",
                    "S-Tapping",
                    "Sword · Pot · SMP",
                    "Quick Back-tap on hit to freeze forward momentum at max reach.",
                    "1. Sprint in, swing on full bar\n2. Quick-tap Back right as hit lands\n3. Press Forward to step back in",
                    "Holding Back too long",
                    "Hit lands -> tap Back -> Forward back in"
            ),
            new Tactic(
                    "hit_select",
                    "Sword",
                    "Hit Selecting",
                    "Sword · Pot · SMP",
                    "Bait their first hit, then instant counter to steal the combo.",
                    "1. Sprint into range, hold your swing\n2. Let them hit you first\n3. Instant counter-hit (sets up opponent to get a combo on them)",
                    "Swinging first or countering too late",
                    "Bait first hit -> instant counter"
            ),
            new Tactic(
                    "jump_reset",
                    "Sword",
                    "Jump Resetting",
                    "Sword · Pot · SMP",
                    "Jump on the exact hit tick to cut horizontal knockback.",
                    "1. Wait for them to hit you\n2. As soon as you hear the hit, press Jump",
                    "Jumping before the hit connects",
                    "Tap Jump right as you turn red"
            ),

            // ── SHIELD & MELEE ──
            new Tactic(
                    "shield_stun",
                    "Shield & Melee",
                    "Shield Stun",
                    "Axe · SMP · UHC",
                    "Rapid axe double-click to break shield and hit straight through.",
                    "1. Double-tap left click while holding axe\n2. Butterfly clicking works, or two quick clicks",
                    "Single-clicking or swapping off axe",
                    "Rapid axe double-tap"
            ),

            // ── MACE & SPEARMACE ──
            new Tactic(
                    "stun_slam",
                    "Mace & SpearMace",
                    "Stun Slam",
                    "Mace · SpearMace",
                    "Mid-air axe shield break into instant mace slam before landing.",
                    "1. While falling, hold spear\n2. Switch to axe and left click in the same tick\n3. Immediately switch to mace and left click in the same tick",
                    "Touching ground before mace hit",
                    "Air axe break -> instant mace hit"
            ),
            new Tactic(
                    "lunge_swap",
                    "Mace & SpearMace",
                    "Lunge Swapping",
                    "SpearMace",
                    "0-tick attribute swap to chain spear lunges fast.",
                    "1. Hold fast-cooldown slot (fist / pearl / wind charge)\n2. Swap to spear + left click on exact same tick\n3. Swap back",
                    "Swapping & left clicking on different ticks",
                    "Fast slot -> 0-tick spear swap + left click"
            ),

            // ── CART PVP ──
            new Tactic(
                    "instacart",
                    "Cart PvP",
                    "Instacart",
                    "Cart LT · Cart HT",
                    "Bow -> rail -> TNT cart for instant ignition on spawn.",
                    "1. Fire Flame bow straight ahead\n2. Instantly place rail 1-2 blocks ahead\n3. Place TNT cart on rail -> boom",
                    "Rail off arrow line or slow cart",
                    "Fire bow -> rail -> cart (1-2b ahead)"
            ),
            new Tactic(
                    "prerail",
                    "Cart PvP",
                    "Prerail",
                    "Cart LT · Cart HT",
                    "Rail -> Flame bow -> TNT cart.",
                    "1. Place rail at enemy feet\n2. Fire Flame bow straight onto rail\n3. Instant TNT cart on rail -> boom",
                    "Late cart after bow release",
                    "Rail -> fire bow -> instant cart"
            ),
            new Tactic(
                    "xbow_cart",
                    "Cart PvP",
                    "Xbow Cart",
                    "Cart LT · Cart HT",
                    "Pre-loaded crossbow into rail + TNT cart.",
                    "1. Place rail and cart\n2. Place FNS one or two blocks closer to you\n3. Fire xbow at cart",
                    "Missing the FNS line or unloaded crossbow",
                    "Rail + cart -> FNS -> fire xbow at cart"
            ),

            // ── CRYSTAL & ANCHOR ──
            new Tactic(
                    "crystal_combo",
                    "Crystal & Anchor",
                    "Crystal",
                    "Crystal PvP",
                    "Foot-level obby -> End Crystal -> instant pop.",
                    "1. Place obby at enemy foot level\n2. Instant End Crystal on obby\n3. Left click crystal right away\nGood for when enemy is one block above",
                    "Eye-level obby or slow pop",
                    "Foot obby -> crystal -> left click"
            ),
            new Tactic(
                    "anchor_bomb",
                    "Crystal & Anchor",
                    "Anchor Bombing",
                    "Crystal · SMP",
                    "Anchor -> Glowstone charge -> swap off & detonate.",
                    "1. Place Respawn Anchor near feet\n2. Use Glowstone on anchor (1 charge)\n3. Swap off Glowstone -> Use anchor to boom",
                    "Using Glowstone twice",
                    "Anchor -> Glowstone -> swap off -> Use"
            )
    );

    private static int currentStreak = 0;

    private TacticCatalog() {}

    public static Tactic byId(String id) {
        if (id == null || id.isBlank()) return null;
        for (Tactic t : ALL) {
            if (t.id().equals(id)) return t;
        }
        return null;
    }

    public static void resetStreak() {
        currentStreak = 0;
    }

    public static boolean appliesToMode(Tactic t, PvPMode mode) {
        if (t == null || mode == null) return false;
        String m = t.modes() != null ? t.modes().toLowerCase(Locale.ROOT) : "";
        return switch (mode) {
            case SWORD, NETHPOT, DIAPOT -> m.contains("sword") || m.contains("pot");
            case AXE -> m.contains("axe") || m.contains("sword");
            case UHC -> m.contains("uhc") || m.contains("sword") || m.contains("axe");
            case SMP -> m.contains("smp") || m.contains("sword") || m.contains("axe");
            case SPEARMACE -> m.contains("spearmace") || m.contains("mace") || m.contains("axe");
            case MACE -> m.contains("mace") && !m.equals("spearmace");
            case CART_LT, CART_HT -> m.contains("cart");
            case CRYSTAL -> m.contains("crystal");
            case CREEPER -> false;
            case DUEL -> m.contains("sword") || m.contains("axe");
        };
    }

    public static void reportDrillAttempt(Minecraft mc, String activeTacticId, String tacticId, boolean success, String detail) {
        if (mc == null || !mc.isLocalServer() || activeTacticId == null || !activeTacticId.equals(tacticId)) return;
        Tactic t = byId(tacticId);
        if (t == null) return;
        if (success) {
            currentStreak++;
            String msg = "§8[§cPractice · " + t.name() + "§8] §a✓ " + detail
                    + (currentStreak >= 2 ? " §7(Streak: §f" + currentStreak + "§7)" : "");
            sendChat(mc, msg);
            TrainingRoutineManager.onDrillSuccess(mc, tacticId);
        } else {
            currentStreak = 0;
            String msg = "§8[§cPractice · " + t.name() + "§8] §c✗ " + detail;
            sendChat(mc, msg);
        }
    }

    private static void sendChat(Minecraft mc, String msg) {
        mc.execute(() -> {
            if (mc.player != null) {
                mc.player.displayClientMessage(Component.literal(msg), false);
            }
        });
    }

    /**
     * Computes a concise 1-line summary of the player's real saved performance on this tactic.
     */
    public static String playerStatSummary(String tacticId, List<FightRecord> matches) {
        if (matches == null || matches.isEmpty()) return "No matches yet";
        return switch (tacticId) {
            case "stun_slam" -> {
                int landed = 0, att = 0;
                double swapSum = 0; int swapN = 0;
                for (FightRecord f : matches) {
                    if (f.metrics == null) continue;
                    landed += f.metrics.stunSlamsLanded;
                    att += f.metrics.stunSlamAttempts;
                    if (f.metrics.avgAxeToMaceSwapMs != null) { swapSum += f.metrics.avgAxeToMaceSwapMs; swapN++; }
                }
                if (att == 0) yield "No stun slam attempts yet";
                int pct = (int) Math.round((landed * 100.0) / att);
                yield landed + "/" + att + " (" + pct + "%)" + (swapN > 0 ? String.format(Locale.ROOT, " · %.0fms avg swap", swapSum / swapN) : "");
            }
            case "w_tap", "s_tap", "hit_select", "jump_reset" -> {
                double sum = 0; int n = 0;
                for (FightRecord f : matches) {
                    if (f.metrics != null && f.metrics.sprintResetRatePct != null) {
                        sum += f.metrics.sprintResetRatePct; n++;
                    }
                }
                yield n > 0 ? String.format(Locale.ROOT, "Avg %.0f%% sprint resets (%d games)", sum / n, n) : "No melee data yet";
            }
            case "shield_stun" -> {
                int dis = 0;
                for (FightRecord f : matches) {
                    if (f.metrics != null) dis += f.metrics.shieldDisablesDealt;
                }
                yield dis + " shield disables across " + matches.size() + " games";
            }
            case "lunge_swap" -> {
                int swaps = 0, thrusts = 0;
                for (FightRecord f : matches) {
                    if (f.metrics == null) continue;
                    swaps += f.metrics.spearToMaceSwaps;
                    thrusts += f.metrics.spearThrusts + f.metrics.spearCharges;
                }
                yield thrusts > 0 ? swaps + " spear-to-mace swaps · " + thrusts + " spear plays" : "No SpearMace data yet";
            }
            case "instacart", "prerail", "xbow_cart" -> {
                int det = 0, plc = 0;
                for (FightRecord f : matches) {
                    if (f.metrics == null) continue;
                    det += f.metrics.tntCartsDetonated;
                    plc += f.metrics.tntCartsPlaced;
                }
                if (plc == 0) yield "No cart matches yet";
                yield det + "/" + plc + " carts detonated (" + Math.round((det * 100.0) / plc) + "%)";
            }
            case "crystal_combo" -> {
                int det = 0, plc = 0;
                for (FightRecord f : matches) {
                    if (f.metrics == null) continue;
                    det += f.metrics.crystalsDetonated;
                    plc += f.metrics.crystalsPlaced;
                }
                yield plc > 0 ? det + "/" + plc + " crystals detonated" : "No crystal matches yet";
            }
            case "anchor_bomb" -> {
                int det = 0;
                for (FightRecord f : matches) {
                    if (f.metrics != null) det += f.metrics.anchorsDetonated;
                }
                yield det > 0 ? det + " anchors detonated" : "No anchor data yet";
            }
            default -> "Ready to practice";
        };
    }
}
