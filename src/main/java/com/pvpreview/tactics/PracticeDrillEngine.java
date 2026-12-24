package com.pvpreview.tactics;

import com.pvpreview.tracker.ModeDetector;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.vehicle.minecart.MinecartTNT;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Ground-truth singleplayer Practice Mode engine.
 * Verifies real Minecraft entities (spawned arrows, spawned/detonated TNT carts, crystals,
 * teleports, hurt ticks, and key transitions) so practice feedback has zero false positives.
 * Strictly disabled on multiplayer servers (!mc.isLocalServer()).
 */
public final class PracticeDrillEngine {

    private String lastTacticId = "";

    // World entity tracking for ground-truth verification
    private final Set<Integer> seenArrowIds = new HashSet<>();
    private final Set<Integer> seenCartIds = new HashSet<>();
    private final Set<Integer> seenCrystalIds = new HashSet<>();
    private boolean initializedEntities = false;

    // Movement / input state
    private boolean prevForward = false;
    private boolean prevBack = false;
    private boolean prevLeft = false;
    private boolean prevRight = false;
    private boolean prevJump = false;
    private int prevHurtTime = 0;
    private Vec3 prevPos = null;

    // Melee / movement drill timers
    private long lastWReleaseMs = 0L;
    private long lastSTapMs = 0L;
    private long lastJumpPressMs = 0L;
    private long lastSelfHurtMs = 0L;
    private long pendingSprintHitMs = 0L;
    private double pendingSprintHitCd = 100.0;
    private long pendingJumpResetHurtMs = 0L;
    private long pendingMomentumHurtMs = 0L;
    private boolean momentumPrevLeft = false;
    private boolean momentumPrevRight = false;
    private long pendingShieldPunishMs = 0L;
    private long pendingLungeSwapMs = 0L;
    private int prevSelectedSlot = -1;
    private String prevSlotItemId = "";
    private long lastSwapToSpearMs = 0L;
    private int lastSwapToSpearTick = -1;
    private long pendingLungeSwingMs = 0L;
    private int pendingLungeSwingTick = -1;
    private int pendingLungeVerifyTick = -1;
    private double preLungeHorizSpeed = 0.0;

    // Cart drill state machine (verified by real arrows & real MinecartTNT spawn/detonation)
    private long lastArrowSpawnMs = 0L;
    private boolean lastArrowWasCrossbow = false;
    private long lastCrossbowFireClickMs = 0L;
    private long lastRailPlaceMs = 0L;
    private long pendingInstacartArrowMs = 0L;
    private int pendingInstacartArrowId = -1;
    private long pendingInstacartRailMs = 0L;
    private long pendingInstacartCartClickMs = 0L;
    private long pendingInstacartCartMs = 0L;
    private int pendingInstacartCartId = -1;

    private long pendingPrerailRailMs = 0L;
    private long pendingPrerailArrowMs = 0L;
    private int pendingPrerailArrowId = -1;
    private long pendingPrerailCartClickMs = 0L;
    private long pendingPrerailCartMs = 0L;
    private int pendingPrerailCartId = -1;

    private long pendingXbowRailMs = 0L;
    private long pendingXbowCartMs = 0L;
    private int pendingXbowCartId = -1;
    private long pendingXbowShotMs = 0L;

    // Crystal / Anchor / Pearl drill timers
    private long pendingObbyMs = 0L;
    private long pendingCrystalSpawnMs = 0L;
    private int pendingCrystalId = -1;
    private static final class TrackedAnchor {
        long placedMs;
        long chargedMs;
        int charge;
        boolean warnedDouble;
        boolean warnedUncharged;
        boolean warnedUndetonated;
        TrackedAnchor(long placedMs, int charge) {
            this.placedMs = placedMs;
            this.charge = charge;
            this.chargedMs = charge > 0 ? placedMs : 0L;
        }
    }
    private final Map<BlockPos, TrackedAnchor> trackedAnchors = new HashMap<>();
    private boolean initializedAnchors = false;
    private long lastPearlThrowMs = 0L;
    private long pendingPearlCatchUpMs = 0L;
    private long pendingPearlCatchBoostMs = 0L;

    public void reset() {
        seenArrowIds.clear();
        seenCartIds.clear();
        seenCrystalIds.clear();
        initializedEntities = false;
        pendingSprintHitMs = 0L;
        pendingJumpResetHurtMs = 0L;
        pendingMomentumHurtMs = 0L;
        pendingShieldPunishMs = 0L;
        pendingLungeSwapMs = 0L;
        prevSelectedSlot = -1;
        prevSlotItemId = "";
        lastSwapToSpearMs = 0L;
        lastSwapToSpearTick = -1;
        pendingLungeSwingMs = 0L;
        pendingLungeSwingTick = -1;
        pendingLungeVerifyTick = -1;
        preLungeHorizSpeed = 0.0;
        clearCartStates();
        pendingObbyMs = 0L;
        pendingCrystalSpawnMs = 0L;
        pendingCrystalId = -1;
        trackedAnchors.clear();
        initializedAnchors = false;
        lastPearlThrowMs = 0L;
        pendingPearlCatchUpMs = 0L;
        pendingPearlCatchBoostMs = 0L;
    }

    private void clearCartStates() {
        pendingInstacartArrowMs = 0L;
        pendingInstacartArrowId = -1;
        pendingInstacartRailMs = 0L;
        pendingInstacartCartClickMs = 0L;
        pendingInstacartCartMs = 0L;
        pendingInstacartCartId = -1;
        pendingPrerailRailMs = 0L;
        pendingPrerailArrowMs = 0L;
        pendingPrerailArrowId = -1;
        pendingPrerailCartClickMs = 0L;
        pendingPrerailCartMs = 0L;
        pendingPrerailCartId = -1;
        pendingXbowRailMs = 0L;
        pendingXbowCartMs = 0L;
        pendingXbowCartId = -1;
        pendingXbowShotMs = 0L;
    }

    public void onTick(Minecraft mc, String activeTactic) {
        if (mc == null || !mc.isLocalServer() || mc.player == null || mc.level == null
                || activeTactic == null || activeTactic.isBlank()) {
            if (!lastTacticId.isEmpty()) {
                reset();
                lastTacticId = "";
            }
            return;
        }
        if (!activeTactic.equals(lastTacticId)) {
            reset();
            lastTacticId = activeTactic;
        }

        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;
        long now = System.currentTimeMillis();

        // 1. Track real key transitions
        boolean fwd = mc.options.keyUp.isDown();
        boolean back = mc.options.keyDown.isDown();
        boolean left = mc.options.keyLeft.isDown();
        boolean right = mc.options.keyRight.isDown();
        boolean jump = mc.options.keyJump.isDown();

        if (prevForward && !fwd) lastWReleaseMs = now;
        if (!prevBack && back) lastSTapMs = now;
        if (!prevJump && jump) lastJumpPressMs = now;

        // 1b. Track hotbar slot changes to Spear ONLY (0-tick same-tick check, works with ANY keybinds)
        int curSlot = player.getInventory().getSelectedSlot();
        int curTick = player.tickCount;
        String curItemId = ModeDetector.itemId(player.getMainHandItem());
        if (prevSelectedSlot != -1 && (curSlot != prevSelectedSlot || !curItemId.equals(prevSlotItemId))) {
            boolean prevSpear = prevSlotItemId.contains("spear");
            boolean curSpear = curItemId.contains("spear");
            if (!prevSpear && curSpear) {
                lastSwapToSpearMs = now;
                lastSwapToSpearTick = curTick;
                if ("lunge_swap".equals(activeTactic) && pendingLungeSwingMs > 0 && (now - pendingLungeSwingMs) <= 200L) {
                    int tickDiff = curTick - pendingLungeSwingTick;
                    long ms = now - pendingLungeSwingMs;
                    pendingLungeSwingMs = 0L;
                    pendingLungeSwingTick = -1;
                    if (tickDiff == 0) {
                        pendingLungeVerifyTick = curTick;
                        preLungeHorizSpeed = player.getDeltaMovement().horizontalDistance();
                    } else {
                        TacticCatalog.reportDrillAttempt(mc, activeTactic, "lunge_swap", false,
                                String.format(Locale.ROOT, "Too slow (%d tick%s / %dms) — must be same tick (0-tick)", tickDiff, tickDiff == 1 ? "" : "s", ms));
                    }
                }
            } else {
                // Any swap to a non-spear item clears pending Spear swap state
                lastSwapToSpearMs = 0L;
                lastSwapToSpearTick = -1;
            }
        }
        prevSelectedSlot = curSlot;
        prevSlotItemId = curItemId;

        // 1c. Ground-truth Lunge velocity verification (only pass if Minecraft actually launched you forward!)
        if ("lunge_swap".equals(activeTactic) && pendingLungeVerifyTick >= 0) {
            Vec3 vel = player.getDeltaMovement();
            Vec3 look = player.getLookAngle();
            double horiz = vel.horizontalDistance();
            double lookHoriz = Math.hypot(look.x, look.z);
            double fwdVel = lookHoriz > 1e-4 ? (vel.x * look.x + vel.z * look.z) / lookHoriz : horiz;
            boolean lunged = (fwdVel >= 0.42 && (horiz - preLungeHorizSpeed) >= 0.16) || fwdVel >= 0.58;
            if (lunged) {
                pendingLungeVerifyTick = -1;
                TacticCatalog.reportDrillAttempt(mc, activeTactic, "lunge_swap", true,
                        "Clean Lunge Swap! (0-tick lunge verified)");
            } else if (curTick - pendingLungeVerifyTick >= 3) {
                pendingLungeVerifyTick = -1;
                TacticCatalog.reportDrillAttempt(mc, activeTactic, "lunge_swap", false,
                        "Lunge didn't trigger — need faster timing (swap + Attack closer together)");
            }
        }

        // 2. Track real world entities (arrows, TNT carts, end crystals)
        AABB box = player.getBoundingBox().inflate(18.0);
        Set<Integer> curArrows = new HashSet<>();
        for (AbstractArrow arr : level.getEntitiesOfClass(AbstractArrow.class, box)) {
            int id = arr.getId();
            curArrows.add(id);
            if (initializedEntities && !seenArrowIds.contains(id)) {
                boolean mine = arr.getOwner() == player
                        || (arr.tickCount <= 6 && arr.position().distanceTo(player.getEyePosition()) <= 4.5);
                if (mine) {
                    onRealArrowSpawned(mc, activeTactic, id, now);
                }
            }
        }
        // Catch 0-tick instant cart detonations where the cart spawns & explodes on the exact same tick
        if (initializedEntities) {
            if ("instacart".equals(activeTactic) && pendingInstacartCartClickMs > 0 && pendingInstacartCartMs == 0
                    && pendingInstacartArrowId != -1 && !curArrows.contains(pendingInstacartArrowId)
                    && (now - pendingInstacartCartClickMs) <= 350L) {
                long totalMs = pendingInstacartCartClickMs - pendingInstacartArrowMs;
                clearCartStates();
                TacticCatalog.reportDrillAttempt(mc, activeTactic, "instacart", true,
                        String.format(Locale.ROOT, "Clean Instacart! (instant boom in %dms)", totalMs));
            } else if ("prerail".equals(activeTactic) && pendingPrerailCartClickMs > 0 && pendingPrerailCartMs == 0
                    && pendingPrerailArrowId != -1 && !curArrows.contains(pendingPrerailArrowId)
                    && (now - pendingPrerailCartClickMs) <= 350L) {
                long totalMs = pendingPrerailCartClickMs - pendingPrerailArrowMs;
                clearCartStates();
                TacticCatalog.reportDrillAttempt(mc, activeTactic, "prerail", true,
                        String.format(Locale.ROOT, "Clean Prerail! (instant boom in %dms)", totalMs));
            }
        }
        seenArrowIds.clear();
        seenArrowIds.addAll(curArrows);

        Set<Integer> curCarts = new HashSet<>();
        for (MinecartTNT cart : level.getEntitiesOfClass(MinecartTNT.class, box)) {
            int id = cart.getId();
            curCarts.add(id);
            if (initializedEntities && !seenCartIds.contains(id) && cart.position().distanceTo(player.position()) <= 8.0) {
                onRealCartSpawned(mc, activeTactic, id, now);
            }
        }
        if (initializedEntities) {
            for (Integer oldId : seenCartIds) {
                if (!curCarts.contains(oldId)) {
                    onRealCartDetonated(mc, activeTactic, oldId, now);
                }
            }
        }
        seenCartIds.clear();
        seenCartIds.addAll(curCarts);

        Set<Integer> curCrystals = new HashSet<>();
        for (EndCrystal cry : level.getEntitiesOfClass(EndCrystal.class, box)) {
            int id = cry.getId();
            curCrystals.add(id);
            if (initializedEntities && !seenCrystalIds.contains(id) && cry.position().distanceTo(player.position()) <= 8.0) {
                onRealCrystalSpawned(activeTactic, id, now);
            }
        }
        if (initializedEntities) {
            for (Integer oldId : seenCrystalIds) {
                if (!curCrystals.contains(oldId)) {
                    onRealCrystalPopped(mc, activeTactic, oldId, now);
                }
            }
        }
        seenCrystalIds.clear();
        seenCrystalIds.addAll(curCrystals);
        initializedEntities = true;

        // 3. Track self hurt tick (for Jump Reset, Hit Select, Momentum Break)
        boolean tookHit = player.hurtTime > prevHurtTime && player.hurtTime >= 8;
        if (tookHit) {
            lastSelfHurtMs = now;
            if ("jump_reset".equals(activeTactic)) {
                if ((now - lastJumpPressMs) <= 120L) {
                    TacticCatalog.reportDrillAttempt(mc, activeTactic, "jump_reset", true, "Clean Jump Reset! (jumped on hit tick)");
                } else {
                    pendingJumpResetHurtMs = now;
                }
            } else if ("momentum_break".equals(activeTactic)) {
                pendingMomentumHurtMs = now;
                momentumPrevLeft = left;
                momentumPrevRight = right;
            }
        }
        prevHurtTime = player.hurtTime;

        // 4. Track Ender Pearl teleport catch (Pearl Catches: look straight up + pearl -> wind charge -> mid-air catch)
        Vec3 curPos = player.position();
        if (prevPos != null && lastPearlThrowMs > 0 && (now - lastPearlThrowMs) <= 6000L
                && curPos.distanceTo(prevPos) > 3.5) {
            lastPearlThrowMs = 0L;
            if ("pearl_catch".equals(activeTactic)) {
                if (pendingPearlCatchBoostMs > 0 && (now - pendingPearlCatchBoostMs) <= 5000L) {
                    long ms = pendingPearlCatchBoostMs - pendingPearlCatchUpMs;
                    pendingPearlCatchUpMs = 0L;
                    pendingPearlCatchBoostMs = 0L;
                    TacticCatalog.reportDrillAttempt(mc, activeTactic, "pearl_catch", true,
                            String.format(Locale.ROOT, "Clean Pearl Catch! (wind charge %dms after pearl)", ms));
                } else if (pendingPearlCatchUpMs > 0) {
                    pendingPearlCatchUpMs = 0L;
                    TacticCatalog.reportDrillAttempt(mc, activeTactic, "pearl_catch", false,
                            "Pearl landed without Wind Charge boost");
                }
            }
        }
        prevPos = curPos;

        // 4b. Pure world-block ground-truth scanner for Anchor Bombing (works with any hand / offhand / empty hand!)
        if ("anchor_bomb".equals(activeTactic)) {
            BlockPos center = player.blockPosition();
            Set<BlockPos> found = new HashSet<>();
            for (int dx = -6; dx <= 6; dx++) {
                for (int dy = -3; dy <= 4; dy++) {
                    for (int dz = -6; dz <= 6; dz++) {
                        BlockPos bp = center.offset(dx, dy, dz);
                        BlockState st = level.getBlockState(bp);
                        if (st.is(Blocks.RESPAWN_ANCHOR)) {
                            BlockPos imm = bp.immutable();
                            found.add(imm);
                            int ch = st.getValue(RespawnAnchorBlock.CHARGE);
                            TrackedAnchor ta = trackedAnchors.get(imm);
                            if (ta == null) {
                                trackedAnchors.put(imm, new TrackedAnchor(now, ch));
                            } else {
                                if (ch > ta.charge) {
                                    if (ta.charge >= 1 && !ta.warnedDouble) {
                                        ta.warnedDouble = true;
                                        TacticCatalog.reportDrillAttempt(mc, activeTactic, "anchor_bomb", false,
                                                "Charged anchor twice — swap off Glowstone to detonate");
                                    } else if (ta.charge == 0) {
                                        ta.chargedMs = now;
                                    }
                                    ta.charge = ch;
                                }
                            }
                        }
                    }
                }
            }
            if (initializedAnchors) {
                Iterator<Map.Entry<BlockPos, TrackedAnchor>> ait = trackedAnchors.entrySet().iterator();
                while (ait.hasNext()) {
                    Map.Entry<BlockPos, TrackedAnchor> e = ait.next();
                    BlockPos ap = e.getKey();
                    TrackedAnchor ta = e.getValue();
                    if (!found.contains(ap)) {
                        ait.remove();
                        // Anchor vanished! If it was placed/charged recently and is now air (exploded!), count it!
                        boolean recent = (now - ta.placedMs) <= 4000L;
                        if (recent && level.getBlockState(ap).isAir()) {
                            long ms = now - ta.placedMs;
                            TacticCatalog.reportDrillAttempt(mc, activeTactic, "anchor_bomb", true,
                                    String.format(Locale.ROOT, "Clean Anchor Bomb! (%dms)", ms));
                        }
                    } else if (ta.charge >= 1 && !ta.warnedUndetonated && (now - ta.chargedMs) > 1500L) {
                        ta.warnedUndetonated = true;
                        TacticCatalog.reportDrillAttempt(mc, activeTactic, "anchor_bomb", false,
                                "Charged anchor, didn't swap off Glowstone to detonate");
                    } else if (ta.charge == 0 && !ta.warnedUncharged && (now - ta.placedMs) > 1500L) {
                        ta.warnedUncharged = true;
                        TacticCatalog.reportDrillAttempt(mc, activeTactic, "anchor_bomb", false,
                                "Placed anchor, didn't charge with Glowstone in time");
                    }
                }
            }
            initializedAnchors = true;
        }

        // 5. Evaluate pending windows & incomplete sequence timeouts
        evaluateTimeouts(mc, player, activeTactic, now, fwd, back, left, right, jump);

        prevForward = fwd;
        prevBack = back;
        prevLeft = left;
        prevRight = right;
        prevJump = jump;
    }

    private void onRealArrowSpawned(Minecraft mc, String activeTactic, int arrowId, long now) {
        lastArrowSpawnMs = now;
        lastArrowWasCrossbow = (now - lastCrossbowFireClickMs) <= 300L;

        if ("instacart".equals(activeTactic) && !lastArrowWasCrossbow) {
            pendingInstacartArrowMs = now;
            pendingInstacartArrowId = arrowId;
            pendingInstacartRailMs = 0L;
            pendingInstacartCartClickMs = 0L;
            pendingInstacartCartMs = 0L;
            pendingInstacartCartId = -1;
        } else if ("prerail".equals(activeTactic) && !lastArrowWasCrossbow) {
            if (pendingPrerailRailMs > 0 && (now - pendingPrerailRailMs) <= 2500L) {
                pendingPrerailArrowMs = now;
                pendingPrerailArrowId = arrowId;
                pendingPrerailCartClickMs = 0L;
            } else {
                TacticCatalog.reportDrillAttempt(mc, activeTactic, "prerail", false,
                        "Place the rail first, then fire your Flame bow");
            }
        } else if ("xbow_cart".equals(activeTactic) && lastArrowWasCrossbow) {
            if (pendingXbowCartMs > 0 && (now - pendingXbowCartMs) <= 1500L) {
                pendingXbowShotMs = now;
            }
        }
    }

    private void onRealCartSpawned(Minecraft mc, String activeTactic, int cartId, long now) {
        if ("instacart".equals(activeTactic)) {
            if (pendingInstacartArrowMs > 0 && (now - pendingInstacartArrowMs) <= 1500L
                    && pendingInstacartRailMs >= pendingInstacartArrowMs) {
                pendingInstacartCartMs = now;
                pendingInstacartCartId = cartId;
            } else {
                TacticCatalog.reportDrillAttempt(mc, activeTactic, "instacart", false,
                        "Fire your Flame bow straight ahead first, then rail -> cart");
                clearCartStates();
            }
        } else if ("prerail".equals(activeTactic)) {
            if (pendingPrerailArrowMs > 0 && (now - pendingPrerailArrowMs) <= 1200L) {
                pendingPrerailCartMs = now;
                pendingPrerailCartId = cartId;
            } else {
                TacticCatalog.reportDrillAttempt(mc, activeTactic, "prerail", false,
                        "Place rail -> fire Flame bow -> then drop cart");
                clearCartStates();
            }
        } else if ("xbow_cart".equals(activeTactic)) {
            if (pendingXbowRailMs > 0 && (now - pendingXbowRailMs) <= 1500L) {
                pendingXbowCartMs = now;
                pendingXbowCartId = cartId;
                pendingXbowShotMs = 0L;
            }
        }
    }

    private void onRealCartDetonated(Minecraft mc, String activeTactic, int cartId, long now) {
        if ("instacart".equals(activeTactic) && pendingInstacartCartMs > 0 && cartId == pendingInstacartCartId) {
            long totalMs = pendingInstacartCartMs - pendingInstacartArrowMs;
            clearCartStates();
            TacticCatalog.reportDrillAttempt(mc, activeTactic, "instacart", true,
                    String.format(Locale.ROOT, "Clean Instacart! (bow -> rail -> cart -> boom in %dms)", totalMs));
        } else if ("prerail".equals(activeTactic) && pendingPrerailCartMs > 0 && cartId == pendingPrerailCartId) {
            long totalMs = pendingPrerailCartMs - pendingPrerailArrowMs;
            clearCartStates();
            TacticCatalog.reportDrillAttempt(mc, activeTactic, "prerail", true,
                    String.format(Locale.ROOT, "Clean Prerail! (rail -> bow -> cart -> boom in %dms)", totalMs));
        } else if ("xbow_cart".equals(activeTactic) && pendingXbowCartMs > 0 && cartId == pendingXbowCartId) {
            boolean firedAfterCart = pendingXbowShotMs > 0
                    || (lastCrossbowFireClickMs >= pendingXbowCartMs && (now - lastCrossbowFireClickMs) <= 1200L);
            if (!firedAfterCart) {
                clearCartStates();
                TacticCatalog.reportDrillAttempt(mc, activeTactic, "xbow_cart", false,
                        "Cart disappeared without a crossbow shot");
                return;
            }
            long totalMs = (pendingXbowShotMs > 0 ? pendingXbowShotMs : lastCrossbowFireClickMs) - pendingXbowCartMs;
            clearCartStates();
            TacticCatalog.reportDrillAttempt(mc, activeTactic, "xbow_cart", true,
                    String.format(Locale.ROOT, "Clean Xbow Cart! (boom in %dms)", totalMs));
        }
    }

    private void onRealCrystalSpawned(String activeTactic, int crystalId, long now) {
        if ("crystal_combo".equals(activeTactic)) {
            pendingCrystalSpawnMs = now;
            pendingCrystalId = crystalId;
            if (pendingObbyMs > 0 && (now - pendingObbyMs) > 1500L) {
                pendingObbyMs = 0L;
            }
        }
    }

    private void onRealCrystalPopped(Minecraft mc, String activeTactic, int crystalId, long now) {
        if ("crystal_combo".equals(activeTactic) && pendingCrystalSpawnMs > 0 && crystalId == pendingCrystalId) {
            long start = pendingObbyMs > 0 ? pendingObbyMs : pendingCrystalSpawnMs;
            long ms = now - start;
            pendingObbyMs = 0L;
            pendingCrystalSpawnMs = 0L;
            pendingCrystalId = -1;
            TacticCatalog.reportDrillAttempt(mc, activeTactic, "crystal_combo", true,
                    String.format(Locale.ROOT, "Clean Crystal! (%dms)", ms));
        }
    }

    public void onItemUse(Minecraft mc, String activeTactic, ItemStack stack) {
        if (mc == null || !mc.isLocalServer() || stack == null || stack.isEmpty()
                || activeTactic == null || activeTactic.isBlank()) return;
        long now = System.currentTimeMillis();
        if (stack.is(Items.CROSSBOW) && CrossbowItem.isCharged(stack)) {
            lastCrossbowFireClickMs = now;
        } else if (stack.is(Items.ENDER_PEARL)) {
            lastPearlThrowMs = now;
            if ("pearl_catch".equals(activeTactic) && mc.player != null) {
                if (mc.player.getXRot() <= -50.0f) {
                    pendingPearlCatchUpMs = now;
                    pendingPearlCatchBoostMs = 0L;
                } else {
                    pendingPearlCatchUpMs = 0L;
                    TacticCatalog.reportDrillAttempt(mc, activeTactic, "pearl_catch", false,
                            "Look straight up when throwing your pearl");
                }
            }
        } else if (stack.is(Items.WIND_CHARGE) && "pearl_catch".equals(activeTactic)) {
            if (pendingPearlCatchUpMs > 0 && (now - pendingPearlCatchUpMs) <= 1500L) {
                pendingPearlCatchBoostMs = now;
            }
        } else if (ModeDetector.itemId(stack).contains("spear") && "lunge_swap".equals(activeTactic)) {
            pendingLungeSwapMs = now;
        }
    }

    public void onBlockPlaceUse(Minecraft mc, String activeTactic, ItemStack stack, BlockPos clickedPos) {
        if (mc == null || !mc.isLocalServer() || mc.level == null
                || activeTactic == null || activeTactic.isBlank()) return;
        long now = System.currentTimeMillis();
        if (stack == null || stack.isEmpty()) return;
        String id = ModeDetector.itemId(stack);

        if (id.contains("rail")) {
            lastRailPlaceMs = now;
            if ("instacart".equals(activeTactic)) {
                if (pendingInstacartArrowMs > 0 && (now - pendingInstacartArrowMs) <= 1500L) {
                    pendingInstacartRailMs = now;
                } else {
                    TacticCatalog.reportDrillAttempt(mc, activeTactic, "instacart", false,
                            "Fire your Flame bow first (pull back enough to shoot an arrow), then rail -> cart");
                }
            } else if ("prerail".equals(activeTactic)) {
                pendingPrerailRailMs = now;
                pendingPrerailArrowMs = 0L;
                pendingPrerailCartMs = 0L;
                pendingPrerailCartId = -1;
            } else if ("xbow_cart".equals(activeTactic)) {
                pendingXbowRailMs = now;
                pendingXbowCartMs = 0L;
                pendingXbowCartId = -1;
                pendingXbowShotMs = 0L;
            }
        } else if (stack.is(Items.TNT_MINECART)) {
            if ("instacart".equals(activeTactic) && pendingInstacartRailMs > 0 && (now - pendingInstacartRailMs) <= 1200L) {
                pendingInstacartCartClickMs = now;
            } else if ("prerail".equals(activeTactic) && pendingPrerailArrowMs > 0 && (now - pendingPrerailArrowMs) <= 1200L) {
                pendingPrerailCartClickMs = now;
            }
        } else if (stack.is(Items.OBSIDIAN)) {
            if ("crystal_combo".equals(activeTactic)) {
                pendingObbyMs = now;
            }
        }
    }

    public void onConfirmedHit(Minecraft mc, String activeTactic, double cooldownPct, boolean isMace, boolean isAxe,
                               boolean isSpear, boolean targetBlocking) {
        if (mc == null || !mc.isLocalServer() || activeTactic == null || activeTactic.isBlank()) return;
        long now = System.currentTimeMillis();

        if ("w_tap".equals(activeTactic)) {
            if (cooldownPct < 85.0) {
                TacticCatalog.reportDrillAttempt(mc, activeTactic, "w_tap", false,
                        String.format(Locale.ROOT, "Swung too early (%.0f%% bar) — wait for full charge", cooldownPct));
            } else if ((now - lastWReleaseMs) <= 180L) {
                TacticCatalog.reportDrillAttempt(mc, activeTactic, "w_tap", true,
                        String.format(Locale.ROOT, "Clean W-tap! (%.0f%% bar)", cooldownPct));
            } else {
                pendingSprintHitMs = now;
                pendingSprintHitCd = cooldownPct;
            }
        } else if ("s_tap".equals(activeTactic)) {
            if (cooldownPct < 85.0) {
                TacticCatalog.reportDrillAttempt(mc, activeTactic, "s_tap", false,
                        String.format(Locale.ROOT, "Swung too early (%.0f%% bar) — wait for full charge", cooldownPct));
            } else if ((now - lastSTapMs) <= 180L) {
                TacticCatalog.reportDrillAttempt(mc, activeTactic, "s_tap", true,
                        String.format(Locale.ROOT, "Clean S-tap! (%.0f%% bar)", cooldownPct));
            } else {
                pendingSprintHitMs = now;
                pendingSprintHitCd = cooldownPct;
            }
        } else if ("hit_select".equals(activeTactic)) {
            long sinceHurt = now - lastSelfHurtMs;
            if (lastSelfHurtMs > 0 && sinceHurt >= 80L && sinceHurt <= 650L) {
                lastSelfHurtMs = 0L;
                TacticCatalog.reportDrillAttempt(mc, activeTactic, "hit_select", true,
                        String.format(Locale.ROOT, "Clean Hit Select! (countered %dms after taking hit)", sinceHurt));
            } else {
                TacticCatalog.reportDrillAttempt(mc, activeTactic, "hit_select", false,
                        "Swung first — let them hit you first, then instant counter");
            }
        } else if ("shield_stun".equals(activeTactic)) {
            if (targetBlocking && !isAxe) {
                TacticCatalog.reportDrillAttempt(mc, activeTactic, "shield_stun", false,
                        "Hit shield without axe — double-click with your axe");
            } else if (pendingShieldPunishMs > 0 && (now - pendingShieldPunishMs) <= 600L) {
                long ms = now - pendingShieldPunishMs;
                pendingShieldPunishMs = 0L;
                if (isAxe && ms <= 300L) {
                    TacticCatalog.reportDrillAttempt(mc, activeTactic, "shield_stun", true,
                            String.format(Locale.ROOT, "Clean Shield Stun! (axe double-click in %dms)", ms));
                } else if (isAxe) {
                    TacticCatalog.reportDrillAttempt(mc, activeTactic, "shield_stun", false,
                            String.format(Locale.ROOT, "Second axe click was slow (%dms) — double-click faster", ms));
                } else {
                    TacticCatalog.reportDrillAttempt(mc, activeTactic, "shield_stun", false,
                            "Swapped off axe — stay on axe for the quick double-click");
                }
            }
        } else if ("lunge_swap".equals(activeTactic)) {
            if (isSpear) {
                pendingLungeSwapMs = now;
            } else if (pendingLungeSwapMs > 0 && (now - pendingLungeSwapMs) <= 1200L) {
                long ms = now - pendingLungeSwapMs;
                pendingLungeSwapMs = 0L;
                TacticCatalog.reportDrillAttempt(mc, activeTactic, "lunge_swap", true,
                        String.format(Locale.ROOT, "Clean Lunge Swap! (%dms to %s)", ms, isMace ? "mace" : "sword"));
            }
        }
    }

    public void onAnySwing(Minecraft mc, String activeTactic, String weaponId) {
        if (mc == null || !mc.isLocalServer() || mc.player == null || !"lunge_swap".equals(activeTactic)) return;
        long now = System.currentTimeMillis();
        int curTick = mc.player.tickCount;
        int curSlot = mc.player.getInventory().getSelectedSlot();
        boolean isSpear = weaponId != null && weaponId.contains("spear");

        if (isSpear) {
            boolean swappedThisTick = prevSelectedSlot != -1
                    && (curSlot != prevSelectedSlot || !weaponId.equals(prevSlotItemId))
                    && !prevSlotItemId.contains("spear");
            if (swappedThisTick) {
                // Hotbar swapped to Spear + LMB happened inside the exact same tick before END_CLIENT_TICK!
                prevSelectedSlot = curSlot;
                prevSlotItemId = weaponId;
                lastSwapToSpearMs = 0L;
                lastSwapToSpearTick = -1;
                pendingLungeSwingMs = 0L;
                pendingLungeSwingTick = -1;
                pendingLungeVerifyTick = curTick;
                preLungeHorizSpeed = mc.player.getDeltaMovement().horizontalDistance();
            } else if (lastSwapToSpearMs > 0 && (now - lastSwapToSpearMs) <= 200L) {
                int tickDiff = curTick - lastSwapToSpearTick;
                long ms = now - lastSwapToSpearMs;
                lastSwapToSpearMs = 0L;
                lastSwapToSpearTick = -1;
                pendingLungeSwingMs = 0L;
                pendingLungeSwingTick = -1;
                if (tickDiff == 0) {
                    pendingLungeVerifyTick = curTick;
                    preLungeHorizSpeed = mc.player.getDeltaMovement().horizontalDistance();
                } else {
                    TacticCatalog.reportDrillAttempt(mc, activeTactic, "lunge_swap", false,
                            String.format(Locale.ROOT, "Too slow (%d tick%s / %dms) — must be same tick (0-tick)", tickDiff, tickDiff == 1 ? "" : "s", ms));
                }
            }
        } else {
            // Non-spear swing: watch in case Spear hotkey is pressed on this exact tick or 1 tick later
            pendingLungeSwingMs = now;
            pendingLungeSwingTick = curTick;
        }
    }

    public void onShieldDisabled(Minecraft mc, String activeTactic) {
        if (mc == null || !mc.isLocalServer() || !"shield_stun".equals(activeTactic)) return;
        if (pendingShieldPunishMs == 0L) {
            pendingShieldPunishMs = System.currentTimeMillis();
        }
    }

    public void onSwingAtEntity(Minecraft mc, String activeTactic, boolean isAxe, boolean targetBlocking) {
        if (mc == null || !mc.isLocalServer() || !"shield_stun".equals(activeTactic)) return;
        long now = System.currentTimeMillis();
        if (targetBlocking) {
            if (isAxe) {
                if (pendingShieldPunishMs == 0L || (now - pendingShieldPunishMs) > 600L) {
                    // Click 1: axe hit the raised shield — arm the double-click window immediately!
                    pendingShieldPunishMs = now;
                } else if ((now - pendingShieldPunishMs) >= 15L) {
                    // Rapid 2nd axe click arrived before server cleared isBlocking() flag
                    long ms = now - pendingShieldPunishMs;
                    pendingShieldPunishMs = 0L;
                    if (ms <= 320L) {
                        TacticCatalog.reportDrillAttempt(mc, activeTactic, "shield_stun", true,
                                String.format(Locale.ROOT, "Clean Shield Stun! (axe double-click in %dms)", ms));
                    } else {
                        TacticCatalog.reportDrillAttempt(mc, activeTactic, "shield_stun", false,
                                String.format(Locale.ROOT, "Second axe click was slow (%dms) — double-click faster", ms));
                    }
                }
            } else {
                TacticCatalog.reportDrillAttempt(mc, activeTactic, "shield_stun", false,
                        "Hit shield without axe — double-click with your axe");
            }
        } else if (pendingShieldPunishMs > 0 && (now - pendingShieldPunishMs) <= 600L) {
            long ms = now - pendingShieldPunishMs;
            if (ms < 15L) return;
            pendingShieldPunishMs = 0L;
            if (isAxe && ms <= 320L) {
                TacticCatalog.reportDrillAttempt(mc, activeTactic, "shield_stun", true,
                        String.format(Locale.ROOT, "Clean Shield Stun! (axe double-click in %dms)", ms));
            } else if (isAxe) {
                TacticCatalog.reportDrillAttempt(mc, activeTactic, "shield_stun", false,
                        String.format(Locale.ROOT, "Second axe click was slow (%dms) — double-click faster", ms));
            } else {
                TacticCatalog.reportDrillAttempt(mc, activeTactic, "shield_stun", false,
                        "Swapped off axe — stay on axe for the quick double-click");
            }
        } else if (isAxe) {
            // Singleplayer mob/dummy training (mobs don't hold shields): 1st axe click arms the double-click window
            pendingShieldPunishMs = now;
        }
    }

    private void evaluateTimeouts(Minecraft mc, LocalPlayer player, String activeTactic, long now,
                                  boolean fwd, boolean back, boolean left, boolean right, boolean jump) {
        // W-tap / S-tap post-hit release window (200ms)
        if (pendingSprintHitMs > 0) {
            if ("w_tap".equals(activeTactic)) {
                if (!fwd || (lastWReleaseMs >= pendingSprintHitMs)) {
                    double cd = pendingSprintHitCd;
                    pendingSprintHitMs = 0L;
                    TacticCatalog.reportDrillAttempt(mc, activeTactic, "w_tap", true,
                            String.format(Locale.ROOT, "Clean W-tap! (%.0f%% bar)", cd));
                } else if (now - pendingSprintHitMs > 200L) {
                    pendingSprintHitMs = 0L;
                    TacticCatalog.reportDrillAttempt(mc, activeTactic, "w_tap", false,
                            "Held Forward — release Forward briefly right after your hit lands");
                }
            } else if ("s_tap".equals(activeTactic)) {
                if (back || (lastSTapMs >= pendingSprintHitMs)) {
                    double cd = pendingSprintHitCd;
                    pendingSprintHitMs = 0L;
                    TacticCatalog.reportDrillAttempt(mc, activeTactic, "s_tap", true,
                            String.format(Locale.ROOT, "Clean S-tap! (%.0f%% bar)", cd));
                } else if (now - pendingSprintHitMs > 200L) {
                    pendingSprintHitMs = 0L;
                    TacticCatalog.reportDrillAttempt(mc, activeTactic, "s_tap", false,
                            "Didn't tap Back — tap Back briefly right as your hit lands");
                }
            } else {
                pendingSprintHitMs = 0L;
            }
        }

        // Jump Reset post-hurt window (140ms)
        if (pendingJumpResetHurtMs > 0) {
            if (jump || lastJumpPressMs >= pendingJumpResetHurtMs) {
                pendingJumpResetHurtMs = 0L;
                TacticCatalog.reportDrillAttempt(mc, activeTactic, "jump_reset", true,
                        "Clean Jump Reset! (jumped on hit tick)");
            } else if (now - pendingJumpResetHurtMs > 140L) {
                pendingJumpResetHurtMs = 0L;
                TacticCatalog.reportDrillAttempt(mc, activeTactic, "jump_reset", false,
                        "Missed Jump Reset — Jump right as you turn red");
            }
        }

        // Momentum Break post-hurt window (250ms)
        if (pendingMomentumHurtMs > 0) {
            boolean flippedStrafe = (left != momentumPrevLeft && left) || (right != momentumPrevRight && right);
            if (back || player.isBlocking() || flippedStrafe) {
                pendingMomentumHurtMs = 0L;
                TacticCatalog.reportDrillAttempt(mc, activeTactic, "momentum_break", true,
                        "Momentum broken! (reset spacing)");
            } else if (now - pendingMomentumHurtMs > 250L) {
                pendingMomentumHurtMs = 0L;
                if (fwd) {
                    TacticCatalog.reportDrillAttempt(mc, activeTactic, "momentum_break", false,
                            "Held Forward into their hits — tap Back, flick shield, or cut strafe");
                }
            }
        }

        // Shield Stun axe double-click timeout
        if (pendingShieldPunishMs > 0 && now - pendingShieldPunishMs > 600L) {
            pendingShieldPunishMs = 0L;
            TacticCatalog.reportDrillAttempt(mc, activeTactic, "shield_stun", false,
                    "Broke shield with single click — double-click with your axe to stun-hit through it");
        }

        // Lunge Swap timeouts
        if (pendingLungeSwingMs > 0 && now - pendingLungeSwingMs > 250L) {
            pendingLungeSwingMs = 0L;
        }

        // Instacart incomplete / unignited timeouts
        if ("instacart".equals(activeTactic)) {
            if (pendingInstacartCartMs > 0 && now - pendingInstacartCartMs > 1300L) {
                clearCartStates();
                TacticCatalog.reportDrillAttempt(mc, activeTactic, "instacart", false,
                        "Cart didn't ignite — arrow missed the cart (check Flame bow & aim 1-2b ahead)");
            } else if (pendingInstacartRailMs > 0 && pendingInstacartCartMs == 0 && now - pendingInstacartRailMs > 900L) {
                clearCartStates();
                TacticCatalog.reportDrillAttempt(mc, activeTactic, "instacart", false,
                        "Shot bow & placed rail, but missed placing the TNT minecart");
            } else if (pendingInstacartArrowMs > 0 && pendingInstacartRailMs == 0 && now - pendingInstacartArrowMs > 1200L) {
                clearCartStates();
                TacticCatalog.reportDrillAttempt(mc, activeTactic, "instacart", false,
                        "Fired bow, but didn't place rail + cart in time");
            }
        }

        // Prerail incomplete / unignited timeouts
        if ("prerail".equals(activeTactic)) {
            if (pendingPrerailCartMs > 0 && now - pendingPrerailCartMs > 1300L) {
                clearCartStates();
                TacticCatalog.reportDrillAttempt(mc, activeTactic, "prerail", false,
                        "Cart didn't ignite — arrow missed the cart");
            } else if (pendingPrerailArrowMs > 0 && pendingPrerailCartMs == 0 && now - pendingPrerailArrowMs > 1000L) {
                clearCartStates();
                TacticCatalog.reportDrillAttempt(mc, activeTactic, "prerail", false,
                        "Fired bow at rail, but missed placing the TNT minecart");
            }
        }

        // Xbow Cart incomplete / unignited timeouts
        if ("xbow_cart".equals(activeTactic)) {
            if (pendingXbowShotMs > 0 && now - pendingXbowShotMs > 1200L) {
                clearCartStates();
                TacticCatalog.reportDrillAttempt(mc, activeTactic, "xbow_cart", false,
                        "Crossbow shot missed the cart");
            } else if (pendingXbowCartMs > 0 && pendingXbowShotMs == 0 && now - pendingXbowCartMs > 1100L) {
                clearCartStates();
                TacticCatalog.reportDrillAttempt(mc, activeTactic, "xbow_cart", false,
                        "Placed cart, didn't fire loaded crossbow in time");
            } else if (pendingXbowRailMs > 0 && pendingXbowCartMs == 0 && now - pendingXbowRailMs > 900L) {
                clearCartStates();
                TacticCatalog.reportDrillAttempt(mc, activeTactic, "xbow_cart", false,
                        "Placed rail, missed placing the TNT minecart");
            }
        }

        // Crystal Combo timeouts
        if ("crystal_combo".equals(activeTactic)) {
            if (pendingCrystalSpawnMs > 0 && now - pendingCrystalSpawnMs > 1000L) {
                pendingCrystalSpawnMs = 0L;
                pendingCrystalId = -1;
                pendingObbyMs = 0L;
                TacticCatalog.reportDrillAttempt(mc, activeTactic, "crystal_combo", false,
                        "Placed crystal, didn't pop it fast enough");
            } else if (pendingObbyMs > 0 && pendingCrystalSpawnMs == 0 && now - pendingObbyMs > 900L) {
                pendingObbyMs = 0L;
                TacticCatalog.reportDrillAttempt(mc, activeTactic, "crystal_combo", false,
                        "Placed obby, missed placing the End Crystal");
            }
        }

        // Pearl Catch timeout (threw pearl straight up, didn't wind charge to boost up)
        if ("pearl_catch".equals(activeTactic) && pendingPearlCatchUpMs > 0 && pendingPearlCatchBoostMs == 0
                && now - pendingPearlCatchUpMs > 1500L) {
            pendingPearlCatchUpMs = 0L;
            TacticCatalog.reportDrillAttempt(mc, activeTactic, "pearl_catch", false,
                    "Threw pearl up, missed Wind Charge boost");
        }
    }
}
