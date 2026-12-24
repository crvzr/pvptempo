package com.pvpreview.tracker;

import com.pvpreview.config.ModConfig;
import com.pvpreview.model.CombatEvent;
import com.pvpreview.model.CombatEventType;
import com.pvpreview.model.ExchangeRecord;
import com.pvpreview.model.FightMetrics;
import com.pvpreview.model.FightRecord;
import com.pvpreview.model.FightResult;
import com.pvpreview.model.HpSample;
import com.pvpreview.model.PvPMode;
import com.pvpreview.storage.FightStorage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.minecart.MinecartTNT;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Passive, read-only 20Hz client-side PvP combat telemetry recorder.
 * Never modifies packets, movement, or gameplay. Strictly follows Trust Mode:
 * unverified telemetry stays null rather than being fabricated.
 */
public class CombatTracker {
    private static final long HIT_CONFIRM_WINDOW_MS = 350L;
    private static final long EXCHANGE_GAP_MS = 2000L;
    private static final double ARENA_TELEPORT_THRESHOLD = 85.0;
    private static final double ACTIVE_ENGAGEMENT_RADIUS = 48.0;

    private final ModConfig config;
    private final FightStorage storage;

    // Active fight state
    private FightRecord activeFight;
    private int opponentEntityId = -1;
    private long fightStartMs;
    private long lastCombatActivityMs;
    private long lastPearlThrowMs;
    private ClientLevel trackedLevel;
    private Vec3 lastPlayerPos;
    private Vec3 lastOpponentPos;

    // Pending attacks for Hit Confirmation
    private final Deque<PendingAttack> pendingAttacks = new ArrayDeque<>();

    // Previous tick snapshots
    private double prevSelfTotalHp = -1;
    private int prevSelfHurtTime = 0;
    private double prevOppTotalHp = -1;
    private int prevOppHurtTime = 0;
    private boolean prevSprinting = false;
    private long lastSprintReleaseMs = 0;
    private long lastSpearActionMs = 0;
    private long pendingStunSlamAxeMs = 0;
    private long lastWindChargeMs = 0;
    private long lastReplaySampleMs = 0;
    private boolean prevShieldOnCooldown = false;
    private long lastAxeSwingOnBlockingOppMs = 0L;
    private long lastShieldDisableDealtMs = 0L;

    private static boolean isRaisingShield(LivingEntity e) {
        return e != null && (e.isBlocking() || (e.isUsingItem() && e.getUseItem().is(Items.SHIELD)));
    }
    private boolean wasChargingSpear = false;
    private String prevStrafeDir = "NONE";

    // Knockback recovery state
    private boolean awaitingKbRecovery = false;
    private long kbStartMs = 0;
    private double kbPreDist = 0;

    // Combo tracking
    private int currentComboDealt = 0;
    private int currentComboTaken = 0;
    private final List<Integer> completedCombos = new ArrayList<>();

    // Ongoing accumulators for Trust-Mode averages
    private double confirmLatencySum = 0;
    private int confirmLatencyCount = 0;
    private double cooldownSum = 0;
    private int cooldownCount = 0;
    private int fullChargeCount = 0;
    private double attackDistSum = 0;
    private int attackDistCount = 0;
    private int idealRangeCount = 0;
    private double kbRecoverySum = 0;
    private int kbRecoveryCount = 0;
    private double kbDeltaSum = 0;
    private int kbDeltaCount = 0;
    private double aimOffsetSum = 0;
    private int aimOffsetCount = 0;
    private int crosshairOnTargetCount = 0;
    private double potHpSum = 0;
    private int potHpCount = 0;
    private double potDistSum = 0;
    private int potDistCount = 0;
    private double maceFallSum = 0;
    private int maceFallCount = 0;
    private boolean anyOppHpChangeObserved = false;
    private double damageDealtSum = 0;
    private boolean hasVerifiedDmgDealt = false;
    private double damageTakenSum = 0;
    private boolean hasVerifiedDmgTaken = false;

    // Movement tick counters
    private int totalTicks = 0;
    private int sprintTicks = 0;
    private int jumpTicks = 0;
    private int leftStrafeTicks = 0;
    private int rightStrafeTicks = 0;
    private boolean prevForwardDown = false;
    private boolean prevBackDown = false;
    private long lastSprintHitMs = 0L;
    private final com.pvpreview.tactics.PracticeDrillEngine drillEngine = new com.pvpreview.tactics.PracticeDrillEngine();

    // Deep mode-specific diagnostic trackers (NethPot, SpearMace, Cart, Crystal, Axe/Sword)
    private final ModeDetector.KitProfile fightKitProfile = new ModeDetector.KitProfile();
    private PvPMode recentChatModeHint = null;
    private String recentChatHintOpponent = null;
    private long recentChatModeHintMs = 0L;

    private boolean hadStrengthEffect = false;
    private boolean hadSpeedEffect = false;
    private int strengthTicks = 0;
    private int speedTicks = 0;
    private int noStrengthTicks = 0;
    private int noSpeedTicks = 0;
    private int consecutiveNoStrengthTicks = 0;
    private boolean loggedStrengthDrop = false;
    private long lastPotThrowMs = 0;

    private double axeToMaceSwapSum = 0;
    private int axeToMaceSwapCount = 0;

    private long lastRailPlaceMs = 0;
    private double railToCartSum = 0;
    private int railToCartCount = 0;
    private long pendingCartIgniteMs = 0;
    private double cartToBowSum = 0;
    private int cartToBowCount = 0;
    private boolean wasUsingBow = false;
    private long bowDrawStartMs = 0;
    private double bowDrawSum = 0;
    private int bowDrawCount = 0;

    private long lastObbyPlaceMs = 0;
    private double obbyToCrystalSum = 0;
    private int obbyToCrystalCount = 0;
    private long lastCrystalPlaceMs = 0;
    private double crystalToPopSum = 0;
    private int crystalToPopCount = 0;
    private long pendingTotemRestockMs = 0;
    private double totemRestockSum = 0;
    private int totemRestockCount = 0;

    private long pendingShieldFollowupMs = 0;
    private double shieldFollowupSum = 0;
    private int shieldFollowupCount = 0;

    // Exchange state
    private ExchangeRecord currentExchange;
    private long lastExchangeEventMs = 0;
    private int exLeftTicks = 0;
    private int exRightTicks = 0;
    private double exDistSum = 0;
    private int exDistCount = 0;

    // Nearby tracked explosives (crystals & TNT minecarts) to detect detonations
    private final Map<Integer, Vec3> trackedCrystals = new HashMap<>();
    private final Map<Integer, Vec3> trackedCarts = new HashMap<>();
    private final Set<Integer> myCartIds = new HashSet<>();
    private long lastMyCartPlaceMs = 0;

    public CombatTracker(ModConfig config, FightStorage storage) {
        this.config = config;
        this.storage = storage;
    }

    public boolean isFightActive() {
        return activeFight != null;
    }

    public FightRecord getLiveSnapshot() {
        if (activeFight == null) return null;
        recomputeMetrics(activeFight);
        activeFight.durationMs = Math.max(1000L, System.currentTimeMillis() - fightStartMs);
        activeFight.localCoachNotes = LocalCoachEngine.analyze(activeFight);
        return activeFight;
    }

    /**
     * Manually saves & splits the current match (bound to '\'' by default or UI button).
     */
    public boolean manualSplitFight(Minecraft mc) {
        if (activeFight == null) return false;
        finalizeFight(mc, FightResult.ENDED, "Manually split & saved");
        return true;
    }

    public static String currentServerKey(Minecraft mc) {
        if (mc == null) return "";
        if (mc.getCurrentServer() != null && mc.getCurrentServer().ip != null && !mc.getCurrentServer().ip.isBlank()) {
            return ModConfig.normalizeServerKey(mc.getCurrentServer().ip);
        }
        return "singleplayer";
    }

    private boolean isRecordingAllowed(Minecraft mc) {
        if (config == null) return true;
        if (!config.recordingEnabled) return false;
        return !config.isServerDisabled(currentServerKey(mc));
    }

    /**
     * Called from MinecraftAttackMixin right when the player performs a left-click attack attempt.
     */
    public void onClientAttackSwing(Minecraft mc) {
        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;
        if (player == null || level == null || !isRecordingAllowed(mc)) return;

        long now = System.currentTimeMillis();
        HitResult hit = mc.hitResult;
        LivingEntity hitEntity = null;
        if (hit instanceof EntityHitResult ehr && ehr.getEntity() instanceof LivingEntity le) {
            if (isValidOpponent(player, le)) {
                hitEntity = le;
            }
        }

        String swId = ModeDetector.itemId(player.getMainHandItem());
        drillEngine.onAnySwing(mc, config.activeTrainingTactic, swId);

        // Start fight automatically if we attack a valid opponent
        if (hitEntity != null) {
            drillEngine.onSwingAtEntity(mc, config.activeTrainingTactic, swId.endsWith("_axe"), hitEntity.isBlocking());
            ensureFightStarted(mc, hitEntity, now);
        }

        if (activeFight == null) return;

        LivingEntity opp = resolveOpponent(level);
        ItemStack main = player.getMainHandItem();
        String weaponId = ModeDetector.itemId(main);
        double cooldownPct = player.getAttackStrengthScale(0.5f) * 100.0;
        boolean isMace = main.is(Items.MACE);
        boolean isSpear = weaponId.contains("spear");
        boolean isAxe = weaponId.endsWith("_axe");
        double fallHeight = player.fallDistance;
        boolean isFalling = fallHeight > 0.0 || player.getDeltaMovement().y < -0.04;
        boolean critCond = isFalling && !player.onGround() && !player.onClimbable()
                && !player.isInWater() && !player.isPassenger()
                && cooldownPct >= 89.5;

        Double dist = null;
        if (hitEntity != null) {
            dist = (double) player.distanceTo(hitEntity);
        } else if (opp != null) {
            dist = (double) player.distanceTo(opp);
        }

        // Aim offset tracking on swing
        Double swingAimDeg = null;
        if (opp != null) {
            double angle = computeAimAngleDeg(player, opp);
            swingAimDeg = angle;
            aimOffsetSum += angle;
            aimOffsetCount++;
            if (hitEntity != null || angle <= 12.0) {
                crosshairOnTargetCount++;
            }
        }

        long relMs = now - fightStartMs;
        FightMetrics m = activeFight.metrics;
        m.totalSwings++;

        // Cooldown stats
        cooldownSum += cooldownPct;
        cooldownCount++;
        if (cooldownPct >= 95.0) fullChargeCount++;

        // Distance / Spacing stats (only count confirmed hits in avg hit distance, never air swings from 10+ blocks away)
        PvPMode currentMode = activeFight.mode != null ? activeFight.mode : PvPMode.DUEL;
        if (dist != null) {
            if (dist >= currentMode.getIdealMinRange() && dist <= currentMode.getIdealMaxRange()) {
                idealRangeCount++;
            } else if (dist < 1.65 && hitEntity != null) {
                m.overextensions++;
            } else if (dist > currentMode.getIdealMaxRange() + 0.35 && hitEntity == null) {
                m.outOfReachSwings++;
            }
        }

        boolean sprintResetRecent = (player.isSprinting() || (now - lastSprintReleaseMs) <= 180L)
                && ((now - lastSprintReleaseMs) <= 750L || (now - lastSprintHitMs) >= 550L);
        if (player.isSprinting() && hitEntity != null) {
            lastSprintHitMs = now;
        }
        boolean targetBlocking = isRaisingShield(hitEntity) || (hitEntity == null && opp != null && opp.distanceTo(player) <= 4.2 && isRaisingShield(opp));
        boolean airborne = !player.onGround() || fallHeight >= 0.6;
        if (isAxe && targetBlocking) {
            lastAxeSwingOnBlockingOppMs = now;
        }

        // Rising jump swing detection (swung while going UP instead of waiting for falling crit arc)
        if (!player.onGround() && player.getDeltaMovement().y > 0.05 && hitEntity != null && !isMace) {
            m.risingJumpSwings++;
        }

        // Arm stun-slam window only if player actually has a Mace in inventory/hotbar
        if (isAxe && hitEntity != null && targetBlocking && airborne && hasMaceInInventory(player)) {
            pendingStunSlamAxeMs = now;
        }

        // Check if this Mace swing is a stun-slam follow-up (capture exact root cause if it fails!)
        boolean isStunSlamFollowup = false;
        if (isMace && pendingStunSlamAxeMs > 0 && (now - pendingStunSlamAxeMs) <= 1600L) {
            long swapMs = now - pendingStunSlamAxeMs;
            pendingStunSlamAxeMs = 0;
            axeToMaceSwapSum += swapMs;
            axeToMaceSwapCount++;
            if (hitEntity != null && (fallHeight >= 1.2 || !player.onGround())) {
                isStunSlamFollowup = true;
                m.stunSlamAttempts++;
                if (fallHeight < 2.5) {
                    m.stunSlamFailLowFall++;
                    CombatEvent lowEv = new CombatEvent(CombatEventType.MACE_SMASH, relMs,
                            String.format(Locale.ROOT, "Low-height stun slam (only %.1fb fall, swap %dms)", fallHeight, swapMs));
                    lowEv.distance = dist;
                    lowEv.fallHeight = fallHeight;
                    addEvent(lowEv);
                }
            } else if (player.onGround()) {
                m.stunSlamAttempts++;
                m.stunSlamsMissed++;
                m.stunSlamFailGrounded++;
                com.pvpreview.tactics.TacticCatalog.reportDrillAttempt(mc, config.activeTrainingTactic, "stun_slam", false,
                        "Touched ground before mace swing — swap faster!");
                CombatEvent missEv = new CombatEvent(CombatEventType.STUN_SLAM_MISS, relMs,
                        String.format(Locale.ROOT, "Stun slam failed: touched ground before mace swing (swap %dms)", swapMs));
                missEv.distance = dist;
                missEv.fallHeight = fallHeight;
                addEvent(missEv);
            } else {
                m.stunSlamAttempts++;
                m.stunSlamsMissed++;
                m.stunSlamFailWhiffed++;
                com.pvpreview.tactics.TacticCatalog.reportDrillAttempt(mc, config.activeTrainingTactic, "stun_slam", false,
                        "Missed mace hitbox mid-air — track their strafe after axe KB");
                CombatEvent missEv = new CombatEvent(CombatEventType.STUN_SLAM_MISS, relMs,
                        String.format(Locale.ROOT, "Stun slam failed: missed mace hitbox mid-air (swap %dms, %.1fb fall)", swapMs, fallHeight));
                missEv.distance = dist;
                missEv.fallHeight = fallHeight;
                addEvent(missEv);
            }
        }

        // Spear / Mace specific tracking
        if (isSpear) {
            m.spearThrusts++;
            lastSpearActionMs = now;
            CombatEvent ev = new CombatEvent(CombatEventType.SPEAR_THRUST, relMs,
                    String.format(Locale.ROOT, "Spear thrust (%.0f%% cd%s)", cooldownPct, player.isSprinting() ? ", sprint" : ""));
            ev.distance = dist;
            ev.weaponId = weaponId;
            ev.cooldownPct = cooldownPct;
            addEvent(ev);
        }

        if (isMace && fallHeight >= 1.5) {
            m.maceSmashes++;
            maceFallSum += fallHeight;
            maceFallCount++;
            if (m.maxMaceFallHeight == null || fallHeight > m.maxMaceFallHeight) {
                m.maxMaceFallHeight = fallHeight;
            }
            boolean isDashToMace = (now - lastSpearActionMs) <= 2000L && lastSpearActionMs > 0;
            long dashSwapMs = isDashToMace ? (now - lastSpearActionMs) : 0L;
            if (isDashToMace) {
                m.spearToMaceSwaps++;
                lastSpearActionMs = 0;
            }
            String aimStr = swingAimDeg != null ? String.format(Locale.ROOT, ", %.0f° aim", swingAimDeg) : "";
            if (targetBlocking && !isStunSlamFollowup) {
                m.maceSmashesBlocked++;
                CombatEvent blk = new CombatEvent(CombatEventType.STUN_SLAM_MISS, relMs,
                        String.format(Locale.ROOT, "Mace smash blocked by shield (%.1fb fall, no axe stun%s)", fallHeight, aimStr));
                blk.distance = dist;
                blk.fallHeight = fallHeight;
                addEvent(blk);
            } else {
                String label = isStunSlamFollowup
                        ? String.format(Locale.ROOT, "Stun slam mace follow-up (%.1fb fall%s)", fallHeight, aimStr)
                        : (isDashToMace
                            ? String.format(Locale.ROOT, "Dash-to-Mace combo (%dms swap, %.1fb fall%s)", dashSwapMs, fallHeight, aimStr)
                            : String.format(Locale.ROOT, "Mace smash attempt (%.1fb fall%s)", fallHeight, aimStr));
                CombatEvent ev = new CombatEvent(CombatEventType.MACE_SMASH, relMs, label);
                ev.distance = dist;
                ev.weaponId = weaponId;
                ev.fallHeight = fallHeight;
                addEvent(ev);
            }
        } else if (isMace && (now - lastSpearActionMs) <= 1800L && lastSpearActionMs > 0 && hitEntity != null) {
            long dashSwapMs = now - lastSpearActionMs;
            m.spearToMaceSwaps++;
            lastSpearActionMs = 0;
            String aimStr = swingAimDeg != null ? String.format(Locale.ROOT, ", %.0f° aim", swingAimDeg) : "";
            CombatEvent ev = new CombatEvent(CombatEventType.MACE_SMASH, relMs,
                    String.format(Locale.ROOT, "Dash-to-Mace hit (%dms swap%s)", dashSwapMs, aimStr));
            ev.distance = dist;
            ev.weaponId = weaponId;
            addEvent(ev);
        }

        if (hitEntity != null) {
            m.entityAttacks++;
            lastCombatActivityMs = now;
            if (!isSpear && !(isMace && fallHeight >= 1.5)) {
                CombatEvent ev = new CombatEvent(CombatEventType.ATTACK, relMs,
                        String.format(Locale.ROOT, "%s swing (%.0f%% cd%s)",
                                shortItemName(weaponId), cooldownPct, player.isSprinting() ? ", sprint" : ""));
                ev.distance = dist;
                ev.weaponId = weaponId;
                ev.cooldownPct = cooldownPct;
                addEvent(ev);
            }

            Double targetHp = observeTotalHp(hitEntity);
            pendingAttacks.addLast(new PendingAttack(
                    now, relMs, hitEntity.getId(), weaponId, cooldownPct, dist,
                    player.isSprinting(), critCond, fallHeight, isMace, isSpear, isAxe,
                    hitEntity.hurtTime, targetHp, sprintResetRecent, isStunSlamFollowup, targetBlocking));
        } else {
            // Air swing while fighting an opponent nearby (< 6.5b) counts as confirmed MISS
            if (dist != null && dist <= 6.5) {
                m.confirmedMisses++;
                String missDetail;
                if (isMace) {
                    missDetail = fallHeight >= 1.5
                            ? String.format(Locale.ROOT, "Missed mace smash (%.1fb fall, %.1fb away)", fallHeight, dist)
                            : String.format(Locale.ROOT, "Missed mace hit (%.1fb away)", dist);
                } else if (isSpear) {
                    boolean lunging = player.isSprinting() || !player.onGround();
                    if (dist > 3.4) {
                        missDetail = String.format(Locale.ROOT, "Missed spear %s — out of reach (%.1fb)", lunging ? "lunge" : "poke", dist);
                    } else {
                        missDetail = String.format(Locale.ROOT, "Missed spear %s — target strafed (%.1fb)", lunging ? "lunge" : "poke", dist);
                    }
                } else if (dist > 3.15) {
                    missDetail = String.format(Locale.ROOT, "Swung out of reach (%.1fb away)", dist);
                } else {
                    missDetail = String.format(Locale.ROOT, "Missed %s hit — off target (%.1fb)", shortItemName(weaponId), dist);
                }
                CombatEvent ev = new CombatEvent(CombatEventType.MISS, relMs, missDetail);
                ev.distance = dist;
                ev.weaponId = weaponId;
                ev.cooldownPct = cooldownPct;
                addEvent(ev);
            }
        }
    }

    /**
     * Passively called from ClientPacketListenerMixin on ClientboundDamageEventPacket.
     */
    public void onDamageEventPacket(Minecraft mc, int entityId, int causeId, int directId) {
        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;
        if (player == null || level == null || !isRecordingAllowed(mc)) return;
        long now = System.currentTimeMillis();

        // Did we deal damage to an entity?
        if (causeId == player.getId() || directId == player.getId()) {
            Entity target = level.getEntity(entityId);
            if (target instanceof LivingEntity le && isValidOpponent(player, le)) {
                ensureFightStarted(mc, le, now);
                confirmPendingAttack(le, now, "packet");
            }
        }
        // Did an opponent damage us?
        if (entityId == player.getId()) {
            Entity attacker = level.getEntity(causeId);
            if (!(attacker instanceof LivingEntity)) attacker = level.getEntity(directId);
            if (attacker instanceof LivingEntity le && isValidOpponent(player, le)) {
                ensureFightStarted(mc, le, now);
            }
        }
    }

    /**
     * Passively called from ClientPacketListenerMixin on ClientboundHurtAnimationPacket.
     */
    public void onHurtAnimationPacket(Minecraft mc, int entityId) {
        if (activeFight == null || mc.level == null) return;
        if (entityId == opponentEntityId) {
            Entity target = mc.level.getEntity(entityId);
            if (target instanceof LivingEntity le) {
                confirmPendingAttack(le, System.currentTimeMillis(), "hurtAnim");
            }
        }
    }

    /**
     * Passively called from ClientPacketListenerMixin on ClientboundEntityEventPacket.
     */
    public void onEntityEventPacket(Minecraft mc, Entity entity, byte eventId) {
        if (entity == null || mc.player == null) return;
        long now = System.currentTimeMillis();
        if (eventId == 30 && entity.getId() != mc.player.getId()) {
            drillEngine.onShieldDisabled(mc, config.activeTrainingTactic);
        }
        if (eventId == 35) { // EntityEvent.PROTECTED_FROM_DEATH (Totem pop)
            String popMode = config.totemPopEffectMode != null ? config.totemPopEffectMode : "ALL";
            String popFx = (config.totemEffect != null && !config.totemEffect.isBlank()) ? config.totemEffect : "none";
            if (!"OFF".equals(popMode)
                    && !"none".equals(popFx)
                    && com.pvpreview.cosmetics.TempoCosmeticsManager.hasKillEffectAccess(config, popFx)) {
                boolean isSelfPop = entity.getId() == mc.player.getId();
                if ("ALL".equals(popMode) || ("ENEMY_ONLY".equals(popMode) && !isSelfPop)) {
                    com.pvpreview.cosmetics.KillEffectEngine.triggerTotemPop(mc, entity, popFx);
                }
            }
        }
        if (activeFight == null) return;
        long relMs = now - fightStartMs;

        boolean isSelf = entity.getId() == mc.player.getId();
        boolean isOpp = entity.getId() == opponentEntityId;
        if (!isSelf && !isOpp) return;

        FightMetrics m = activeFight.metrics;
        if (eventId == 35) { // EntityEvent.PROTECTED_FROM_DEATH (Totem pop)
            if (isSelf) {
                m.selfTotemsPopped++;
                pendingTotemRestockMs = now;
            } else {
                m.oppTotemsPopped++;
            }
            lastCombatActivityMs = now;
            CombatEvent ev = new CombatEvent(CombatEventType.TOTEM_POP, relMs,
                    isSelf ? "You popped Totem of Undying" : activeFight.opponentName + " popped Totem of Undying");
            ev.byOpponent = isOpp;
            addEvent(ev);
        } else if (eventId == 29) { // Shield block
            if (isSelf) {
                m.shieldBlocks++;
                CombatEvent ev = new CombatEvent(CombatEventType.SHIELD_BLOCK, relMs, "Blocked attack with Shield");
                addEvent(ev);
            }
        } else if (eventId == 30) { // Shield break / disable
            if (isSelf) {
                m.shieldDisablesTaken++;
                CombatEvent ev = new CombatEvent(CombatEventType.SHIELD_DISABLE, relMs, "Your Shield was disabled");
                ev.byOpponent = true;
                addEvent(ev);
            } else if ((now - lastShieldDisableDealtMs) > 600L) {
                lastShieldDisableDealtMs = now;
                lastAxeSwingOnBlockingOppMs = 0L;
                m.shieldDisablesDealt++;
                drillEngine.onShieldDisabled(mc, config.activeTrainingTactic);
                pendingShieldFollowupMs = now;
                // If we disabled their shield while airborne with a Mace in inventory, arm stun-slam follow-up window
                if (mc.player != null && hasMaceInInventory(mc.player) && (!mc.player.onGround() || mc.player.fallDistance >= 0.6)) {
                    pendingStunSlamAxeMs = now;
                }
                CombatEvent ev = new CombatEvent(CombatEventType.SHIELD_DISABLE, relMs, "Disabled opponent Shield");
                addEvent(ev);
            }
        } else if (eventId == 2 && isOpp && entity instanceof LivingEntity le) {
            confirmPendingAttack(le, now, "entityHurt");
        } else if (eventId == 3 && isOpp) { // EntityEvent.DEATH
            // In team/party fights, if another valid enemy is still right there fighting us, keep recording instead of ending early!
            LivingEntity nextEnemy = null;
            if (mc.player != null && mc.level != null) {
                AABB box = mc.player.getBoundingBox().inflate(14.0);
                double bestDist = Double.MAX_VALUE;
                for (LivingEntity le : mc.level.getEntitiesOfClass(LivingEntity.class, box)) {
                    if (le.getId() == entity.getId() || !isValidOpponent(mc.player, le)) continue;
                    double d = mc.player.distanceToSqr(le);
                    if (d < bestDist) {
                        bestDist = d;
                        nextEnemy = le;
                    }
                }
            }
            if (nextEnemy != null) {
                String deadName = activeFight.opponentName != null ? activeFight.opponentName : "opponent";
                opponentEntityId = nextEnemy.getId();
                addEvent(new CombatEvent(CombatEventType.EXCHANGE_END, relMs,
                        "Eliminated " + deadName + " — continuing team fight vs " + resolveCleanPlayerName(mc, nextEnemy)));
                lastCombatActivityMs = now;
            } else {
                activeFight.finalSelfHp = observeTotalHp(mc.player);
                activeFight.finalOppHp = 0.0;
                finalizeFight(mc, FightResult.WIN, "Opponent eliminated");
            }
        } else if (eventId == 3 && isSelf) {
            activeFight.finalSelfHp = 0.0;
            finalizeFight(mc, FightResult.LOSS, "You were eliminated");
        }
    }

    /**
     * Passively observes server system/game messages to detect real match-end announcements
     * (e.g., mcpvp.club, practice duel servers, death messages). Never modifies chat.
     */
    public void onGameMessage(Minecraft mc, String rawMessage) {
        if (rawMessage == null || rawMessage.isBlank() || mc == null || mc.player == null) return;

        // Passively capture match-start / duel-request kit labels even before first hit
        ModeDetector.ChatModeHint chatHint = ModeDetector.parseChatModeHint(rawMessage);
        if (chatHint != null) {
            recentChatModeHint = chatHint.mode();
            recentChatHintOpponent = chatHint.opponentName();
            recentChatModeHintMs = System.currentTimeMillis();
            if (activeFight != null) {
                ModeDetector.observe(mc.player, fightKitProfile);
                activeFight.mode = ModeDetector.classify(
                        fightKitProfile, activeFight.metrics, resolveServerModeHint(mc, activeFight.opponentName));
            }
        }

        if (activeFight == null) return;
        // Require at least 2 seconds of fight so duel-start messages never trigger end
        if ((System.currentTimeMillis() - fightStartMs) < 2000L) return;

        String msg = rawMessage.replaceAll("§.", "").trim();
        String lower = msg.toLowerCase(Locale.ROOT);
        String selfName = mc.player.getScoreboardName().toLowerCase(Locale.ROOT);
        String oppName = activeFight.opponentName != null ? activeFight.opponentName.toLowerCase(Locale.ROOT) : "";

        // Ignore our own PvP Tempo chat notices
        if (lower.startsWith("[pvp tempo]") || lower.startsWith("[pvp review]")) return;

        boolean mentionsDuelEnd = lower.contains("won the duel")
                || lower.contains("won the match")
                || lower.contains("won the game")
                || lower.contains("has defeated")
                || lower.contains("match ended")
                || lower.contains("duel ended")
                || lower.equals("victory!")
                || lower.equals("defeat!")
                || lower.startsWith("victory")
                || lower.startsWith("defeat")
                || lower.contains("you won")
                || lower.contains("you lost");

        boolean mentionsDeath = (!oppName.isEmpty() && lower.contains(oppName)
                && (lower.contains("was slain") || lower.contains("was killed") || lower.contains("died") || lower.contains("blown up")))
                || (lower.contains(selfName)
                && (lower.contains("was slain") || lower.contains("was killed") || lower.contains("died") || lower.contains("blown up")));

        if (!mentionsDuelEnd && !mentionsDeath) return;

        // Avoid matching unrelated players' deaths on public arenas
        if (mentionsDeath && !lower.contains(selfName) && (oppName.isEmpty() || !lower.contains(oppName))) {
            return;
        }

        FightResult result = FightResult.ENDED;
        if (lower.contains("you won") || lower.startsWith("victory")) {
            result = FightResult.WIN;
        } else if (lower.contains("you lost") || lower.startsWith("defeat")) {
            result = FightResult.LOSS;
        } else if (!oppName.isEmpty() && lower.contains(oppName + " won")) {
            result = FightResult.LOSS;
        } else if (lower.contains(selfName + " won") || lower.contains(selfName + " has defeated")) {
            result = FightResult.WIN;
        } else if (!oppName.isEmpty() && lower.contains(oppName + " has defeated")) {
            result = FightResult.LOSS;
        } else if (!oppName.isEmpty() && lower.startsWith(oppName + " ") && mentionsDeath) {
            result = FightResult.WIN;
        } else if (lower.startsWith(selfName + " ") && mentionsDeath) {
            result = FightResult.LOSS;
        }

        finalizeFight(mc, result, "Match finished");
    }

    /**
     * Passively observes right-click item uses (pots, wind charge, pearls, gapples, bows, etc.).
     */
    public void onItemUse(Minecraft mc, ItemStack stack) {
        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;
        if (player == null || level == null || stack == null || stack.isEmpty() || !isRecordingAllowed(mc)) return;

        // If not in fight yet, check if throwing combat utility near another player
        long now = System.currentTimeMillis();
        drillEngine.onItemUse(mc, config.activeTrainingTactic, stack);
        if (activeFight == null) {
            if (stack.is(Items.END_CRYSTAL) || stack.is(Items.TNT_MINECART) || stack.is(Items.WIND_CHARGE)
                    || stack.is(Items.CREEPER_SPAWN_EGG) || stack.is(Items.BOW) || stack.is(Items.CROSSBOW)) {
                double radius = (stack.is(Items.BOW) || stack.is(Items.CROSSBOW)) ? 24.0 : 12.0;
                LivingEntity near = findNearestOpponent(player, level, radius);
                if (near != null) ensureFightStarted(mc, near, now);
            }
        }
        if (activeFight == null) return;

        long relMs = now - fightStartMs;
        LivingEntity opp = resolveOpponent(level);
        Double oppDist = opp != null ? (double) player.distanceTo(opp) : null;
        double selfHp = observeTotalHp(player);
        FightMetrics m = activeFight.metrics;
        String id = ModeDetector.itemId(stack);
        ModeDetector.observeSingleItem(stack, fightKitProfile);

        if (stack.is(Items.SPLASH_POTION)) {
            if (now - lastPotThrowMs < 150L) return; // Deduplicate dual-hand/packet double-fires
            m.potionsThrown++;
            PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
            boolean isHeal = false;
            boolean isBuff = false;
            boolean isDebuff = false;
            String buffLabel = null;
            if (contents != null) {
                for (MobEffectInstance eff : contents.getAllEffects()) {
                    Holder<MobEffect> type = eff.getEffect();
                    if (type.is(MobEffects.INSTANT_HEALTH)) {
                        isHeal = true;
                    } else if (type.is(MobEffects.REGENERATION)) {
                        isBuff = true;
                        buffLabel = buffLabel == null ? "Regen" : buffLabel + "+Regen";
                    } else if (type.is(MobEffects.STRENGTH)) {
                        isBuff = true;
                        buffLabel = "Strength";
                    } else if (type.is(MobEffects.SPEED)) {
                        isBuff = true;
                        buffLabel = buffLabel == null ? "Speed" : buffLabel + "+Speed";
                    } else if (type.is(MobEffects.FIRE_RESISTANCE) || type.is(MobEffects.RESISTANCE)
                            || type.is(MobEffects.JUMP_BOOST) || type.is(MobEffects.ABSORPTION)) {
                        isBuff = true;
                        if (buffLabel == null) buffLabel = "Buff";
                    } else if (type.is(MobEffects.INSTANT_DAMAGE) || type.is(MobEffects.POISON)
                            || type.is(MobEffects.WEAKNESS) || type.is(MobEffects.SLOWNESS)) {
                        isDebuff = true;
                    }
                }
            }
            if (!isHeal && !isBuff && !isDebuff) {
                String potDisplay = stack.getHoverName().getString().toLowerCase(Locale.ROOT);
                isHeal = potDisplay.contains("heal") || potDisplay.contains("health");
            }

            // Use actual red HP (NOT Golden Apple absorption hearts!) for heal pot thresholds
            double redHp = Math.max(0.0, player.getHealth());
            String potName = isHeal ? "Splash Heal" : (isBuff ? "Splash " + (buffLabel != null ? buffLabel : "Buff")
                    : (isDebuff ? "Splash Debuff" : "Splash Potion"));
            String potNote = "";
            if (isHeal) {
                m.healPotsThrown++;
                lastPotThrowMs = now;
                potHpSum += redHp;
                potHpCount++;
                if (redHp < 6.0) {
                    m.panicPots++;
                    potNote = " [panic pot <3 hearts]";
                } else if (redHp >= 17.5) {
                    m.overhealPots++;
                    potNote = " [overheal >8.5 hearts]";
                }
                if (oppDist != null) {
                    potDistSum += oppDist;
                    potDistCount++;
                    if (oppDist < 3.5) m.riskyClosePots++;
                }
            } else if (isBuff) {
                m.buffPotsThrown++;
                lastPotThrowMs = now;
            }
            CombatEvent ev = new CombatEvent(CombatEventType.POTION, relMs,
                    String.format(Locale.ROOT, "%s @ %.1f HP%s%s",
                            potName, redHp, oppDist != null ? String.format(Locale.ROOT, " (opp %.1fb)", oppDist) : "", potNote));
            ev.distance = oppDist;
            ev.hpBefore = redHp;
            addEvent(ev);
            lastCombatActivityMs = now;
        } else if (stack.is(Items.GOLDEN_APPLE) || stack.is(Items.ENCHANTED_GOLDEN_APPLE)) {
            m.gapplesEaten++;
            lastCombatActivityMs = now;
            CombatEvent ev = new CombatEvent(CombatEventType.GAPPLE, relMs,
                    String.format(Locale.ROOT, "%s @ %.1f HP",
                            stack.is(Items.ENCHANTED_GOLDEN_APPLE) ? "Enchanted Gapple" : "Golden Apple", selfHp));
            ev.distance = oppDist;
            ev.hpBefore = selfHp;
            addEvent(ev);
        } else if (stack.is(Items.EXPERIENCE_BOTTLE)) {
            m.xpBottlesThrown++;
            lastCombatActivityMs = now;
            CombatEvent ev = new CombatEvent(CombatEventType.XP_BOTTLE, relMs, "XP Bottle thrown (armor repair)");
            ev.distance = oppDist;
            addEvent(ev);
        } else if (stack.is(Items.ENDER_PEARL)) {
            m.pearlsThrown++;
            lastPearlThrowMs = now;
            CombatEvent ev = new CombatEvent(CombatEventType.PEARL, relMs,
                    String.format(Locale.ROOT, "Ender Pearl thrown%s",
                            oppDist != null ? String.format(Locale.ROOT, " (opp %.1fb)", oppDist) : ""));
            ev.distance = oppDist;
            addEvent(ev);
            lastCombatActivityMs = now;
        } else if (stack.is(Items.WIND_CHARGE)) {
            m.windChargesUsed++;
            lastWindChargeMs = now;
            CombatEvent ev = new CombatEvent(CombatEventType.WIND_CHARGE, relMs, "Wind Charge boost");
            ev.distance = oppDist;
            addEvent(ev);
            lastCombatActivityMs = now;
        } else if (stack.is(Items.CROSSBOW)) {
            if (net.minecraft.world.item.CrossbowItem.isCharged(stack)) {
                m.projectilesFired++;
                CombatEvent shotEv = new CombatEvent(CombatEventType.ATTACK, relMs, "Fired Crossbow");
                shotEv.distance = oppDist;
                addEvent(shotEv);
                if (pendingCartIgniteMs > 0 && (now - pendingCartIgniteMs) <= 2500L) {
                    long cartToBowMs = now - pendingCartIgniteMs;
                    cartToBowSum += cartToBowMs;
                    cartToBowCount++;
                    if (cartToBowMs > 450L) {
                        m.slowCartBowShots++;
                        addEvent(new CombatEvent(CombatEventType.CART_DETONATE, relMs,
                                String.format(Locale.ROOT, "Slow cart shot: fired crossbow %dms after cart place", cartToBowMs)));
                    }
                    pendingCartIgniteMs = 0;
                }
            }
            lastCombatActivityMs = now;
        } else if (stack.is(Items.BOW)) {
            // Bow release is measured accurately in onClientTick when draw ends
            lastCombatActivityMs = now;
        } else if (id.contains("spear")) {
            lastSpearActionMs = now;
            lastCombatActivityMs = now;
        } else if (stack.is(Items.LAVA_BUCKET) || stack.is(Items.WATER_BUCKET)) {
            m.bucketsUsed++;
            lastCombatActivityMs = now;
            CombatEvent ev = new CombatEvent(CombatEventType.BUCKET, relMs, shortItemName(id) + " used");
            ev.distance = oppDist;
            addEvent(ev);
        }
    }

    /**
     * Passively observes block/entity placement interactions (End Crystals, Obsidian, Rails, TNT Carts, Cobwebs, Anchors).
     */
    public void onBlockPlaceUse(Minecraft mc, ItemStack stack) {
        onBlockPlaceUse(mc, stack, null);
    }

    public void onBlockPlaceUse(Minecraft mc, ItemStack stack, net.minecraft.core.BlockPos clickedPos) {
        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;
        if (player == null || level == null || !isRecordingAllowed(mc)) return;
        drillEngine.onBlockPlaceUse(mc, config.activeTrainingTactic, stack, clickedPos);
        if (stack == null || stack.isEmpty()) return;

        long now = System.currentTimeMillis();
        String id = ModeDetector.itemId(stack);
        boolean isPvpPlace = stack.is(Items.END_CRYSTAL) || stack.is(Items.TNT_MINECART)
                || stack.is(Items.RESPAWN_ANCHOR) || stack.is(Items.COBWEB) || stack.is(Items.CREEPER_SPAWN_EGG) || id.contains("rail");

        if (activeFight == null && isPvpPlace) {
            LivingEntity near = findNearestOpponent(player, level, 14.0);
            if (near != null) ensureFightStarted(mc, near, now);
        }
        if (activeFight == null) return;

        long relMs = now - fightStartMs;
        LivingEntity opp = resolveOpponent(level);
        Double oppDist = opp != null ? (double) player.distanceTo(opp) : null;
        FightMetrics m = activeFight.metrics;
        ModeDetector.observeSingleItem(stack, fightKitProfile);

        if (stack.is(Items.CREEPER_SPAWN_EGG)) {
            m.creeperEggsUsed++;
            activeFight.mode = PvPMode.CREEPER;
            CombatEvent ev = new CombatEvent(CombatEventType.CREEPER_PLACE, relMs, "Placed Creeper");
            ev.distance = oppDist;
            addEvent(ev);
            lastCombatActivityMs = now;
        } else if (stack.is(Items.END_CRYSTAL)) {
            m.crystalsPlaced++;
            if (lastObbyPlaceMs > 0 && (now - lastObbyPlaceMs) <= 2000L) {
                obbyToCrystalSum += (now - lastObbyPlaceMs);
                obbyToCrystalCount++;
                lastObbyPlaceMs = 0;
            }
            lastCrystalPlaceMs = now;
            CombatEvent ev = new CombatEvent(CombatEventType.CRYSTAL_PLACE, relMs, "End Crystal placed");
            ev.distance = oppDist;
            addEvent(ev);
            lastCombatActivityMs = now;
        } else if (stack.is(Items.OBSIDIAN)) {
            m.obsidianPlaced++;
            lastObbyPlaceMs = now;
        } else if (stack.is(Items.RESPAWN_ANCHOR)) {
            m.anchorsDetonated++;
            CombatEvent ev = new CombatEvent(CombatEventType.ANCHOR_DETONATE, relMs, "Respawn Anchor placed/charged");
            ev.distance = oppDist;
            addEvent(ev);
            lastCombatActivityMs = now;
        } else if (stack.is(Items.TNT_MINECART)) {
            m.tntCartsPlaced++;
            lastMyCartPlaceMs = now;
            if (lastRailPlaceMs > 0 && (now - lastRailPlaceMs) <= 2500L) {
                railToCartSum += (now - lastRailPlaceMs);
                railToCartCount++;
                lastRailPlaceMs = 0;
            }
            pendingCartIgniteMs = now;
            CombatEvent ev = new CombatEvent(CombatEventType.CART_PLACE, relMs, "TNT Minecart placed");
            ev.distance = oppDist;
            addEvent(ev);
            lastCombatActivityMs = now;
        } else if (id.contains("rail")) {
            m.railsPlaced++;
            lastRailPlaceMs = now;
            CombatEvent ev = new CombatEvent(CombatEventType.RAIL_PLACE, relMs, "Rail placed");
            ev.distance = oppDist;
            addEvent(ev);
            lastCombatActivityMs = now;
        } else if (stack.is(Items.COBWEB)) {
            m.cobwebsPlaced++;
            CombatEvent ev = new CombatEvent(CombatEventType.COBWEB, relMs, "Cobweb placed");
            ev.distance = oppDist;
            addEvent(ev);
        } else if (stack.is(Items.LAVA_BUCKET) || stack.is(Items.WATER_BUCKET)) {
            m.bucketsUsed++;
            CombatEvent ev = new CombatEvent(CombatEventType.BUCKET, relMs, shortItemName(id) + " placed");
            ev.distance = oppDist;
            addEvent(ev);
        }
    }

    /**
     * Called every client tick (20Hz) from Fabric ClientTickEvents.END_CLIENT_TICK.
     */
    public void onClientTick(Minecraft mc) {
        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;
        com.pvpreview.cosmetics.KillEffectEngine.tick(mc);
        if (player == null || level == null) {
            if (activeFight != null) {
                finalizeFight(mc, FightResult.ENDED, "Disconnected / left world");
            }
            return;
        }
        if (!isRecordingAllowed(mc)) {
            if (activeFight != null) {
                finalizeFight(mc, FightResult.ENDED, "Recording paused");
            }
            return;
        }

        long now = System.currentTimeMillis();
        double selfHp = observeTotalHp(player);

        // Ground-truth singleplayer Practice Mode tick (verifies real arrows, carts, crystals, keys)
        drillEngine.onTick(mc, config.activeTrainingTactic);

        // Track sprint release, W-tap, and S-tap transitions (works even with ToggleSprint & Speed II)
        boolean sprintingNow = player.isSprinting();
        boolean forwardDown = mc.options.keyUp.isDown();
        boolean backDown = mc.options.keyDown.isDown();
        if ((prevSprinting && !sprintingNow)
                || (prevForwardDown && !forwardDown)
                || (!prevBackDown && backDown)) {
            lastSprintReleaseMs = now;
        }
        prevSprinting = sprintingNow;
        prevForwardDown = forwardDown;
        prevBackDown = backDown;

        // Track spear charging state in 1.21.11
        boolean chargingSpearNow = player.isUsingItem() && ModeDetector.itemId(player.getUseItem()).contains("spear");
        if (chargingSpearNow && !wasChargingSpear && activeFight != null) {
            activeFight.metrics.spearCharges++;
            lastSpearActionMs = now;
            CombatEvent ev = new CombatEvent(CombatEventType.SPEAR_CHARGE, now - fightStartMs, "Spear charge attack");
            LivingEntity opp = resolveOpponent(level);
            if (opp != null) ev.distance = (double) player.distanceTo(opp);
            addEvent(ev);
        }
        wasChargingSpear = chargingSpearNow;

        // Auto-start fight if we take sudden damage near another opponent
        if (activeFight == null) {
            boolean tookHit = (player.hurtTime > prevSelfHurtTime && player.hurtTime >= 8)
                    || (prevSelfTotalHp > 0 && selfHp < prevSelfTotalHp - 0.5);
            if (tookHit) {
                LivingEntity near = findNearestOpponent(player, level, 14.0);
                if (near != null) {
                    ensureFightStarted(mc, near, now);
                }
            }
            prevSelfTotalHp = selfHp;
            prevSelfHurtTime = player.hurtTime;
            lastPlayerPos = player.position();
            return;
        }

        // --- Active fight tick processing ---
        LivingEntity opp = resolveOpponent(level);
        Double dist = opp != null ? (double) player.distanceTo(opp) : null;

        // 1. World change, spectator transition, or true lobby teleport ends match cleanly
        if (trackedLevel != level) {
            finalizeFight(mc, FightResult.ENDED, "Dimension changed");
            return;
        }
        if (player.isSpectator()) {
            FightResult inferred = inferResultOnReset(player, opp);
            finalizeFight(mc, inferred, "Switched to spectator");
            return;
        }
        if (lastPlayerPos != null) {
            double jumpDist = player.position().distanceTo(lastPlayerPos);
            boolean recentPearl = (now - lastPearlThrowMs) <= 5000L;
            boolean oppStillInArena = opp != null && opp.isAlive() && dist != null && dist <= 64.0;
            if (jumpDist > ARENA_TELEPORT_THRESHOLD && !recentPearl && !oppStillInArena) {
                FightResult inferred = inferResultOnReset(player, opp);
                finalizeFight(mc, inferred, "Returned to lobby / arena reset");
                return;
            }
        }
        lastPlayerPos = player.position();

        long relMs = now - fightStartMs;
        FightMetrics m = activeFight.metrics;

        // Silently drop accidental lobby clicks where 0 real hits or damage occurred within 2.5 seconds
        boolean hasRealCombat = (m.confirmedHits + m.hitsTaken) > 0
                || (m.totalDamageDealt != null && m.totalDamageDealt > 0.0)
                || (m.totalDamageTaken != null && m.totalDamageTaken > 0.0);
        if (!hasRealCombat && relMs > 2500L) {
            activeFight = null;
            opponentEntityId = -1;
            pendingAttacks.clear();
            return;
        }

        // Keep fight alive as long as real combat started and opponent is still alive in the arena
        if (hasRealCombat && opp != null && opp.isAlive() && dist != null && dist <= ACTIVE_ENGAGEMENT_RADIUS) {
            lastCombatActivityMs = now;
        }

        // 2. Check death / end conditions
        if (!player.isAlive() || player.getHealth() <= 0.0f) {
            activeFight.finalSelfHp = 0.0;
            if (opp != null) activeFight.finalOppHp = observeTotalHp(opp);
            finalizeFight(mc, FightResult.LOSS, "You were eliminated");
            return;
        }
        if (opp != null && (!opp.isAlive() || opp.getHealth() <= 0.0f)) {
            activeFight.finalSelfHp = selfHp;
            activeFight.finalOppHp = 0.0;
            finalizeFight(mc, FightResult.WIN, "Opponent eliminated");
            return;
        }

        // 3. Continuously update monotonic kit snapshot & mode detection while kit/events unfold
        if (totalTicks % 20 == 0) {
            ModeDetector.observe(player, fightKitProfile);
            activeFight.mode = ModeDetector.classify(
                    fightKitProfile, m, resolveServerModeHint(mc, activeFight.opponentName));
        }

        // 4. Observe opponent HP / hurtTime to confirm pending attacks
        if (opp != null) {
            double oppHp = observeTotalHp(opp);
            boolean oppHurtSpike = opp.hurtTime > prevOppHurtTime && opp.hurtTime >= 7;
            boolean oppHpDropped = prevOppTotalHp > 0 && oppHp < prevOppTotalHp - 0.05;
            if (oppHpDropped) {
                anyOppHpChangeObserved = true;
            }
            // Never count 0-damage Wind Charge knockback hurtTime spikes as melee hits/combos
            boolean recentWindCharge = lastWindChargeMs > 0 && (now - lastWindChargeMs) <= 950L;
            if (oppHpDropped || (oppHurtSpike && !recentWindCharge)) {
                confirmPendingAttack(opp, now, oppHpDropped ? "hpDrop" : "hurtTime");
            }
            prevOppTotalHp = oppHp;
            prevOppHurtTime = opp.hurtTime;
        }

        // Expire pending attacks older than HIT_CONFIRM_WINDOW_MS
        resolveExpiredPendingAttacks(now);

        // If an airborne axe shield-stun was armed, check if player landed or timed out before following up with Mace
        if (pendingStunSlamAxeMs > 0) {
            long sinceAxe = now - pendingStunSlamAxeMs;
            if ((player.onGround() && sinceAxe > 120L) || sinceAxe > 1600L) {
                pendingStunSlamAxeMs = 0;
                m.stunSlamAttempts++;
                m.stunSlamsMissed++;
                boolean grounded = player.onGround();
                if (grounded) {
                    m.stunSlamFailGrounded++;
                    com.pvpreview.tactics.TacticCatalog.reportDrillAttempt(mc, config.activeTrainingTactic, "stun_slam", false,
                            "Landed on ground before mace follow-up");
                } else {
                    m.stunSlamFailTooSlow++;
                    com.pvpreview.tactics.TacticCatalog.reportDrillAttempt(mc, config.activeTrainingTactic, "stun_slam", false,
                            "Axe-to-mace swap too slow (> 1.6s)");
                }
                CombatEvent missEv = new CombatEvent(CombatEventType.STUN_SLAM_MISS, relMs,
                        grounded
                                ? String.format(Locale.ROOT, "Stun slam failed: touched ground %dms after axe stun before mace hit", sinceAxe)
                                : "Stun slam failed: swap to mace took too long (>1.6s)");
                missEv.distance = dist;
                addEvent(missEv);
            }
        }

        // Bow draw & release timing (critical for Cart PvP ignition speed!)
        boolean usingBowNow = player.isUsingItem() && player.getUseItem().is(Items.BOW);
        if (usingBowNow && !wasUsingBow) {
            bowDrawStartMs = now;
        } else if (!usingBowNow && wasUsingBow) {
            long drawMs = now - bowDrawStartMs;
            if (drawMs >= 140L && drawMs <= 5000L) {
                m.projectilesFired++;
                bowDrawSum += drawMs;
                bowDrawCount++;
                lastCombatActivityMs = now;
                CombatEvent bowEv = new CombatEvent(CombatEventType.ATTACK, relMs,
                        String.format(Locale.ROOT, "Fired Bow (%dms draw)", drawMs));
                bowEv.distance = dist;
                addEvent(bowEv);
                if (pendingCartIgniteMs > 0 && (now - pendingCartIgniteMs) <= 2500L) {
                    long cartToBowMs = now - pendingCartIgniteMs;
                    cartToBowSum += cartToBowMs;
                    cartToBowCount++;
                    if (cartToBowMs > 450L) {
                        m.slowCartBowShots++;
                        CombatEvent slowEv = new CombatEvent(CombatEventType.CART_DETONATE, relMs,
                                String.format(Locale.ROOT, "Slow cart ignition: fired bow %dms after cart place (draw %dms)", cartToBowMs, drawMs));
                        slowEv.distance = dist;
                        addEvent(slowEv);
                    }
                    pendingCartIgniteMs = 0;
                }
            }
        }
        wasUsingBow = usingBowNow;

        // Unignited TNT cart check (placed cart and waited >1.8s without shooting)
        if (pendingCartIgniteMs > 0 && (now - pendingCartIgniteMs) > 1800L) {
            m.unignitedCarts++;
            CombatEvent unig = new CombatEvent(CombatEventType.CART_PLACE, relMs,
                    "Placed TNT cart without firing bow within 1.8s");
            unig.distance = dist;
            addEvent(unig);
            pendingCartIgniteMs = 0;
        }

        // Buff uptime tracking (NethPot / DiaPot Strength & Speed discipline)
        boolean hasStrength = player.hasEffect(MobEffects.STRENGTH);
        boolean hasSpeed = player.hasEffect(MobEffects.SPEED);
        if (hasStrength) {
            hadStrengthEffect = true;
            strengthTicks++;
            consecutiveNoStrengthTicks = 0;
            loggedStrengthDrop = false;
        } else if (hadStrengthEffect || activeFight.mode == PvPMode.NETHPOT || activeFight.mode == PvPMode.DIAPOT) {
            noStrengthTicks++;
            consecutiveNoStrengthTicks++;
            if (hadStrengthEffect && consecutiveNoStrengthTicks == 60 && !loggedStrengthDrop) {
                loggedStrengthDrop = true;
                addEvent(new CombatEvent(CombatEventType.POTION, relMs,
                        "Strength ran out — kept fighting 3s+ without re-potting Strength"));
            }
        }
        if (hasSpeed) {
            hadSpeedEffect = true;
            speedTicks++;
        } else if (hadSpeedEffect || activeFight.mode == PvPMode.NETHPOT || activeFight.mode == PvPMode.DIAPOT) {
            noSpeedTicks++;
        }

        // Totem restock speed (Crystal / SMP)
        if (pendingTotemRestockMs > 0) {
            long sincePop = now - pendingTotemRestockMs;
            if (sincePop >= 60L && (player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)
                    || player.getMainHandItem().is(Items.TOTEM_OF_UNDYING))) {
                totemRestockSum += sincePop;
                totemRestockCount++;
                if (sincePop > 600L) {
                    m.slowTotemRestocks++;
                    addEvent(new CombatEvent(CombatEventType.TOTEM_POP, relMs,
                            String.format(Locale.ROOT, "Slow totem restock: exposed %dms without a totem", sincePop)));
                }
                pendingTotemRestockMs = 0;
            } else if (sincePop > 4000L) {
                m.slowTotemRestocks++;
                pendingTotemRestockMs = 0;
            }
        }

        // Shield disable follow-up timeout (Axe / Sword)
        if (pendingShieldFollowupMs > 0 && (now - pendingShieldFollowupMs) > 2200L) {
            m.wastedShieldDisables++;
            addEvent(new CombatEvent(CombatEventType.SHIELD_DISABLE, relMs,
                    "Wasted shield stun: landed 0 hits in 2.2s after breaking shield"));
            pendingShieldFollowupMs = 0;
        }

        // 5. Detect self damage taken & knockback
        boolean selfHurtSpike = player.hurtTime > prevSelfHurtTime && player.hurtTime >= 8;
        double selfDropAmt = prevSelfTotalHp > 0 ? (prevSelfTotalHp - selfHp) : 0.0;
        boolean selfHpDropped = selfDropAmt >= 0.9;
        boolean likelySelfWindPop = selfHurtSpike && selfDropAmt < 0.5 && lastWindChargeMs > 0 && (now - lastWindChargeMs) <= 900L;
        boolean farSelfTick = selfHurtSpike && selfDropAmt < 0.5 && dist != null && dist > 6.5;
        if ((selfHurtSpike && !likelySelfWindPop && !farSelfTick) || selfHpDropped) {
            lastCombatActivityMs = now;
            m.hitsTaken++;
            if (lastPotThrowMs > 0 && (now - lastPotThrowMs) <= 700L) {
                m.hitsTakenDuringPot++;
                addEvent(new CombatEvent(CombatEventType.POTION, relMs,
                        String.format(Locale.ROOT, "Punished during splash pot (%dms after throw)", now - lastPotThrowMs)));
            }
            if (!hasStrength && (hadStrengthEffect || activeFight.mode == PvPMode.NETHPOT || activeFight.mode == PvPMode.DIAPOT)) {
                m.hitsTakenWithoutStrength++;
            }
            double dmg = selfHpDropped ? (prevSelfTotalHp - selfHp) : 0.0;
            if (dmg > 0.0) {
                damageTakenSum += dmg;
                hasVerifiedDmgTaken = true;
            }
            CombatEvent ev = new CombatEvent(CombatEventType.DAMAGE_TAKEN, relMs,
                    dmg > 0.0
                            ? String.format(Locale.ROOT, "Took -%.1f HP (%.1f -> %.1f)", dmg, prevSelfTotalHp, selfHp)
                            : "Took hit (HP unchanged/absorbed)");
            ev.distance = dist;
            ev.hpBefore = prevSelfTotalHp > 0 ? prevSelfTotalHp : null;
            ev.hpAfter = selfHp;
            ev.byOpponent = true;
            addEvent(ev);

            // Combo tracking
            if (currentComboDealt > 0) {
                completedCombos.add(currentComboDealt);
                currentComboDealt = 0;
            }
            currentComboTaken++;
            if (currentComboTaken > m.longestComboTaken) {
                m.longestComboTaken = currentComboTaken;
            }

            // Exchange update
            touchExchange(relMs, false, dmg > 0 ? dmg : null, dist);

            // Knockback tracking
            Vec3 vel = player.getDeltaMovement();
            double horizSpeed = Math.hypot(vel.x, vel.z);
            if (horizSpeed > 0.22 || vel.y > 0.25) {
                m.knockbacksTaken++;
                if (dist != null) {
                    awaitingKbRecovery = true;
                    kbStartMs = now;
                    kbPreDist = dist;
                }
                CombatEvent kb = new CombatEvent(CombatEventType.KNOCKBACK, relMs,
                        String.format(Locale.ROOT, "Knockback impulse (v=%.2f)", horizSpeed));
                kb.distance = dist;
                kb.byOpponent = true;
                addEvent(kb);
            }
        }

        // Knockback recovery completion
        if (awaitingKbRecovery && dist != null) {
            long elapsed = now - kbStartMs;
            if (elapsed > 250 && dist > kbPreDist + 0.35 && elapsed < 450) {
                kbDeltaSum += (dist - kbPreDist);
                kbDeltaCount++;
            }
            if ((elapsed >= 200 && dist <= 3.15) || elapsed >= 2500) {
                if (elapsed < 2500) {
                    kbRecoverySum += elapsed;
                    kbRecoveryCount++;
                }
                awaitingKbRecovery = false;
            }
        }

        // Track shield cooldown disable on self
        boolean shieldCdNow = player.getCooldowns().isOnCooldown(new ItemStack(Items.SHIELD));
        if (shieldCdNow && !prevShieldOnCooldown) {
            // Backup check in case server didn't send entity event 30
            if (activeFight.events.isEmpty()
                    || activeFight.events.get(activeFight.events.size() - 1).type != CombatEventType.SHIELD_DISABLE
                    || (relMs - activeFight.events.get(activeFight.events.size() - 1).relMs) > 300) {
                m.shieldDisablesTaken++;
                CombatEvent ev = new CombatEvent(CombatEventType.SHIELD_DISABLE, relMs, "Shield put on cooldown (disabled)");
                ev.byOpponent = true;
                addEvent(ev);
            }
        }
        prevShieldOnCooldown = shieldCdNow;

        // Backup check for opponent shield disable (many PvP servers don't broadcast entity event 30 for opponents)
        if (opp != null && lastAxeSwingOnBlockingOppMs > 0L) {
            long sinceAxeShield = now - lastAxeSwingOnBlockingOppMs;
            if (sinceAxeShield > 450L) {
                lastAxeSwingOnBlockingOppMs = 0L;
            } else if (!isRaisingShield(opp) && (now - lastShieldDisableDealtMs) > 600L) {
                lastShieldDisableDealtMs = now;
                lastAxeSwingOnBlockingOppMs = 0L;
                m.shieldDisablesDealt++;
                drillEngine.onShieldDisabled(mc, config.activeTrainingTactic);
                pendingShieldFollowupMs = now;
                if (hasMaceInInventory(player) && (!player.onGround() || player.fallDistance >= 0.6)) {
                    pendingStunSlamAxeMs = now;
                }
                CombatEvent ev = new CombatEvent(CombatEventType.SHIELD_DISABLE, relMs, "Disabled opponent Shield");
                addEvent(ev);
            }
        }

        // Lowest HP & armor durability tracking
        if (m.lowestSelfHp == null || selfHp < m.lowestSelfHp) {
            m.lowestSelfHp = selfHp;
        }
        if (prevSelfTotalHp >= 8.0 && selfHp < 8.0) {
            m.timesBelowFourHearts++;
        }
        updateArmorPressure(player, m);

        // 6. Movement, Strafe & Spacing 20Hz Telemetry
        totalTicks++;
        m.totalTelemetryTicks = totalTicks;
        if (sprintingNow) sprintTicks++;
        if (!player.onGround()) jumpTicks++;

        Input input = player.input != null ? player.input.keyPresses : Input.EMPTY;
        boolean left = input.left() && !input.right();
        boolean right = input.right() && !input.left();
        String curStrafe = left ? "LEFT" : (right ? "RIGHT" : "NONE");
        if (left) {
            leftStrafeTicks++;
            exLeftTicks++;
        } else if (right) {
            rightStrafeTicks++;
            exRightTicks++;
        }
        if (!"NONE".equals(curStrafe) && !"NONE".equals(prevStrafeDir) && !curStrafe.equals(prevStrafeDir)) {
            m.strafeSwitches++;
        }
        if (!"NONE".equals(curStrafe)) {
            prevStrafeDir = curStrafe;
        }
        if (currentExchange != null && dist != null) {
            exDistSum += dist;
            exDistCount++;
        }

        // 7. Track Crystal & TNT Minecart Detonations nearby
        trackNearbyExplosives(player, level, relMs, dist, now);

        // 8. Close exchange if idle >= 2.0s
        if (currentExchange != null && (relMs - lastExchangeEventMs) >= EXCHANGE_GAP_MS) {
            closeCurrentExchange();
        }

        // 9. Sample HP curve every 10 ticks (0.5s) — Trust Mode: only plot opp HP for the primary locked opponent with valid non-spoofed HP
        if (totalTicks % 10 == 0) {
            Double oppHpSample = null;
            if (opp != null && anyOppHpChangeObserved && opp.isAlive()
                    && activeFight.opponentUuid != null
                    && activeFight.opponentUuid.equals(opp.getUUID().toString())) {
                double rawOppHp = observeTotalHp(opp);
                if (rawOppHp > 0.0 && rawOppHp <= 40.0) {
                    oppHpSample = rawOppHp;
                }
            }
            activeFight.hpSamples.add(new HpSample(relMs, selfHp, oppHpSample, dist));
        }

        prevSelfTotalHp = selfHp;
        prevSelfHurtTime = player.hurtTime;

        // 10. Auto-end fight after idle timeout (0 = Off)
        if (config.autoEndSeconds > 0) {
            long idleLimitMs = Math.max(4, config.autoEndSeconds) * 1000L;
            if ((now - lastCombatActivityMs) >= idleLimitMs) {
                FightResult inferred = inferResultOnTimeout(selfHp, opp);
                finalizeFight(mc, inferred, "Combat idle timeout (" + config.autoEndSeconds + "s)");
            }
        }
    }

    private void confirmPendingAttack(LivingEntity opp, long now, String source) {
        if (activeFight == null || pendingAttacks.isEmpty()) return;

        PendingAttack match = null;
        for (PendingAttack pa : pendingAttacks) {
            if (!pa.resolved && pa.targetEntityId == opp.getId()
                    && (now - pa.attackEpochMs) <= HIT_CONFIRM_WINDOW_MS) {
                match = pa;
                break;
            }
        }
        if (match == null) return;

        match.resolved = true;
        int latency = (int) Math.max(0, now - match.attackEpochMs);
        long relMs = now - fightStartMs;
        FightMetrics m = activeFight.metrics;
        m.confirmedHits++;
        lastCombatActivityMs = now;

        confirmLatencySum += latency;
        confirmLatencyCount++;

        if (pendingShieldFollowupMs > 0 && (now - pendingShieldFollowupMs) <= 3000L) {
            shieldFollowupSum += (now - pendingShieldFollowupMs);
            shieldFollowupCount++;
            pendingShieldFollowupMs = 0;
        }

        if (match.distance != null) {
            if (m.minHitDistance == null || match.distance < m.minHitDistance) m.minHitDistance = match.distance;
            if (m.maxHitDistance == null || match.distance > m.maxHitDistance) m.maxHitDistance = match.distance;
        }

        Double curOppHp = observeTotalHp(opp);
        Double dmg = null;
        if (match.targetHpAtSwing != null && curOppHp != null && curOppHp < match.targetHpAtSwing - 0.05) {
            dmg = match.targetHpAtSwing - curOppHp;
            damageDealtSum += dmg;
            hasVerifiedDmgDealt = true;
            anyOppHpChangeObserved = true;
        }

        if (match.isMace && match.fallHeight >= 1.5) {
            m.maceSmashConfirmed++;
        }
        if (match.stunSlamFollowup) {
            m.stunSlamsLanded++;
            com.pvpreview.tactics.TacticCatalog.reportDrillAttempt(Minecraft.getInstance(), config.activeTrainingTactic, "stun_slam", true,
                    String.format(Locale.ROOT, "Stun slam landed! (%.1fb fall)", match.fallHeight));
            CombatEvent ss = new CombatEvent(CombatEventType.STUN_SLAM, relMs,
                    String.format(Locale.ROOT, "Landed stun slam (%.1fb fall)", match.fallHeight));
            ss.distance = match.distance;
            ss.fallHeight = match.fallHeight;
            ss.confirmLatencyMs = latency;
            addEvent(ss);
        }

        if (match.distance != null && match.distance <= 6.0) {
            attackDistSum += match.distance;
            attackDistCount++;
        }

        if (match.critCondition) {
            m.critHits++;
            com.pvpreview.tactics.TacticCatalog.reportDrillAttempt(Minecraft.getInstance(), config.activeTrainingTactic, "crit_chain", true,
                    String.format(Locale.ROOT, "Clean falling crit! (%.1fb)", match.distance != null ? match.distance : 0.0));
        }
        drillEngine.onConfirmedHit(Minecraft.getInstance(), config.activeTrainingTactic,
                match.cooldownPct, match.isMace, match.isAxe, match.isSpear, match.targetBlockingAtSwing);

        if (match.sprintResetRecent) {
            m.sprintResetHits++;
            CombatEvent sr = new CombatEvent(CombatEventType.SPRINT_RESET, relMs, "Sprint-reset hit confirmed");
            sr.distance = match.distance;
            addEvent(sr);
        }

        // Combo tracking
        if (currentComboTaken > 0) currentComboTaken = 0;
        currentComboDealt++;
        if (currentComboDealt > m.longestComboDealt) {
            m.longestComboDealt = currentComboDealt;
        }

        // Exchange update
        touchExchange(relMs, true, dmg, match.distance);

        CombatEventType evType = match.critCondition ? CombatEventType.CRIT_HIT : CombatEventType.HIT_CONFIRMED;
        String detail;
        if (dmg != null) {
            detail = String.format(Locale.ROOT, "%s -%.1f HP (%.1f -> %.1f) [+%dms]",
                    match.critCondition ? "CRIT" : "Confirmed", dmg, match.targetHpAtSwing, curOppHp, latency);
        } else {
            detail = String.format(Locale.ROOT, "%s via %s [+%dms]",
                    match.critCondition ? "CRIT" : "Confirmed", source, latency);
        }
        CombatEvent ev = new CombatEvent(evType, relMs, detail);
        ev.distance = match.distance;
        ev.hpBefore = dmg != null ? match.targetHpAtSwing : null;
        ev.hpAfter = dmg != null ? curOppHp : null;
        ev.confirmLatencyMs = latency;
        ev.weaponId = match.weaponId;
        addEvent(ev);
    }

    private void resolveExpiredPendingAttacks(long now) {
        Iterator<PendingAttack> it = pendingAttacks.iterator();
        while (it.hasNext()) {
            PendingAttack pa = it.next();
            if (pa.resolved) {
                it.remove();
                continue;
            }
            if ((now - pa.attackEpochMs) > HIT_CONFIRM_WINDOW_MS) {
                it.remove();
                FightMetrics m = activeFight.metrics;
                if (pa.stunSlamFollowup) {
                    m.stunSlamsMissed++;
                    m.stunSlamFailNoReg++;
                    CombatEvent missEv = new CombatEvent(CombatEventType.STUN_SLAM_MISS, pa.relMs,
                            "Stun slam failed: mace follow-up didn't register (target in i-frames or late swing)");
                    missEv.distance = pa.distance;
                    missEv.fallHeight = pa.fallHeight;
                    addEvent(missEv);
                }
                // Trust Mode: if target was in hurt frames or packet telemetry couldn't verify, mark UNRESOLVED instead of guessing
                if (pa.targetHurtTimeAtSwing > 0) {
                    m.unresolvedAttempts++;
                    CombatEvent ev = new CombatEvent(CombatEventType.UNRESOLVED, pa.relMs,
                            "Unresolved swing (target in i-frames)");
                    ev.distance = pa.distance;
                    addEvent(ev);
                } else {
                    m.unresolvedAttempts++;
                    CombatEvent ev = new CombatEvent(CombatEventType.UNRESOLVED, pa.relMs,
                            "Unresolved swing (no server hurt confirmation)");
                    ev.distance = pa.distance;
                    addEvent(ev);
                }
            }
        }
    }

    private void touchExchange(long relMs, boolean weHit, Double dmg, Double dist) {
        if (currentExchange == null) {
            currentExchange = new ExchangeRecord();
            currentExchange.index = activeFight.exchanges.size() + 1;
            currentExchange.startMs = relMs;
            currentExchange.openingHitByUs = weHit;
            exLeftTicks = 0;
            exRightTicks = 0;
            exDistSum = 0;
            exDistCount = 0;
            addEvent(new CombatEvent(CombatEventType.EXCHANGE_START, relMs,
                    "Exchange #" + currentExchange.index + " (" + (weHit ? "You opened" : "Opp opened") + ")"));
        }
        lastExchangeEventMs = relMs;
        currentExchange.endMs = relMs;
        if (weHit) {
            currentExchange.hitsDealt++;
            if (dmg != null) {
                currentExchange.damageDealt = (currentExchange.damageDealt == null ? 0.0 : currentExchange.damageDealt) + dmg;
            }
        } else {
            currentExchange.hitsTaken++;
            if (dmg != null) {
                currentExchange.damageTaken = (currentExchange.damageTaken == null ? 0.0 : currentExchange.damageTaken) + dmg;
            }
        }
        if (dist != null) {
            exDistSum += dist;
            exDistCount++;
        }
    }

    private void closeCurrentExchange() {
        if (currentExchange == null || activeFight == null) return;
        if (exDistCount > 0) {
            currentExchange.avgDistance = exDistSum / exDistCount;
        }
        int totalStrafe = exLeftTicks + exRightTicks;
        if (totalStrafe < 4) {
            currentExchange.dominantStrafe = "STATIONARY";
        } else if (exLeftTicks > exRightTicks * 1.45) {
            currentExchange.dominantStrafe = "LEFT";
        } else if (exRightTicks > exLeftTicks * 1.45) {
            currentExchange.dominantStrafe = "RIGHT";
        } else {
            currentExchange.dominantStrafe = "BALANCED";
        }

        if (currentExchange.hitsDealt > currentExchange.hitsTaken) {
            currentExchange.winner = "YOU";
        } else if (currentExchange.hitsTaken > currentExchange.hitsDealt) {
            currentExchange.winner = "OPP";
        } else {
            currentExchange.winner = "EVEN";
        }

        activeFight.exchanges.add(currentExchange);
        currentExchange = null;
    }

    private void trackNearbyExplosives(LocalPlayer player, ClientLevel level, long relMs, Double oppDist, long now) {
        AABB box = player.getBoundingBox().inflate(14.0);
        Set<Integer> currentCrystalIds = new HashSet<>();
        for (EndCrystal crystal : level.getEntitiesOfClass(EndCrystal.class, box)) {
            currentCrystalIds.add(crystal.getId());
            trackedCrystals.put(crystal.getId(), crystal.position());
        }
        Iterator<Map.Entry<Integer, Vec3>> cit = trackedCrystals.entrySet().iterator();
        while (cit.hasNext()) {
            Map.Entry<Integer, Vec3> e = cit.next();
            if (!currentCrystalIds.contains(e.getKey())) {
                cit.remove();
                activeFight.metrics.crystalsDetonated++;
                if (lastCrystalPlaceMs > 0 && (now - lastCrystalPlaceMs) <= 2000L) {
                    crystalToPopSum += (now - lastCrystalPlaceMs);
                    crystalToPopCount++;
                    lastCrystalPlaceMs = 0;
                }
                lastCombatActivityMs = now;
                CombatEvent ev = new CombatEvent(CombatEventType.CRYSTAL_DETONATE, relMs, "End Crystal detonated");
                ev.distance = oppDist;
                addEvent(ev);
            }
        }

        Set<Integer> currentCartIds = new HashSet<>();
        for (MinecartTNT cart : level.getEntitiesOfClass(MinecartTNT.class, box)) {
            int cid = cart.getId();
            currentCartIds.add(cid);
            if (!trackedCarts.containsKey(cid) && lastMyCartPlaceMs > 0 && (now - lastMyCartPlaceMs) <= 1500L
                    && cart.distanceTo(player) <= 6.5) {
                myCartIds.add(cid);
            }
            trackedCarts.put(cid, cart.position());
        }
        Iterator<Map.Entry<Integer, Vec3>> mit = trackedCarts.entrySet().iterator();
        while (mit.hasNext()) {
            Map.Entry<Integer, Vec3> e = mit.next();
            if (!currentCartIds.contains(e.getKey())) {
                mit.remove();
                boolean isOurs = myCartIds.remove(e.getKey());
                if (isOurs && activeFight.metrics.tntCartsDetonated < activeFight.metrics.tntCartsPlaced) {
                    activeFight.metrics.tntCartsDetonated++;
                    lastCombatActivityMs = now;
                    if (pendingCartIgniteMs > 0 && (now - pendingCartIgniteMs) <= 2500L) {
                        long cartToDetMs = now - pendingCartIgniteMs;
                        cartToBowSum += cartToDetMs;
                        cartToBowCount++;
                        pendingCartIgniteMs = 0;
                    }
                    CombatEvent ev = new CombatEvent(CombatEventType.CART_DETONATE, relMs, "TNT Minecart detonated");
                    ev.distance = oppDist;
                    addEvent(ev);
                }
            }
        }
    }

    private void ensureFightStarted(Minecraft mc, LivingEntity opponent, long now) {
        if (mc.player == null || isLikelyInLobby(mc, mc.player, opponent) || !isValidOpponent(mc.player, opponent)) {
            return;
        }
        if (activeFight != null) {
            // Re-lock opponent if the previous entity vanished OR we haven't landed any confirmed hits on them yet
            // (fixes party/SMP fights where a nearby teammate/bystander was initially closer than the real enemy).
            boolean prevGone = opponentEntityId == -1 || mc.level == null || mc.level.getEntity(opponentEntityId) == null;
            boolean noHitsOnPrevYet = opponent.getId() != opponentEntityId && activeFight.metrics.confirmedHits == 0;
            if (prevGone || noHitsOnPrevYet) {
                opponentEntityId = opponent.getId();
                activeFight.opponentName = resolveCleanPlayerName(mc, opponent);
                activeFight.opponentUuid = opponent.getUUID().toString();
            }
            return;
        }

        resetAccumulators();
        fightStartMs = now;
        lastCombatActivityMs = now;
        trackedLevel = mc.level;
        opponentEntityId = opponent.getId();
        lastPlayerPos = mc.player != null ? mc.player.position() : null;
        lastOpponentPos = opponent.position();

        activeFight = new FightRecord();
        activeFight.id = now + "_" + UUID.randomUUID().toString().substring(0, 6);
        activeFight.startedAtEpochMs = now;
        activeFight.opponentName = resolveCleanPlayerName(mc, opponent);
        activeFight.opponentUuid = opponent.getUUID().toString();
        ServerData server = mc.getCurrentServer();
        activeFight.serverAddress = server != null ? server.ip : "singleplayer";
        activeFight.result = FightResult.LIVE;
        ModeDetector.observe(mc.player, fightKitProfile);
        activeFight.mode = ModeDetector.classify(
                fightKitProfile, activeFight.metrics, resolveServerModeHint(mc, activeFight.opponentName));
        maybeNotifyRival(mc, activeFight.opponentName);

        double selfHp = mc.player != null ? observeTotalHp(mc.player) : 20.0;
        double oppHp = observeTotalHp(opponent);
        prevSelfTotalHp = selfHp;
        prevSelfHurtTime = mc.player != null ? mc.player.hurtTime : 0;
        prevOppTotalHp = oppHp;
        prevOppHurtTime = opponent.hurtTime;

        CombatEvent start = new CombatEvent(CombatEventType.FIGHT_START, 0,
                "Engaged " + activeFight.opponentName + " [" + activeFight.mode.getDisplayName() + "]");
        if (mc.player != null) start.distance = (double) mc.player.distanceTo(opponent);
        start.hpBefore = selfHp;
        addEvent(start);
        activeFight.hpSamples.add(new HpSample(0, selfHp, oppHp, start.distance));
    }

    private void finalizeFight(Minecraft mc, FightResult result, String reason) {
        if (activeFight == null) return;
        closeCurrentExchange();
        if (currentComboDealt > 0) {
            completedCombos.add(currentComboDealt);
            currentComboDealt = 0;
        }

        if (mc.player != null) {
            ModeDetector.observe(mc.player, fightKitProfile);
        }
        activeFight.mode = ModeDetector.classify(
                fightKitProfile, activeFight.metrics, resolveServerModeHint(mc, activeFight.opponentName));
        recentChatModeHint = null;
        recentChatHintOpponent = null;
        recentChatModeHintMs = 0L;

        long now = System.currentTimeMillis();
        // Trim post-round idle samples & arena-reset instant heals (e.g. winner healed to 20 HP right as duel ends)
        trimPostRoundHpSamples(activeFight, lastCombatActivityMs - fightStartMs);
        activeFight.durationMs = Math.max(500L, now - fightStartMs);
        activeFight.result = result;
        if (mc.player != null && activeFight.finalSelfHp == null) {
            activeFight.finalSelfHp = observeTotalHp(mc.player);
        }
        LivingEntity opp = mc.level != null ? resolveOpponent(mc.level) : null;
        if (opp != null && activeFight.finalOppHp == null) {
            if (!opp.isAlive() || opp.getHealth() <= 0.0f) {
                activeFight.finalOppHp = 0.0;
            } else if (anyOppHpChangeObserved) {
                // Use the last trimmed combat sample if it exists so arena-reset 20 HP heal isn't saved as finalOppHp
                Double trimmedOpp = lastNonNullOppHp(activeFight);
                activeFight.finalOppHp = trimmedOpp != null ? trimmedOpp : observeTotalHp(opp);
            }
        }

        addEvent(new CombatEvent(CombatEventType.FIGHT_END, activeFight.durationMs,
                "Match ended: " + result.getLabel() + " (" + reason + ")"));

        recomputeMetrics(activeFight);
        activeFight.localCoachNotes = LocalCoachEngine.analyze(activeFight);

        // Only persist real combat where actual HP damage occurred (or a totem popped / player died).
        // Prevents lobby punching (where hurt animations/KB play with 0 real HP loss) from ever saving as a duel!
        FightMetrics m = activeFight.metrics;
        boolean realDamageTaken = m.totalDamageTaken != null && m.totalDamageTaken >= 0.5;
        boolean realDamageDealt = m.totalDamageDealt != null && m.totalDamageDealt >= 1.0;
        boolean meaningful = realDamageTaken
                || realDamageDealt
                || m.selfTotemsPopped > 0
                || m.oppTotemsPopped > 0
                || activeFight.result == FightResult.WIN
                || activeFight.result == FightResult.LOSS;

        Vec3 savedOppPos = lastOpponentPos;
        FightRecord finished = activeFight;
        activeFight = null;
        opponentEntityId = -1;
        lastOpponentPos = null;
        pendingAttacks.clear();
        trackedCrystals.clear();
        trackedCarts.clear();
        myCartIds.clear();
        lastMyCartPlaceMs = 0;

        if (meaningful) {
            storage.save(finished);
            com.pvpreview.cosmetics.TempoCosmeticsManager.reportFinishedMatchAsync(config, finished);
            com.pvpreview.tactics.TrainingRoutineManager.onFightFinished(mc, finished);
            if (com.pvpreview.PvPReviewClient.getClipRecorder() != null) {
                com.pvpreview.PvPReviewClient.getClipRecorder().onFightSaved(finished.id);
            }
            if (finished.result == FightResult.WIN) {
                spawnKillEffect(mc, opp, savedOppPos);
                maybeNotifyHighlight(mc, finished);
            }
            if (config.showSaveNotice && mc.player != null) {
                String rate = finished.metrics.hitConfirmRatePct != null
                        ? String.format(Locale.ROOT, "%.0f%% hit confirm", finished.metrics.hitConfirmRatePct)
                        : finished.metrics.confirmedHits + " hits";
                mc.player.displayClientMessage(Component.literal(
                        "§8[§bPvP Tempo§8] §7Saved §f" + finished.mode.getDisplayName()
                                + " §7vs §f" + finished.opponentName
                                + " §8(§a" + finished.result.getLabel() + "§8, " + rate + ") §7— press §e; §7to review"),
                        false);
            }
        } else if (com.pvpreview.PvPReviewClient.getClipRecorder() != null) {
            com.pvpreview.PvPReviewClient.getClipRecorder().onFightDiscarded();
        }
    }

    /**
     * Removes trailing post-combat idle samples (>1s after last combat activity) and instantaneous
     * end-of-round server arena heals (e.g. winner reset to 20.0 HP right as duel ends).
     */
    private static void trimPostRoundHpSamples(FightRecord fight, long lastCombatRelMs) {
        if (fight == null || fight.hpSamples == null || fight.hpSamples.size() <= 2) return;
        List<HpSample> samples = fight.hpSamples;
        long cutoffMs = Math.max(1500L, lastCombatRelMs + 1000L);
        while (samples.size() > 2 && samples.get(samples.size() - 1).relMs > cutoffMs) {
            samples.remove(samples.size() - 1);
        }
        // Strip sudden final-tick arena-reset heal spike to >=19.5 HP (+7 HP jump in 1 sample)
        for (int pass = 0; pass < 3 && samples.size() > 2; pass++) {
            HpSample last = samples.get(samples.size() - 1);
            HpSample prev = samples.get(samples.size() - 2);
            boolean oppResetSpike = last.oppHp != null && prev.oppHp != null
                    && last.oppHp >= 19.5 && (last.oppHp - prev.oppHp) >= 7.0;
            boolean selfResetSpike = last.selfHp != null && prev.selfHp != null
                    && last.selfHp >= 19.5 && (last.selfHp - prev.selfHp) >= 7.0;
            if (oppResetSpike || selfResetSpike) {
                samples.remove(samples.size() - 1);
            } else {
                break;
            }
        }
    }

    private static Double lastNonNullOppHp(FightRecord fight) {
        if (fight == null || fight.hpSamples == null) return null;
        for (int i = fight.hpSamples.size() - 1; i >= 0; i--) {
            Double v = fight.hpSamples.get(i).oppHp;
            if (v != null) return v;
        }
        return null;
    }

    private void maybeNotifyRival(Minecraft mc, String oppName) {
        if (mc == null || mc.player == null || oppName == null || oppName.isBlank() || "Unknown".equalsIgnoreCase(oppName.trim())) {
            return;
        }
        List<FightRecord> all = storage != null ? storage.getAllMatches() : null;
        if (all == null || all.isEmpty()) return;
        int total = 0, wins = 0, losses = 0;
        for (FightRecord r : all) {
            if (r == null || r.opponentName == null || !oppName.equalsIgnoreCase(r.opponentName.trim())) continue;
            total++;
            if (r.result == FightResult.WIN) wins++;
            else if (r.result == FightResult.LOSS) losses++;
        }
        // Strictly do nothing if we've never fought this player before
        if (total <= 0) return;
        mc.player.displayClientMessage(Component.literal(
                "§8[§cTempo§8] §fRival: §e" + oppName + " §8· §a" + wins + "W§7-§c" + losses + "L §7("
                        + total + (total == 1 ? " fight)" : " fights)")), false);
    }

    private void maybeNotifyHighlight(Minecraft mc, FightRecord finished) {
        if (mc == null || mc.player == null || finished == null || finished.metrics == null) return;
        String callout = null;
        if (finished.finalSelfHp != null && finished.finalSelfHp > 0.0 && finished.finalSelfHp <= 4.0) {
            double hearts = finished.finalSelfHp / 2.0;
            callout = String.format(Locale.ROOT, "Clutch win (%.1f hearts left)!", hearts);
        } else if (finished.metrics.longestComboDealt >= 5) {
            callout = "Clean " + finished.metrics.longestComboDealt + "-hit combo!";
        } else if (finished.durationMs > 0 && finished.durationMs <= 12_000L) {
            callout = "Fast " + Math.max(1L, finished.durationMs / 1000L) + "s stomp!";
        }
        if (callout == null) return;
        String clipHint = (config != null && config.replayRecordingEnabled) ? " §7· Press §eF8 §7to save clip" : "";
        mc.player.displayClientMessage(Component.literal("§8[§cTempo§8] §a★ " + callout + clipHint), false);
    }

    private void spawnKillEffect(Minecraft mc, LivingEntity opp, Vec3 fallbackPos) {
        if (mc == null || mc.level == null || config == null || config.killEffect == null) return;
        if (!com.pvpreview.cosmetics.TempoCosmeticsManager.hasKillEffectAccess(config, config.killEffect)) return;
        if (opp != null) {
            com.pvpreview.cosmetics.KillEffectEngine.trigger(mc, opp, config.killEffect);
        } else if (fallbackPos != null) {
            com.pvpreview.cosmetics.KillEffectEngine.triggerAt(mc, fallbackPos, config.killEffect);
        } else {
            com.pvpreview.cosmetics.KillEffectEngine.trigger(mc, null, config.killEffect);
        }
    }

    private void recomputeMetrics(FightRecord fight) {
        FightMetrics m = fight.metrics;
        int verifiedOutcomes = m.confirmedHits + m.confirmedMisses;
        m.hitConfirmRatePct = verifiedOutcomes > 0 ? (m.confirmedHits * 100.0) / verifiedOutcomes : null;
        m.avgConfirmLatencyMs = confirmLatencyCount > 0 ? confirmLatencySum / confirmLatencyCount : null;
        m.avgAttackCooldownPct = cooldownCount > 0 ? cooldownSum / cooldownCount : null;
        m.fullChargeSwingPct = cooldownCount > 0 ? (fullChargeCount * 100.0) / cooldownCount : null;
        m.critRatePct = m.confirmedHits > 0 ? (m.critHits * 100.0) / m.confirmedHits : null;
        m.sprintResetRatePct = m.confirmedHits > 0 ? (m.sprintResetHits * 100.0) / m.confirmedHits : null;

        m.avgAttackDistance = attackDistCount > 0 ? attackDistSum / attackDistCount : null;
        m.idealRangePct = attackDistCount > 0 ? (idealRangeCount * 100.0) / attackDistCount : null;

        m.sprintRatioPct = totalTicks > 0 ? (sprintTicks * 100.0) / totalTicks : null;
        m.jumpRatioPct = totalTicks > 0 ? (jumpTicks * 100.0) / totalTicks : null;
        m.leftStrafePct = totalTicks > 0 ? (leftStrafeTicks * 100.0) / totalTicks : null;
        m.rightStrafePct = totalTicks > 0 ? (rightStrafeTicks * 100.0) / totalTicks : null;

        m.avgKbRecoveryMs = kbRecoveryCount > 0 ? kbRecoverySum / kbRecoveryCount : null;
        m.avgKbSpacingDelta = kbDeltaCount > 0 ? kbDeltaSum / kbDeltaCount : null;

        m.crosshairOnTargetPct = aimOffsetCount > 0 ? (crosshairOnTargetCount * 100.0) / aimOffsetCount : null;
        m.avgAimOffsetDeg = aimOffsetCount > 0 ? aimOffsetSum / aimOffsetCount : null;

        m.avgPotSelfHp = potHpCount > 0 ? potHpSum / potHpCount : null;
        m.avgPotOppDistance = potDistCount > 0 ? potDistSum / potDistCount : null;
        m.avgMaceFallHeight = maceFallCount > 0 ? maceFallSum / maceFallCount : null;
        m.avgAxeToMaceSwapMs = axeToMaceSwapCount > 0 ? axeToMaceSwapSum / axeToMaceSwapCount : null;
        m.avgRailToCartMs = railToCartCount > 0 ? railToCartSum / railToCartCount : null;
        m.avgCartToBowMs = cartToBowCount > 0 ? cartToBowSum / cartToBowCount : null;
        m.avgBowDrawMs = bowDrawCount > 0 ? bowDrawSum / bowDrawCount : null;
        m.avgObbyToCrystalMs = obbyToCrystalCount > 0 ? obbyToCrystalSum / obbyToCrystalCount : null;
        m.avgCrystalToPopMs = crystalToPopCount > 0 ? crystalToPopSum / crystalToPopCount : null;
        m.avgTotemRestockMs = totemRestockCount > 0 ? totemRestockSum / totemRestockCount : null;
        m.avgShieldDisableFollowupMs = shieldFollowupCount > 0 ? shieldFollowupSum / shieldFollowupCount : null;

        int strTotal = strengthTicks + noStrengthTicks;
        if (strTotal >= 20 && (hadStrengthEffect || fight.mode == PvPMode.NETHPOT || fight.mode == PvPMode.DIAPOT)) {
            m.strengthUptimePct = (strengthTicks * 100.0) / strTotal;
            m.secondsWithoutStrength = noStrengthTicks / 20.0;
        }
        int spdTotal = speedTicks + noSpeedTicks;
        if (spdTotal >= 20 && (hadSpeedEffect || fight.mode == PvPMode.NETHPOT || fight.mode == PvPMode.DIAPOT)) {
            m.speedUptimePct = (speedTicks * 100.0) / spdTotal;
            m.secondsWithoutSpeed = noSpeedTicks / 20.0;
        }

        m.opponentHpVerified = anyOppHpChangeObserved;
        m.totalDamageDealt = hasVerifiedDmgDealt ? damageDealtSum : null;
        m.totalDamageTaken = hasVerifiedDmgTaken ? damageTakenSum : null;
        double sec = Math.max(1.0, (System.currentTimeMillis() - fightStartMs) / 1000.0);
        m.dpsDealt = hasVerifiedDmgDealt ? damageDealtSum / sec : null;

        if (!completedCombos.isEmpty()) {
            double sum = 0;
            for (int c : completedCombos) sum += c;
            m.avgComboLength = sum / completedCombos.size();
        } else if (currentComboDealt > 0) {
            m.avgComboLength = (double) currentComboDealt;
        }

        // Exchange summary + repeated same-side strafe streak detection
        List<ExchangeRecord> exs = fight.exchanges;
        m.totalExchanges = exs.size();
        m.exchangesWon = 0;
        m.exchangesLost = 0;
        m.exchangesEven = 0;
        int firstHitsUs = 0;
        int firstHitsKnown = 0;
        int curStreak = 0;
        String curSide = null;
        int maxStreak = 0;
        String maxSide = null;

        for (ExchangeRecord ex : exs) {
            if ("YOU".equals(ex.winner)) m.exchangesWon++;
            else if ("OPP".equals(ex.winner)) m.exchangesLost++;
            else m.exchangesEven++;

            if (ex.openingHitByUs != null) {
                firstHitsKnown++;
                if (ex.openingHitByUs) firstHitsUs++;
            }

            if ("LEFT".equals(ex.dominantStrafe) || "RIGHT".equals(ex.dominantStrafe)) {
                if (ex.dominantStrafe.equals(curSide)) {
                    curStreak++;
                } else {
                    curSide = ex.dominantStrafe;
                    curStreak = 1;
                }
                if (curStreak > maxStreak) {
                    maxStreak = curStreak;
                    maxSide = curSide;
                }
            } else {
                curSide = null;
                curStreak = 0;
            }
        }
        m.firstHitAdvantagePct = firstHitsKnown > 0 ? (firstHitsUs * 100.0) / firstHitsKnown : null;
        m.maxRepeatedStrafeExchanges = maxStreak;
        m.repeatedStrafeSide = maxSide;
    }

    private PvPMode resolveServerModeHint(Minecraft mc, String oppName) {
        PvPMode sbMode = ModeDetector.extractScoreboardMode(mc);
        if (sbMode != null) return sbMode;
        if (recentChatModeHint != null && (System.currentTimeMillis() - recentChatModeHintMs) <= 45_000L) {
            if (recentChatHintOpponent == null
                    || (oppName != null && recentChatHintOpponent.equalsIgnoreCase(oppName))) {
                return recentChatModeHint;
            }
        }
        return null;
    }

    private void resetAccumulators() {
        fightKitProfile.reset();
        pendingAttacks.clear();
        trackedCrystals.clear();
        trackedCarts.clear();
        myCartIds.clear();
        lastMyCartPlaceMs = 0;
        currentExchange = null;
        completedCombos.clear();
        currentComboDealt = 0;
        currentComboTaken = 0;
        confirmLatencySum = 0;
        confirmLatencyCount = 0;
        cooldownSum = 0;
        cooldownCount = 0;
        fullChargeCount = 0;
        attackDistSum = 0;
        attackDistCount = 0;
        idealRangeCount = 0;
        kbRecoverySum = 0;
        kbRecoveryCount = 0;
        kbDeltaSum = 0;
        kbDeltaCount = 0;
        aimOffsetSum = 0;
        aimOffsetCount = 0;
        crosshairOnTargetCount = 0;
        potHpSum = 0;
        potHpCount = 0;
        potDistSum = 0;
        potDistCount = 0;
        maceFallSum = 0;
        maceFallCount = 0;
        anyOppHpChangeObserved = false;
        damageDealtSum = 0;
        hasVerifiedDmgDealt = false;
        damageTakenSum = 0;
        hasVerifiedDmgTaken = false;
        totalTicks = 0;
        sprintTicks = 0;
        jumpTicks = 0;
        leftStrafeTicks = 0;
        rightStrafeTicks = 0;
        awaitingKbRecovery = false;
        prevStrafeDir = "NONE";
        pendingStunSlamAxeMs = 0;
        lastWindChargeMs = 0;
        lastReplaySampleMs = 0;
        lastPearlThrowMs = 0;
        hadStrengthEffect = false;
        hadSpeedEffect = false;
        strengthTicks = 0;
        speedTicks = 0;
        noStrengthTicks = 0;
        noSpeedTicks = 0;
        consecutiveNoStrengthTicks = 0;
        loggedStrengthDrop = false;
        lastPotThrowMs = 0;
        axeToMaceSwapSum = 0;
        axeToMaceSwapCount = 0;
        lastRailPlaceMs = 0;
        railToCartSum = 0;
        railToCartCount = 0;
        pendingCartIgniteMs = 0;
        cartToBowSum = 0;
        cartToBowCount = 0;
        wasUsingBow = false;
        bowDrawStartMs = 0;
        bowDrawSum = 0;
        bowDrawCount = 0;
        lastObbyPlaceMs = 0;
        obbyToCrystalSum = 0;
        obbyToCrystalCount = 0;
        lastCrystalPlaceMs = 0;
        crystalToPopSum = 0;
        crystalToPopCount = 0;
        pendingTotemRestockMs = 0;
        totemRestockSum = 0;
        totemRestockCount = 0;
        pendingShieldFollowupMs = 0;
        shieldFollowupSum = 0;
        shieldFollowupCount = 0;
    }

    private void updateArmorPressure(LocalPlayer player, FightMetrics m) {
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            ItemStack stack = player.getItemBySlot(slot);
            if (!stack.isEmpty() && stack.isDamageableItem() && stack.getMaxDamage() > 0) {
                double pct = ((stack.getMaxDamage() - stack.getDamageValue()) * 100.0) / stack.getMaxDamage();
                if (m.lowestArmorDurabilityPct == null || pct < m.lowestArmorDurabilityPct) {
                    m.lowestArmorDurabilityPct = pct;
                }
            }
        }
    }

    private static String resolveCleanPlayerName(Minecraft mc, LivingEntity entity) {
        if (entity instanceof Player p && mc != null && mc.getConnection() != null) {
            var info = mc.getConnection().getPlayerInfo(p.getUUID());
            if (info != null && info.getProfile() != null && info.getProfile().name() != null
                    && !info.getProfile().name().isBlank()) {
                return info.getProfile().name().trim();
            }
        }
        String raw = entity.getScoreboardName();
        return raw != null ? raw.replaceAll("§.", "").trim() : "Opponent";
    }

    private boolean isValidOpponent(LocalPlayer self, LivingEntity target) {
        if (target == null || target.getId() == self.getId() || !target.isAlive()) return false;
        if (target instanceof Player p) {
            if (p.isSpectator()) return false;
            // Exclude teammates in party/team modes when friendly fire is off
            if (self.isAlliedTo(p) && self.getTeam() != null && !self.getTeam().isAllowFriendlyFire()) {
                return false;
            }
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && !mc.isLocalServer() && mc.getConnection() != null) {
                // Reject server lobby NPCs (Citizens/PacketEvents NPCs use UUID v2 or aren't in Tab list)
                if (p.getUUID().version() == 2) return false;
                if (mc.getConnection().getPlayerInfo(p.getUUID()) == null) return false;
            }
            return true;
        }
        return config.trackMobsForTesting;
    }

    /**
     * Detects PvP server lobbies (no body armor + lobby menu/challenge items, or two unarmored players
     * tapping each other with a lobby duel sword) so walking around or clicking players in a hub never starts a fake match.
     */
    private static boolean isLikelyInLobby(Minecraft mc, LocalPlayer player, LivingEntity opponent) {
        if (player == null) return false;
        boolean selfUnarmored = player.getItemBySlot(EquipmentSlot.CHEST).isEmpty()
                && player.getItemBySlot(EquipmentSlot.LEGS).isEmpty()
                && player.getItemBySlot(EquipmentSlot.FEET).isEmpty();
        if (!selfUnarmored) {
            return false; // Wearing body armor -> real kit, not a lobby
        }
        for (int i = 0; i < 9; i++) {
            ItemStack st = player.getInventory().getItem(i);
            if (st.isEmpty()) continue;
            if (st.is(Items.COMPASS) || st.is(Items.CLOCK) || st.is(Items.NETHER_STAR)
                    || st.is(Items.NAME_TAG) || st.is(Items.BOOK) || st.is(Items.WRITABLE_BOOK)
                    || st.is(Items.CHEST) || st.is(Items.ENDER_EYE) || st.is(Items.EMERALD)
                    || st.is(Items.PAPER) || st.is(Items.ANVIL) || st.is(Items.BARRIER)
                    || st.is(Items.FEATHER) || st.is(Items.PLAYER_HEAD) || st.is(Items.SLIME_BALL)) {
                return true;
            }
            String name = st.getHoverName().getString().toLowerCase(Locale.ROOT);
            if (name.contains("duel") || name.contains("queue") || name.contains("unranked")
                    || name.contains("ranked") || name.contains("party") || name.contains("lobby")
                    || name.contains("hub") || name.contains("kit") || name.contains("cosmetic")
                    || name.contains("settings") || name.contains("profile") || name.contains("selector")
                    || name.contains("challenge") || name.contains("1v1") || name.contains("spectate")
                    || name.contains("ffa") || name.contains("arena") || name.contains("join")
                    || name.contains("play")) {
                return true;
            }
        }
        // On multiplayer servers, two completely unarmored players swinging swords at each other is a lobby duel-request tap
        if (mc != null && !mc.isLocalServer() && opponent instanceof Player oppPlayer) {
            boolean oppUnarmored = oppPlayer.getItemBySlot(EquipmentSlot.CHEST).isEmpty()
                    && oppPlayer.getItemBySlot(EquipmentSlot.LEGS).isEmpty()
                    && oppPlayer.getItemBySlot(EquipmentSlot.FEET).isEmpty();
            String mainId = ModeDetector.itemId(player.getMainHandItem());
            if (oppUnarmored && mainId.endsWith("_sword")) {
                return true;
            }
        }
        return false;
    }

    private LivingEntity findNearestOpponent(LocalPlayer self, ClientLevel level, double radius) {
        AABB box = self.getBoundingBox().inflate(radius);
        LivingEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (LivingEntity le : level.getEntitiesOfClass(LivingEntity.class, box)) {
            if (!isValidOpponent(self, le)) continue;
            double d = self.distanceToSqr(le);
            if (d < bestDist) {
                bestDist = d;
                best = le;
            }
        }
        return best;
    }

    private LivingEntity resolveOpponent(ClientLevel level) {
        if (opponentEntityId == -1 || level == null) return null;
        Entity e = level.getEntity(opponentEntityId);
        if (e instanceof LivingEntity le) {
            lastOpponentPos = le.position();
            return le;
        }
        return null;
    }

    private FightResult inferResultOnReset(LocalPlayer self, LivingEntity opp) {
        if (!self.isAlive() || self.getHealth() <= 0) return FightResult.LOSS;
        if (opp != null && (!opp.isAlive() || opp.getHealth() <= 0)) return FightResult.WIN;
        return FightResult.ENDED;
    }

    private FightResult inferResultOnTimeout(double selfHp, LivingEntity opp) {
        if (opp == null || !opp.isAlive() || opp.getHealth() <= 0) {
            return activeFight.metrics.confirmedHits > activeFight.metrics.hitsTaken ? FightResult.WIN : FightResult.ENDED;
        }
        return FightResult.ENDED;
    }

    private void addEvent(CombatEvent ev) {
        if (activeFight != null && activeFight.events.size() < 600) {
            activeFight.events.add(ev);
        }
    }

    private static double observeTotalHp(LivingEntity entity) {
        return Math.max(0.0, entity.getHealth() + entity.getAbsorptionAmount());
    }

    private static double computeAimAngleDeg(LocalPlayer player, LivingEntity target) {
        Vec3 eye = player.getEyePosition();
        Vec3 targetCenter = target.position().add(0, target.getBbHeight() * 0.65, 0);
        Vec3 toTarget = targetCenter.subtract(eye).normalize();
        Vec3 look = player.getLookAngle().normalize();
        double dot = Math.max(-1.0, Math.min(1.0, look.dot(toTarget)));
        return Math.toDegrees(Math.acos(dot));
    }

    private static boolean hasMaceInInventory(LocalPlayer player) {
        if (player == null) return false;
        if (player.getMainHandItem().is(Items.MACE) || player.getOffhandItem().is(Items.MACE)) return true;
        var inv = player.getInventory();
        for (int i = 0; i < 36; i++) {
            if (inv.getItem(i).is(Items.MACE)) return true;
        }
        return false;
    }

    private static String shortItemName(String id) {
        if (id == null || id.isBlank()) return "Hand";
        int colon = id.indexOf(':');
        String clean = colon >= 0 ? id.substring(colon + 1) : id;
        return clean.replace('_', ' ');
    }
}
