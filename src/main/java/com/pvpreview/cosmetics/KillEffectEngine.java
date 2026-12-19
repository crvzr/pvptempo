package com.pvpreview.cosmetics;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * Client-side choreographed multi-tick kill effect engine (particles, sounds, and client entities).
 */
public final class KillEffectEngine {
    private static final List<ActiveEffect> ACTIVE = new ArrayList<>();
    private static int nextClientEntityId = -910000;

    private static final DustParticleOptions CRIMSON_DEEP = new DustParticleOptions(0xE5192B, 2.0f);
    private static final DustParticleOptions CRIMSON_BRIGHT = new DustParticleOptions(0xFF4D5E, 1.5f);
    private static final DustParticleOptions LIGHTNING_CYAN = new DustParticleOptions(0x38BDF8, 1.8f);
    private static final DustParticleOptions LIGHTNING_WHITE = new DustParticleOptions(0xE0F2FE, 1.5f);
    private static final DustParticleOptions GOLD_RICH = new DustParticleOptions(0xF59E0B, 1.9f);
    private static final DustParticleOptions GOLD_BRIGHT = new DustParticleOptions(0xFDE047, 1.6f);
    private static final DustParticleOptions VOID_DEEP = new DustParticleOptions(0x7C3AED, 1.9f);
    private static final DustParticleOptions VOID_BRIGHT = new DustParticleOptions(0xC084FC, 1.8f);
    private static final DustParticleOptions FROST_ICE = new DustParticleOptions(0x7DD3FC, 2.0f);
    private static final DustParticleOptions FROST_WHITE = new DustParticleOptions(0xF0F9FF, 1.6f);
    private static final DustParticleOptions SAKURA_PINK = new DustParticleOptions(0xF472B6, 1.9f);
    private static final DustParticleOptions SAKURA_SOFT = new DustParticleOptions(0xFBCFE8, 1.5f);
    private static final DustParticleOptions SOLAR_ORANGE = new DustParticleOptions(0xFF6B00, 2.0f);
    private static final DustParticleOptions SOLAR_GOLD = new DustParticleOptions(0xFDE047, 1.8f);
    private static final DustParticleOptions DEV_RED = new DustParticleOptions(0xFF1E32, 2.1f);
    private static final DustParticleOptions DEV_OBSIDIAN = new DustParticleOptions(0x111116, 2.1f);
    private static final DustParticleOptions DEV_WHITE = new DustParticleOptions(0xFFFFFF, 1.6f);

    private KillEffectEngine() {}

    public static void trigger(Minecraft mc, LivingEntity target, String effectId) {
        if (mc == null || mc.level == null || effectId == null) return;
        Vec3 pos = target != null ? target.position() : (mc.player != null ? mc.player.position() : null);
        if (pos == null) return;
        triggerAt(mc, pos, effectId);
    }

    public static void triggerPreviewInWorld(Minecraft mc, String effectId) {
        if (mc == null || mc.level == null || mc.player == null || effectId == null) return;
        Vec3 look = mc.player.getLookAngle();
        Vec3 flat = new Vec3(look.x, 0.0, look.z);
        if (flat.lengthSqr() < 1e-4) flat = new Vec3(0.0, 0.0, 1.0);
        flat = flat.normalize();
        Vec3 pos = mc.player.position().add(flat.scale(3.6));
        triggerAt(mc, pos, effectId);
    }

    public static void triggerAt(Minecraft mc, Vec3 pos, String effectId) {
        if (mc == null || mc.level == null || pos == null || effectId == null) return;
        String fx = effectId.trim().toLowerCase(Locale.ROOT);
        if (fx.isEmpty() || "none".equals(fx)) return;
        int maxTicks = switch (fx) {
            case "crimson" -> 28;
            case "lightning" -> 22;
            case "gold" -> 30;
            case "void" -> 32;
            case "frostbite" -> 30;
            case "sakura" -> 34;
            case "pulse" -> 26;
            case "supernova" -> 34;
            case "tempo_dev_nova" -> 34;
            default -> 0;
        };
        if (maxTicks <= 0) return;
        ActiveEffect eff = new ActiveEffect(fx, pos, maxTicks);
        ACTIVE.add(eff);
        stepEffect(mc.level, eff);
        eff.tick++;
    }

    /**
     * Triggers a compact, vision-safe elemental totem pop particle burst matching the equipped kill effect.
     */
    public static void triggerTotemPop(Minecraft mc, net.minecraft.world.entity.Entity target, String effectId) {
        if (mc == null || mc.level == null || target == null || effectId == null) return;
        String fx = effectId.trim().toLowerCase(Locale.ROOT);
        if (fx.isEmpty() || "none".equals(fx)) return;
        ActiveEffect eff = new ActiveEffect("totem:" + fx, target.position(), 14);
        ACTIVE.add(eff);
        stepEffect(mc.level, eff);
        eff.tick++;
    }

    public static void triggerTotemPopPreviewInWorld(Minecraft mc, String effectId) {
        if (mc == null || mc.level == null || mc.player == null || effectId == null) return;
        String fx = effectId.trim().toLowerCase(Locale.ROOT);
        if (fx.isEmpty() || "none".equals(fx)) return;
        Vec3 look = mc.player.getLookAngle();
        Vec3 flat = new Vec3(look.x, 0.0, look.z);
        if (flat.lengthSqr() < 1e-4) flat = new Vec3(0.0, 0.0, 1.0);
        flat = flat.normalize();
        Vec3 pos = mc.player.position().add(flat.scale(3.0));
        ActiveEffect eff = new ActiveEffect("totem:" + fx, pos, 14);
        ACTIVE.add(eff);
        stepEffect(mc.level, eff);
        eff.tick++;
    }

    public static void tick(Minecraft mc) {
        if (mc == null || mc.level == null) {
            ACTIVE.clear();
            return;
        }
        if (ACTIVE.isEmpty()) return;
        ClientLevel level = mc.level;
        Iterator<ActiveEffect> it = ACTIVE.iterator();
        while (it.hasNext()) {
            ActiveEffect eff = it.next();
            if (eff.tick >= eff.maxTicks) {
                if (eff.clientBoltId != 0 && level.getEntity(eff.clientBoltId) != null) {
                    level.removeEntity(eff.clientBoltId, net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
                }
                it.remove();
                continue;
            }
            stepEffect(level, eff);
            if (eff.clientBoltId != 0 && eff.tick == 8 && level.getEntity(eff.clientBoltId) != null) {
                level.removeEntity(eff.clientBoltId, net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
                eff.clientBoltId = 0;
            }
            eff.tick++;
        }
    }

    private static void stepEffect(ClientLevel level, ActiveEffect eff) {
        if (eff.type.startsWith("totem:")) {
            stepTotemPop(level, eff, eff.type.substring("totem:".length()));
            return;
        }
        switch (eff.type) {
            case "crimson" -> stepCrimson(level, eff);
            case "lightning" -> stepLightning(level, eff);
            case "gold" -> stepGold(level, eff);
            case "void" -> stepVoid(level, eff);
            case "frostbite" -> stepFrostbite(level, eff);
            case "sakura" -> stepSakura(level, eff);
            case "pulse" -> stepPulse(level, eff);
            case "supernova" -> stepSupernova(level, eff);
            case "tempo_dev_nova" -> stepDevNova(level, eff);
            default -> {}
        }
    }

    private static void stepTotemPop(ClientLevel level, ActiveEffect eff, String fx) {
        Vec3 p = eff.pos;
        int t = eff.tick;
        var rng = level.random;

        DustParticleOptions primary;
        DustParticleOptions secondary;
        net.minecraft.core.particles.ParticleOptions accent;
        switch (fx) {
            case "frostbite" -> {
                primary = FROST_ICE;
                secondary = FROST_WHITE;
                accent = ParticleTypes.SNOWFLAKE;
            }
            case "lightning" -> {
                primary = LIGHTNING_CYAN;
                secondary = LIGHTNING_WHITE;
                accent = ParticleTypes.ELECTRIC_SPARK;
            }
            case "gold" -> {
                primary = GOLD_RICH;
                secondary = GOLD_BRIGHT;
                accent = ParticleTypes.END_ROD;
            }
            case "void" -> {
                primary = VOID_DEEP;
                secondary = VOID_BRIGHT;
                accent = ParticleTypes.PORTAL;
            }
            case "sakura" -> {
                primary = SAKURA_PINK;
                secondary = SAKURA_SOFT;
                accent = ParticleTypes.CHERRY_LEAVES;
            }
            case "supernova" -> {
                primary = SOLAR_GOLD;
                secondary = LIGHTNING_CYAN;
                accent = ParticleTypes.END_ROD;
            }
            case "tempo_dev_nova" -> {
                primary = DEV_RED;
                secondary = DEV_WHITE;
                accent = ParticleTypes.END_ROD;
            }
            default -> { // crimson, pulse
                primary = CRIMSON_DEEP;
                secondary = CRIMSON_BRIGHT;
                accent = ParticleTypes.CRIT;
            }
        }

        // Subtle elemental chime on tick 0 (doesn't drown out vanilla totem pop)
        if (t == 0 && "frostbite".equals(fx)) {
            level.playLocalSound(p.x, p.y + 1.0, p.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.55f, 1.45f, false);
        }

        // Crisp outward spiral burst mimicking vanilla totem particles without blocking crosshair
        if (t <= 6) {
            double radius = 0.45 + t * 0.15;
            int count = (t <= 2) ? 14 : 8;
            for (int i = 0; i < count; i++) {
                double ang = (i * 2.0 * Math.PI / count) + t * 0.42 + rng.nextDouble() * 0.25;
                double spreadY = 0.65 + rng.nextDouble() * 1.15;
                double px = p.x + Math.cos(ang) * radius;
                double py = p.y + spreadY;
                double pz = p.z + Math.sin(ang) * radius;
                double vx = Math.cos(ang) * 0.14;
                double vy = 0.06 + rng.nextDouble() * 0.12;
                double vz = Math.sin(ang) * 0.14;
                level.addParticle((i % 2 == 0) ? primary : secondary, px, py, pz, vx, vy, vz);
                if (i % 3 == 0) {
                    level.addParticle(accent, px, py, pz, vx * 0.8, vy * 0.9, vz * 0.8);
                }
            }
        } else if (t <= 12) {
            // Soft lingering elemental sparkles drifting down
            for (int i = 0; i < 4; i++) {
                double ang = rng.nextDouble() * Math.PI * 2.0;
                double r = 0.7 + rng.nextDouble() * 0.85;
                level.addParticle(i % 2 == 0 ? secondary : accent,
                        p.x + Math.cos(ang) * r,
                        p.y + 0.5 + rng.nextDouble() * 1.3,
                        p.z + Math.sin(ang) * r,
                        0.0, -0.02, 0.0);
            }
        }
    }

    private static void stepCrimson(ClientLevel level, ActiveEffect eff) {
        Vec3 p = eff.pos;
        int t = eff.tick;
        var rng = level.random;

        // Diagonal X-Slash Execution (no generic ring)
        if (t == 0) {
            level.playLocalSound(p.x, p.y + 1.0, p.z, SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1.0f, 0.72f, false);
            level.playLocalSound(p.x, p.y + 1.0, p.z, SoundEvents.WITHER_BREAK_BLOCK, SoundSource.PLAYERS, 0.65f, 0.85f, false);
            level.addParticle(ParticleTypes.SWEEP_ATTACK, p.x, p.y + 1.2, p.z, 0.0, 0.0, 0.0);
        }
        // Slash 1 (\) across ticks 0..4
        if (t <= 4) {
            double frac = t / 4.0;
            for (int k = 0; k < 5; k++) {
                double u = -1.6 + (frac * 3.2) + (k - 2) * 0.12;
                double y = p.y + 2.6 - ((u + 1.6) / 3.2) * 2.2;
                level.addParticle(CRIMSON_BRIGHT, p.x + u, y, p.z + u * 0.35, 0.0, 0.01, 0.0);
                level.addParticle(CRIMSON_DEEP, p.x + u, y - 0.1, p.z + u * 0.35, 0.0, -0.02, 0.0);
                if (k == 2) level.addParticle(ParticleTypes.CRIT, p.x + u, y, p.z + u * 0.35, 0.0, 0.05, 0.0);
            }
        }
        // Slash 2 (/) across ticks 4..8
        if (t == 4) {
            level.playLocalSound(p.x, p.y + 1.2, p.z, SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1.0f, 0.95f, false);
            level.addParticle(ParticleTypes.SWEEP_ATTACK, p.x, p.y + 1.4, p.z, 0.0, 0.0, 0.0);
        }
        if (t >= 4 && t <= 8) {
            double frac = (t - 4) / 4.0;
            for (int k = 0; k < 5; k++) {
                double u = -1.6 + (frac * 3.2) + (k - 2) * 0.12;
                double y = p.y + 0.4 + ((u + 1.6) / 3.2) * 2.2;
                level.addParticle(CRIMSON_BRIGHT, p.x + u, y, p.z - u * 0.35, 0.0, 0.01, 0.0);
                level.addParticle(CRIMSON_DEEP, p.x + u, y - 0.1, p.z - u * 0.35, 0.0, -0.02, 0.0);
                if (k == 2) level.addParticle(ParticleTypes.FLAME, p.x + u, y, p.z - u * 0.35, 0.0, 0.04, 0.0);
            }
        }
        // Cross intersection snap + dripping crimson embers (ticks 9..22)
        if (t == 9) {
            level.playLocalSound(p.x, p.y + 1.3, p.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 0.55f, 1.15f, false);
            for (int i = 0; i < 32; i++) {
                double vx = (rng.nextDouble() - 0.5) * 0.65;
                double vy = 0.08 + rng.nextDouble() * 0.45;
                double vz = (rng.nextDouble() - 0.5) * 0.65;
                level.addParticle(ParticleTypes.LAVA, p.x, p.y + 1.4, p.z, vx, vy, vz);
            }
        }
        if (t >= 9 && t <= 22) {
            for (int i = 0; i < 6; i++) {
                double u = (rng.nextDouble() - 0.5) * 2.6;
                double y = p.y + 0.5 + rng.nextDouble() * 1.9;
                level.addParticle(CRIMSON_DEEP, p.x + u, y, p.z + (rng.nextDouble() - 0.5) * 0.8, 0.0, -0.06, 0.0);
            }
        }
    }

    private static void stepLightning(ClientLevel level, ActiveEffect eff) {
        Vec3 p = eff.pos;
        int t = eff.tick;
        var rng = level.random;

        // Instant Sky Bolt + 5 Zig-Zag Ground Lightning Cracks (no circular ring)
        if (t == 0) {
            level.playLocalSound(p.x, p.y, p.z, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.WEATHER, 0.7f, 1.05f, false);
            level.playLocalSound(p.x, p.y, p.z, SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.WEATHER, 0.85f, 1.15f, false);
            LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level, EntitySpawnReason.COMMAND);
            if (bolt != null) {
                int id = nextClientEntityId--;
                bolt.setId(id);
                bolt.setPos(p.x, p.y, p.z);
                bolt.setVisualOnly(true);
                level.addEntity(bolt);
                eff.clientBoltId = id;
            }
            for (int y = 0; y < 18; y++) {
                double jx = (rng.nextDouble() - 0.5) * 0.35;
                double jz = (rng.nextDouble() - 0.5) * 0.35;
                level.addParticle(ParticleTypes.END_ROD, p.x + jx, p.y + 0.2 + y * 0.65, p.z + jz, 0.0, 0.02, 0.0);
                level.addParticle(LIGHTNING_WHITE, p.x + jx, p.y + 0.2 + y * 0.65, p.z + jz, 0.0, 0.0, 0.0);
            }
        }

        // 5 jagged branching ground cracks racing outward (ticks 1..14)
        if (t >= 1 && t <= 14) {
            double dist = t * 0.32;
            for (int branch = 0; branch < 5; branch++) {
                double baseAng = (Math.PI * 2.0 * branch) / 5.0;
                double zig = ((t % 2 == 0) ? 0.24 : -0.24);
                double ang = baseAng + zig * (0.4 + 0.6 * (t / 14.0));
                double cx = p.x + Math.cos(ang) * dist;
                double cz = p.z + Math.sin(ang) * dist;
                level.addParticle(LIGHTNING_CYAN, cx, p.y + 0.08, cz, 0.0, 0.02, 0.0);
                level.addParticle(LIGHTNING_WHITE, cx, p.y + 0.14, cz, 0.0, 0.01, 0.0);
                if (t % 2 == 0) {
                    level.addParticle(ParticleTypes.ELECTRIC_SPARK, cx, p.y + 0.15, cz,
                            (rng.nextDouble() - 0.5) * 0.15, 0.22 + rng.nextDouble() * 0.25, (rng.nextDouble() - 0.5) * 0.15);
                }
            }
        }

        // Sharp crackle aftershocks at the crack tips
        if (t == 6 || t == 12 || t == 18) {
            double ang = rng.nextDouble() * Math.PI * 2.0;
            double ox = Math.cos(ang) * 2.2;
            double oz = Math.sin(ang) * 2.2;
            level.playLocalSound(p.x + ox, p.y, p.z + oz, SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.PLAYERS, 0.32f, 1.4f, false);
            for (int y = 0; y < 7; y++) {
                level.addParticle(ParticleTypes.ELECTRIC_SPARK,
                        p.x + ox + (rng.nextDouble() - 0.5) * 0.25, p.y + 0.2 + y * 0.45,
                        p.z + oz + (rng.nextDouble() - 0.5) * 0.25, 0.0, 0.12, 0.0);
            }
        }
    }

    private static void stepGold(ClientLevel level, ActiveEffect eff) {
        Vec3 p = eff.pos;
        int t = eff.tick;
        var rng = level.random;

        // Parabolic Victory Fountain & Falling Golden Coin Rain (no ground ring)
        if (t == 0) {
            level.playLocalSound(p.x, p.y, p.z, SoundEvents.TOTEM_USE, SoundSource.PLAYERS, 0.55f, 1.2f, false);
            level.playLocalSound(p.x, p.y, p.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0f, 1.25f, false);
        }
        if (t == 5 || t == 10 || t == 15 || t == 20) {
            level.playLocalSound(p.x, p.y + 1.5, p.z, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.6f, 1.05f + t * 0.025f, false);
        }

        // High arcing fountain geyser (ticks 0..18)
        if (t <= 18) {
            for (int i = 0; i < 8; i++) {
                double ang = rng.nextDouble() * Math.PI * 2.0;
                double spd = 0.10 + rng.nextDouble() * 0.24;
                double vy = 0.48 + rng.nextDouble() * 0.30;
                level.addParticle(ParticleTypes.TOTEM_OF_UNDYING, p.x, p.y + 0.6, p.z,
                        Math.cos(ang) * spd, vy, Math.sin(ang) * spd);
                if (i % 2 == 0) {
                    level.addParticle((i % 4 == 0) ? GOLD_BRIGHT : GOLD_RICH,
                            p.x + Math.cos(ang) * (0.2 + t * 0.08),
                            p.y + 1.0 + Math.sin((t / 18.0) * Math.PI) * 2.4,
                            p.z + Math.sin(ang) * (0.2 + t * 0.08), 0.0, -0.02, 0.0);
                }
            }
        }

        // Shimmering rain of golden sparks drifting down (ticks 8..30)
        if (t >= 8 && t <= 30) {
            for (int i = 0; i < 9; i++) {
                double ang = rng.nextDouble() * Math.PI * 2.0;
                double r = 0.4 + rng.nextDouble() * 2.5;
                double y = p.y + 3.4 - ((t - 8) / 22.0) * 2.2 + rng.nextDouble() * 0.8;
                level.addParticle((i % 3 == 0) ? ParticleTypes.WAX_ON : ParticleTypes.END_ROD,
                        p.x + Math.cos(ang) * r, y, p.z + Math.sin(ang) * r, 0.0, -0.09, 0.0);
                if (i % 2 == 0) {
                    level.addParticle(GOLD_BRIGHT, p.x + Math.cos(ang) * r, y, p.z + Math.sin(ang) * r, 0.0, -0.05, 0.0);
                }
            }
        }
    }

    private static void stepVoid(ClientLevel level, ActiveEffect eff) {
        Vec3 p = eff.pos;
        int t = eff.tick;
        var rng = level.random;
        double coreY = p.y + 1.5;

        // Phase 1: True Black-Hole Gravity Implosion + Tilted Accretion Disk (ticks 0..14)
        if (t == 0) {
            level.playLocalSound(p.x, coreY, p.z, SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.85f, 0.58f, false);
        }
        if (t <= 14) {
            double r = 3.8 - t * 0.24;
            for (int i = 0; i < 20; i++) {
                double theta = rng.nextDouble() * Math.PI * 2.0;
                double phi = Math.acos(2.0 * rng.nextDouble() - 1.0);
                double ox = Math.sin(phi) * Math.cos(theta) * r;
                double oy = Math.cos(phi) * r * 0.75;
                double oz = Math.sin(phi) * Math.sin(theta) * r;
                level.addParticle(ParticleTypes.REVERSE_PORTAL, p.x + ox, coreY + oy, p.z + oz,
                        -ox * 0.22, -oy * 0.22, -oz * 0.22);
            }
            // Fast tilted orbital accretion disk shrinking inward
            double diskR = Math.max(0.35, 2.2 - t * 0.12);
            for (int i = 0; i < 14; i++) {
                double ang = t * 0.55 + (Math.PI * 2.0 * i) / 14.0;
                double dx = Math.cos(ang) * diskR;
                double dz = Math.sin(ang) * diskR;
                double dy = dx * 0.35; // tilted plane
                level.addParticle((i % 2 == 0) ? VOID_DEEP : VOID_BRIGHT, p.x + dx, coreY + dy, p.z + dz, 0.0, 0.0, 0.0);
            }
            level.addParticle(ParticleTypes.SMOKE, p.x, coreY, p.z, 0.0, 0.0, 0.0);
            return;
        }

        // Phase 2: Quasar Polar Jets Shooting Vertically (tick 15..30, no ground ring)
        if (t == 15) {
            level.playLocalSound(p.x, coreY, p.z, SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 0.65f, 1.3f, false);
            level.addParticle(ParticleTypes.SONIC_BOOM, p.x, coreY, p.z, 0.0, 0.0, 0.0);
        }
        if (t >= 15 && t <= 29) {
            int dt = t - 15;
            double jetLen = 0.5 + dt * 0.42;
            for (int k = 0; k < 4; k++) {
                double j = jetLen - k * 0.35;
                if (j > 0) {
                    level.addParticle(VOID_BRIGHT, p.x, coreY + j, p.z, 0.0, 0.12, 0.0);
                    level.addParticle(ParticleTypes.WITCH, p.x, coreY + j, p.z, 0.0, 0.16, 0.0);
                    if (coreY - j > p.y) {
                        level.addParticle(VOID_DEEP, p.x, coreY - j, p.z, 0.0, -0.06, 0.0);
                    }
                }
            }
            // Lingering dark portal wisps at center
            for (int i = 0; i < 6; i++) {
                level.addParticle(ParticleTypes.PORTAL,
                        p.x + (rng.nextDouble() - 0.5) * 0.8,
                        coreY + (rng.nextDouble() - 0.5) * 0.8,
                        p.z + (rng.nextDouble() - 0.5) * 0.8, 0.0, 0.05, 0.0);
            }
        }
    }

    private static void stepFrostbite(ClientLevel level, ActiveEffect eff) {
        Vec3 p = eff.pos;
        int t = eff.tick;
        var rng = level.random;

        // 6 Angled Erupting Ice-Spike Pillars -> Simultaneous Cryo Shatter (no ground ring)
        if (t == 0) {
            level.playLocalSound(p.x, p.y, p.z, SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 0.8f, 0.7f, false);
            level.playLocalSound(p.x, p.y, p.z, SoundEvents.AMETHYST_CLUSTER_BREAK, SoundSource.PLAYERS, 0.9f, 1.25f, false);
        }

        // Grow 6 sharp outward-tilted crystalline ice spikes (ticks 0..13)
        if (t <= 13) {
            double h = 0.2 + t * 0.24;
            for (int spike = 0; spike < 6; spike++) {
                double ang = (Math.PI * 2.0 * spike) / 6.0;
                double baseR = 1.15;
                double tiltR = baseR + h * 0.28; // angled outward like jagged ice crystals
                double sx = p.x + Math.cos(ang) * tiltR;
                double sz = p.z + Math.sin(ang) * tiltR;
                level.addParticle(FROST_ICE, sx, p.y + h, sz, 0.0, 0.02, 0.0);
                level.addParticle(FROST_WHITE, sx, p.y + h + 0.12, sz, 0.0, 0.02, 0.0);
                if (t % 2 == 0) {
                    level.addParticle(ParticleTypes.SNOWFLAKE, sx, p.y + h, sz, 0.0, 0.03, 0.0);
                }
            }
        }

        // Simultaneous shatter of all 6 spikes at tick 14
        if (t == 14) {
            level.playLocalSound(p.x, p.y + 1.8, p.z, SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 0.95f, 1.35f, false);
            level.playLocalSound(p.x, p.y + 1.8, p.z, SoundEvents.PLAYER_HURT_FREEZE, SoundSource.PLAYERS, 0.7f, 1.1f, false);
            for (int spike = 0; spike < 6; spike++) {
                double ang = (Math.PI * 2.0 * spike) / 6.0;
                double sx = p.x + Math.cos(ang) * 1.6;
                double sz = p.z + Math.sin(ang) * 1.6;
                for (int k = 0; k < 10; k++) {
                    double vx = Math.cos(ang) * (0.15 + rng.nextDouble() * 0.35) + (rng.nextDouble() - 0.5) * 0.2;
                    double vy = 0.08 + rng.nextDouble() * 0.32;
                    double vz = Math.sin(ang) * (0.15 + rng.nextDouble() * 0.35) + (rng.nextDouble() - 0.5) * 0.2;
                    level.addParticle((k % 2 == 0) ? ParticleTypes.SNOWFLAKE : ParticleTypes.END_ROD,
                            sx, p.y + 0.5 + k * 0.24, sz, vx, vy, vz);
                }
            }
        }

        // Calm frost mist drifting down (ticks 15..28)
        if (t >= 15 && t <= 28) {
            for (int i = 0; i < 7; i++) {
                double ox = (rng.nextDouble() - 0.5) * 4.0;
                double oz = (rng.nextDouble() - 0.5) * 4.0;
                level.addParticle(ParticleTypes.SNOWFLAKE, p.x + ox, p.y + 2.6 + rng.nextDouble() * 1.0, p.z + oz, 0.0, -0.07, 0.0);
            }
        }
    }

    private static void stepSakura(ClientLevel level, ActiveEffect eff) {
        Vec3 p = eff.pos;
        int t = eff.tick;
        var rng = level.random;

        // Overhead Blooming Blossom Canopy + Sideways Spring Breeze (serene, no ground ring)
        if (t == 0) {
            level.playLocalSound(p.x, p.y + 1.5, p.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0f, 1.35f, false);
        }
        if (t == 10 || t == 20) {
            level.playLocalSound(p.x, p.y + 2.5, p.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.6f, 1.48f + t * 0.008f, false);
        }

        // Soft blooming overhead canopy cloud (ticks 0..12)
        if (t <= 12) {
            double canopyR = 0.5 + t * 0.22;
            for (int i = 0; i < 16; i++) {
                double ang = rng.nextDouble() * Math.PI * 2.0;
                double r = rng.nextDouble() * canopyR;
                double cy = p.y + 3.0 + (rng.nextDouble() - 0.5) * 0.7;
                level.addParticle((i % 2 == 0) ? SAKURA_PINK : SAKURA_SOFT,
                        p.x + Math.cos(ang) * r, cy, p.z + Math.sin(ang) * r, 0.02, 0.01, 0.01);
            }
        }

        // Drifting sideways petal breeze (ticks 4..34)
        if (t >= 4 && t <= 34) {
            for (int i = 0; i < 8; i++) {
                double ox = -1.6 + rng.nextDouble() * 3.2;
                double oz = (rng.nextDouble() - 0.5) * 3.2;
                double oy = p.y + 1.8 + rng.nextDouble() * 2.2;
                level.addParticle(ParticleTypes.CHERRY_LEAVES, p.x + ox, oy, p.z + oz, 0.11, -0.04, 0.03);
                if (i % 3 == 0) {
                    level.addParticle(SAKURA_SOFT, p.x + ox + 0.5, oy - 0.3, p.z + oz, 0.08, -0.03, 0.02);
                }
            }
        }
    }

    private static void stepPulse(ClientLevel level, ActiveEffect eff) {
        int t = eff.tick;
        double cx = eff.pos.x;
        double cy = eff.pos.y + 0.9;
        double cz = eff.pos.z;

        if (t == 0) {
            level.playLocalSound(cx, cy, cz, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0f, 1.35f, false);
            level.playLocalSound(cx, cy, cz, SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.55f, 1.55f, false);
        } else if (t == 5) {
            level.playLocalSound(cx, cy, cz, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 0.85f, 1.45f, false);
        }

        // Expanding blurple & white shockwave rings
        if (t <= 16) {
            double radius = 0.4 + t * 0.22;
            int pts = 22;
            DustParticleOptions blurple = new DustParticleOptions(0x5865F2, 1.35f);
            DustParticleOptions glow = new DustParticleOptions(0xA5B4FC, 1.0f);
            for (int i = 0; i < pts; i++) {
                double ang = (Math.PI * 2.0 * i) / pts + t * 0.15;
                double px = cx + Math.cos(ang) * radius;
                double pz = cz + Math.sin(ang) * radius;
                level.addParticle((i % 2 == 0) ? blurple : glow, px, cy - 0.35 + t * 0.04, pz, 0.0, 0.03, 0.0);
            }
        }
        // Rising spiral electric sparks
        if (t < 20) {
            double ang = t * 0.65;
            double r = Math.max(0.2, 1.2 - t * 0.05);
            for (int arm = 0; arm < 2; arm++) {
                double a = ang + arm * Math.PI;
                level.addParticle(ParticleTypes.END_ROD, cx + Math.cos(a) * r, cy - 0.5 + t * 0.14, cz + Math.sin(a) * r, 0.0, 0.04, 0.0);
            }
        }
        if (t == 0 || t == 5) {
            for (int i = 0; i < 12; i++) {
                double vx = (Math.random() - 0.5) * 0.35;
                double vy = 0.12 + Math.random() * 0.25;
                double vz = (Math.random() - 0.5) * 0.35;
                level.addParticle(ParticleTypes.ELECTRIC_SPARK, cx, cy, cz, vx, vy, vz);
            }
        }
    }

    private static void stepSupernova(ClientLevel level, ActiveEffect eff) {
        Vec3 p = eff.pos;
        int t = eff.tick;
        var rng = level.random;
        double coreY = p.y + 1.8;

        // Phase 1: Solar collapse into star core (ticks 0..9)
        if (t == 0) {
            level.playLocalSound(p.x, coreY, p.z, SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.85f, 1.35f, false);
        }
        if (t <= 9) {
            double r = 3.2 - t * 0.28;
            for (int i = 0; i < 16; i++) {
                double theta = rng.nextDouble() * Math.PI * 2.0;
                double phi = Math.acos(2.0 * rng.nextDouble() - 1.0);
                double ox = Math.sin(phi) * Math.cos(theta) * r;
                double oy = Math.cos(phi) * r * 0.7;
                double oz = Math.sin(phi) * Math.sin(theta) * r;
                level.addParticle((i % 2 == 0) ? ParticleTypes.FLAME : ParticleTypes.SOUL_FIRE_FLAME,
                        p.x + ox, coreY + oy, p.z + oz, -ox * 0.18, -oy * 0.18, -oz * 0.18);
            }
            level.addParticle(ParticleTypes.END_ROD, p.x, coreY, p.z, 0.0, 0.02, 0.0);
            level.addParticle(SOLAR_GOLD, p.x, coreY, p.z, 0.0, 0.02, 0.0);
            return;
        }

        // Phase 2: Supernova ignition (tick 10)
        if (t == 10) {
            level.playLocalSound(p.x, coreY, p.z, SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 0.75f, 0.9f, false);
            level.playLocalSound(p.x, coreY, p.z, SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, SoundSource.PLAYERS, 0.9f, 0.8f, false);
            level.addParticle(ParticleTypes.SONIC_BOOM, p.x, coreY, p.z, 0.0, 0.0, 0.0);
            level.addParticle(ParticleTypes.EXPLOSION_EMITTER, p.x, coreY, p.z, 0.0, 0.0, 0.0);
            for (int i = 0; i < 64; i++) {
                double theta = rng.nextDouble() * Math.PI * 2.0;
                double phi = Math.acos(2.0 * rng.nextDouble() - 1.0);
                double spd = 0.28 + rng.nextDouble() * 0.62;
                double vx = Math.sin(phi) * Math.cos(theta) * spd;
                double vy = Math.cos(phi) * spd;
                double vz = Math.sin(phi) * Math.sin(theta) * spd;
                level.addParticle((i % 3 == 0) ? ParticleTypes.SOUL_FIRE_FLAME : ((i % 3 == 1) ? ParticleTypes.FLAME : ParticleTypes.END_ROD),
                        p.x, coreY, p.z, vx, vy, vz);
                if (i % 4 == 0) {
                    level.addParticle(ParticleTypes.LAVA, p.x, coreY, p.z, vx * 0.9, vy * 0.9, vz * 0.9);
                }
            }
        }

        // Phase 3: Tilted twin-ring cosmic flare (ticks 11..30)
        if (t >= 11 && t <= 30) {
            int dt = t - 11;
            double r = 0.8 + dt * 0.26;
            int pts = 24;
            for (int i = 0; i < pts; i++) {
                double ang = (Math.PI * 2.0 * i) / pts + dt * 0.14;
                // Horizontal solar ring
                level.addParticle((i % 2 == 0) ? SOLAR_ORANGE : SOLAR_GOLD,
                        p.x + Math.cos(ang) * r, p.y + 0.2, p.z + Math.sin(ang) * r, 0.0, 0.03, 0.0);
                // Tilted plasma ring around core
                double tx = Math.cos(ang) * r * 0.85;
                double ty = Math.sin(ang) * r * 0.45;
                double tz = Math.sin(ang) * r * 0.72;
                if (i % 2 == 0) {
                    level.addParticle(LIGHTNING_CYAN, p.x + tx, coreY + ty, p.z + tz, 0.0, 0.02, 0.0);
                }
            }
        }
    }

    private static void stepDevNova(ClientLevel level, ActiveEffect eff) {
        Vec3 p = eff.pos;
        int t = eff.tick;
        var rng = level.random;
        double coreY = p.y + 1.8;

        // Phase 1: Crimson & obsidian collapse into core (ticks 0..9)
        if (t == 0) {
            level.playLocalSound(p.x, coreY, p.z, SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.85f, 0.95f, false);
        }
        if (t <= 9) {
            double r = 3.2 - t * 0.28;
            for (int i = 0; i < 16; i++) {
                double theta = rng.nextDouble() * Math.PI * 2.0;
                double phi = Math.acos(2.0 * rng.nextDouble() - 1.0);
                double ox = Math.sin(phi) * Math.cos(theta) * r;
                double oy = Math.cos(phi) * r * 0.7;
                double oz = Math.sin(phi) * Math.sin(theta) * r;
                level.addParticle((i % 2 == 0) ? DEV_RED : DEV_OBSIDIAN,
                        p.x + ox, coreY + oy, p.z + oz, -ox * 0.16, -oy * 0.16, -oz * 0.16);
                if (i % 3 == 0) {
                    level.addParticle(ParticleTypes.SMOKE,
                            p.x + ox, coreY + oy, p.z + oz, -ox * 0.18, -oy * 0.18, -oz * 0.18);
                }
            }
            level.addParticle(DEV_WHITE, p.x, coreY, p.z, 0.0, 0.02, 0.0);
            level.addParticle(DEV_RED, p.x, coreY, p.z, 0.0, 0.02, 0.0);
            return;
        }

        // Phase 2: Crimson-black supernova detonation (tick 10)
        if (t == 10) {
            level.playLocalSound(p.x, coreY, p.z, SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 0.75f, 0.85f, false);
            level.playLocalSound(p.x, coreY, p.z, SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, SoundSource.PLAYERS, 0.9f, 0.75f, false);
            level.addParticle(ParticleTypes.SONIC_BOOM, p.x, coreY, p.z, 0.0, 0.0, 0.0);
            level.addParticle(ParticleTypes.EXPLOSION_EMITTER, p.x, coreY, p.z, 0.0, 0.0, 0.0);
            for (int i = 0; i < 64; i++) {
                double theta = rng.nextDouble() * Math.PI * 2.0;
                double phi = Math.acos(2.0 * rng.nextDouble() - 1.0);
                double spd = 0.28 + rng.nextDouble() * 0.62;
                double vx = Math.sin(phi) * Math.cos(theta) * spd;
                double vy = Math.cos(phi) * spd;
                double vz = Math.sin(phi) * Math.sin(theta) * spd;
                level.addParticle((i % 3 == 0) ? DEV_RED : ((i % 3 == 1) ? DEV_OBSIDIAN : DEV_WHITE),
                        p.x + vx * 1.1, coreY + vy * 1.1, p.z + vz * 1.1, vx * 0.4, vy * 0.4, vz * 0.4);
                if (i % 3 == 0) {
                    level.addParticle(ParticleTypes.LAVA, p.x, coreY, p.z, vx * 0.9, vy * 0.9, vz * 0.9);
                } else if (i % 3 == 1) {
                    level.addParticle(ParticleTypes.LARGE_SMOKE, p.x, coreY, p.z, vx * 0.5, vy * 0.5, vz * 0.5);
                }
            }
        }

        // Phase 3: Tilted crimson/black/white twin-ring shockwave (ticks 11..30)
        if (t >= 11 && t <= 30) {
            int dt = t - 11;
            double r = 0.8 + dt * 0.26;
            int pts = 24;
            for (int i = 0; i < pts; i++) {
                double ang = (Math.PI * 2.0 * i) / pts + dt * 0.14;
                // Horizontal crimson & obsidian ring
                level.addParticle((i % 2 == 0) ? DEV_RED : DEV_OBSIDIAN,
                        p.x + Math.cos(ang) * r, p.y + 0.2, p.z + Math.sin(ang) * r, 0.0, 0.03, 0.0);
                // Tilted crimson & white ring around core
                double tx = Math.cos(ang) * r * 0.85;
                double ty = Math.sin(ang) * r * 0.45;
                double tz = Math.sin(ang) * r * 0.72;
                if (i % 2 == 0) {
                    level.addParticle((i % 4 == 0) ? DEV_RED : DEV_WHITE, p.x + tx, coreY + ty, p.z + tz, 0.0, 0.02, 0.0);
                }
            }
        }
    }

    private static final class ActiveEffect {
        final String type;
        final Vec3 pos;
        final int maxTicks;
        int tick = 0;
        int clientBoltId = 0;

        ActiveEffect(String type, Vec3 pos, int maxTicks) {
            this.type = type;
            this.pos = pos;
            this.maxTicks = maxTicks;
        }
    }
}
