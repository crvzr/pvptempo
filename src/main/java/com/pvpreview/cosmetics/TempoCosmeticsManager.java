package com.pvpreview.cosmetics;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pvpreview.coach.GeminiCoachService;
import com.pvpreview.config.ModConfig;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Syncs Tempo Pro/Lifetime capes and Pro nametag badges across all Tempo users via /v1/cosmetics/directory.
 * 100% client-side visual cosmetics — zero packets sent to Minecraft servers.
 */
public final class TempoCosmeticsManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("pvpreview");
    private static final Gson GSON = new Gson();
    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "pvpreview-cosmetics");
        t.setDaemon(true);
        return t;
    });
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .build();

    public static final int ANIM_FRAME_COUNT = 40;
    public static final long ANIM_FRAME_MS = 50L;

    public static final String[] OWNER_CAPE_IDS = {
            "tempo_crown"
    };
    public static final String[] PRO_CAPE_IDS = {
            "tempo_eclipse", "tempo_obsidian", "tempo_minimal", "tempo_inferno", "tempo_cyber",
            "tempo_glacier", "tempo_void", "tempo_sakura"
    };
    public static final String[] EARLY_ACCESS_CAPE_IDS = {
            "tempo_founder", "tempo_nebula"
    };
    public static final String[] BOOSTER_CAPE_IDS = {
            "tempo_booster"
    };
    public static final String[] DISCORD_CAPE_IDS = {
            "tempo_discord"
    };
    public static final String[] CAPE_IDS = {
            "tempo_eclipse", "tempo_obsidian", "tempo_minimal", "tempo_discord", "tempo_inferno", "tempo_cyber",
            "tempo_glacier", "tempo_void", "tempo_sakura",
            "tempo_founder", "tempo_nebula", "tempo_booster", "none"
    };

    public static final String[] OWNER_KILL_EFFECT_IDS = {
            "tempo_dev_nova"
    };
    public static final String[] DISCORD_KILL_EFFECT_IDS = {
            "pulse"
    };
    public static final String[] PRO_KILL_EFFECT_IDS = {
            "crimson", "lightning", "gold", "void", "frostbite", "sakura"
    };
    public static final String[] LIMITED_KILL_EFFECT_IDS = {
            "supernova"
    };
    private static final Map<String, java.util.Set<String>> UNLOCKED_KILL_EFFECTS = new ConcurrentHashMap<>();
    private static final java.util.Set<String> DISCORD_MEMBERS = ConcurrentHashMap.newKeySet();
    private static volatile String activeGiveawayBanner = "";

    public static String getActiveGiveawayBanner() {
        return activeGiveawayBanner;
    }

    public static boolean isDiscordCape(String id) {
        return id != null && "tempo_discord".equalsIgnoreCase(id.trim());
    }

    public static boolean isDiscordKillEffect(String id) {
        return id != null && "pulse".equalsIgnoreCase(id.trim());
    }

    public static boolean hasDiscordAccess(String mcUser) {
        if (isOwner(mcUser)) return true;
        if (mcUser == null || mcUser.isBlank()) return false;
        return DISCORD_MEMBERS.contains(mcUser.trim().toLowerCase(Locale.ROOT));
    }

    public static boolean isOwnerKillEffect(String id) {
        return id != null && "tempo_dev_nova".equalsIgnoreCase(id.trim());
    }

    public static boolean isLimitedKillEffect(String id) {
        if (id == null) return false;
        String k = id.trim().toLowerCase(Locale.ROOT);
        for (String lid : LIMITED_KILL_EFFECT_IDS) {
            if (lid.equals(k)) return true;
        }
        return false;
    }

    public static boolean hasKillEffectAccess(ModConfig cfg, String fxId) {
        if (fxId == null || fxId.isBlank() || "none".equalsIgnoreCase(fxId.trim())) return true;
        String key = fxId.trim().toLowerCase(Locale.ROOT);
        String mcUser = GeminiCoachService.getCurrentMcUsername();
        if (isOwner(mcUser)) return true;
        if (isOwnerKillEffect(key)) return false;
        if (mcUser != null && !mcUser.isBlank()) {
            java.util.Set<String> granted = UNLOCKED_KILL_EFFECTS.get(mcUser.trim().toLowerCase(Locale.ROOT));
            if (granted != null && granted.contains(key)) return true;
        }
        if (isDiscordKillEffect(key)) return hasDiscordAccess(mcUser);
        if (isLimitedKillEffect(key)) return false;
        if (hasDripAccess(mcUser)) return true;
        return cfg != null && (com.pvpreview.PvPReviewClient.getCoachService().hasActivePro(cfg) || cfg.isTrialActive());
    }

    public static boolean isOwner(String mcUser) {
        return mcUser != null && "crvzr".equalsIgnoreCase(mcUser.trim());
    }

    public static boolean isOwnerCape(String id) {
        return "tempo_crown".equals(id);
    }

    public static boolean isDripCape(String id) {
        return "tempo_eclipse".equals(id);
    }

    public static boolean hasDripAccess(String mcUser) {
        if (isOwner(mcUser)) return true;
        if (mcUser == null || mcUser.isBlank()) return false;
        CosmeticEntry entry = DIRECTORY.get(mcUser.trim().toLowerCase(Locale.ROOT));
        return entry != null && entry.hasDrip();
    }

    public static boolean isEarlyAccessCape(String id) {
        return "tempo_founder".equals(id) || "tempo_nebula".equals(id);
    }

    public static boolean isBoosterCape(String id) {
        return "tempo_booster".equals(id);
    }

    public static boolean isAnimatedCape(String id) {
        return "tempo_crown".equals(id)
                || "tempo_eclipse".equals(id)
                || "tempo_founder".equals(id)
                || "tempo_nebula".equals(id)
                || "tempo_inferno".equals(id)
                || "tempo_cyber".equals(id)
                || "tempo_glacier".equals(id)
                || "tempo_void".equals(id)
                || "tempo_sakura".equals(id)
                || "tempo_booster".equals(id);
    }

    public record CosmeticEntry(String tier, String cape, boolean badge, boolean hasDrip, String customTag, int customTagColor) {}

    private static final Map<String, CosmeticEntry> DIRECTORY = new ConcurrentHashMap<>();
    private static final Map<String, ClientAsset.ResourceTexture> CAPE_TEXTURES = new ConcurrentHashMap<>();
    private static final Map<String, ClientAsset.ResourceTexture[]> ANIMATED_CAPE_TEXTURES = new ConcurrentHashMap<>();
    private static volatile long lastFetchMs = 0L;
    private static volatile boolean fetching = false;

    private TempoCosmeticsManager() {}

    public static String capeLabel(String id) {
        if (id == null) return "Obsidian";
        return switch (id) {
            case "tempo_crown" -> "[dev] Tempo";
            case "tempo_eclipse" -> "Eclipse";
            case "tempo_inferno" -> "Inferno";
            case "tempo_cyber" -> "Pulse";
            case "tempo_glacier" -> "Glacier";
            case "tempo_void" -> "Void";
            case "tempo_sakura" -> "Sakura";
            case "tempo_founder" -> "Founder";
            case "tempo_nebula" -> "Nebula";
            case "tempo_booster" -> "Booster";
            case "tempo_discord" -> "Discord";
            case "tempo_minimal" -> "Minimal";
            case "none" -> "Off";
            default -> "Obsidian";
        };
    }

    public static String capeSubtitle(String id) {
        if (id == null) return "Matte black · crimson slash";
        return switch (id) {
            case "tempo_crown" -> "Owner Exclusive · [DEV] crest, quartz & redstone";
            case "tempo_eclipse" -> "Animated · solar eclipse, corona & embers";
            case "tempo_inferno" -> "Animated · molten magma & rising embers";
            case "tempo_cyber" -> "Animated · sweeping cyan & crimson wave";
            case "tempo_glacier" -> "Animated · arctic sapphire & drifting frost";
            case "tempo_void" -> "Animated · pitch obsidian & amethyst rift";
            case "tempo_sakura" -> "Animated · midnight plum & drifting petals";
            case "tempo_founder" -> "Animated · pitch obsidian & flowing molten gold";
            case "tempo_nebula" -> "Animated · cosmic aurora ribbons & starlight";
            case "tempo_booster" -> "Animated · Nitro pink silk wave & glints";
            case "tempo_discord" -> "Free · Join Discord & run /claim-discord <ign>";
            case "tempo_minimal" -> "Pure white · obsidian T & crimson slash";
            case "none" -> "No Tempo cape equipped";
            default -> "Signature matte black · crimson slash";
        };
    }

    public static String capeTag(String id) {
        if (id == null) return "PRO";
        return switch (id) {
            case "tempo_crown" -> "OWNER";
            case "tempo_eclipse" -> "PRO · ANIM";
            case "tempo_founder", "tempo_nebula" -> "EARLY ACCESS";
            case "tempo_booster" -> "BOOSTER";
            case "tempo_discord" -> "DISCORD";
            case "tempo_inferno", "tempo_cyber", "tempo_glacier", "tempo_void", "tempo_sakura" -> "PRO · ANIM";
            case "none" -> "OFF";
            default -> "PRO";
        };
    }

    /**
     * Returns ARGB colors {bgTop, bgBot, border, tCol, slashCol, hemCol} for the in-game cape preview.
     */
    public static int[] capePreviewColors(String id) {
        if (id == null) id = "tempo_obsidian";
        return switch (id) {
            case "tempo_crown"   -> new int[]{0xFFF4F5FA, 0xFFD8DAE6, 0xFF8C90A0, 0xFF121218, 0xFFE5192B, 0xFFE5192B};
            case "tempo_eclipse" -> new int[]{0xFF07060D, 0xFF180912, 0xFFFBBF24, 0xFFFFFBE8, 0xFFE11D48, 0xFFD99836};
            case "tempo_founder" -> new int[]{0xFF08080C, 0xFF1A140B, 0xFFE8B948, 0xFFFFFAEE, 0xFFF2BC3A, 0xFFE8B948};
            case "tempo_nebula"  -> new int[]{0xFF090716, 0xFF1E1038, 0xFF7238C8, 0xFFFAF5FF, 0xFFC46EFF, 0xFF42F0DC};
            case "tempo_inferno" -> new int[]{0xFF120A0C, 0xFF521208, 0xFF9A2212, 0xFFFFF6E8, 0xFFFF5E1F, 0xFFFF8818};
            case "tempo_cyber"   -> new int[]{0xFF080A14, 0xFF10182C, 0xFF2288B8, 0xFFF4FAFF, 0xFF24E0FF, 0xFFFF2A4C};
            case "tempo_glacier" -> new int[]{0xFF081424, 0xFF102C4C, 0xFF38D4FF, 0xFFF5FCFF, 0xFF48D8FF, 0xFF78E8FF};
            case "tempo_void"    -> new int[]{0xFF080610, 0xFF180A26, 0xFFA855F7, 0xFFF8F4FF, 0xFFC084FC, 0xFFE879F9};
            case "tempo_sakura"  -> new int[]{0xFF140C18, 0xFF2A1426, 0xFFF472B6, 0xFFFFF6FA, 0xFFF472B6, 0xFFFFB6DA};
            case "tempo_booster" -> new int[]{0xFF14081A, 0xFF361040, 0xFFD95CE8, 0xFFFFFFFF, 0xFFFF73FA, 0xFFFF73FA};
            case "tempo_discord" -> new int[]{0xFF0B0C18, 0xFF1A1E3D, 0xFF5865F2, 0xFFFFFFFF, 0xFF5865F2, 0xFF818CF8};
            case "tempo_minimal" -> new int[]{0xFFF6F6F9, 0xFFDEDEE4, 0xFFB4B4C0, 0xFF0C0C10, 0xFFE5192B, 0xFF14141A};
            default              -> new int[]{0xFF0A0A0E, 0xFF16161E, 0xFF2C2C3A, 0xFFFFFFFF, 0xFFEB192D, 0xFFEB192D};
        };
    }

    public static String nextCape(String current) {
        for (int i = 0; i < CAPE_IDS.length; i++) {
            if (CAPE_IDS[i].equals(current)) {
                return CAPE_IDS[(i + 1) % CAPE_IDS.length];
            }
        }
        return CAPE_IDS[0];
    }

    public static void refreshIfStale(ModConfig cfg) {
        long now = System.currentTimeMillis();
        if (fetching || (now - lastFetchMs) < 1_800_000L) return;
        refreshAsync(cfg);
        syncProfileSummaryAsync(cfg);
    }

    private static volatile long lastProfileSyncMs = 0L;

    /**
     * Reports a single finished multiplayer match to the append-only server-side ledger
     * (/v1/profile/match) so deleting local match logs can never inflate leaderboard WR.
     */
    public static void reportFinishedMatchAsync(ModConfig cfg, com.pvpreview.model.FightRecord fight) {
        if (cfg == null || fight == null || fight.id == null || fight.id.isBlank()) return;
        if (fight.result != com.pvpreview.model.FightResult.WIN
                && fight.result != com.pvpreview.model.FightResult.LOSS
                && fight.result != com.pvpreview.model.FightResult.DRAW) {
            return;
        }
        if (fight.durationMs < 4000L) return;
        if (fight.opponentName == null || fight.opponentName.isBlank()
                || "Unknown".equalsIgnoreCase(fight.opponentName.trim())) {
            return;
        }
        String username = null;
        try {
            var mc = net.minecraft.client.Minecraft.getInstance();
            // Never count singleplayer mob/dummy tests toward multiplayer leaderboard stats
            if (mc == null || mc.getCurrentServer() == null || mc.getUser() == null) return;
            username = mc.getUser().getName();
        } catch (Throwable ignored) {
            return;
        }
        if (username == null || username.isBlank()) return;

        JsonObject payload = new JsonObject();
        payload.addProperty("matchId", fight.id);
        payload.addProperty("result", fight.result.name());
        payload.addProperty("mode", fight.mode != null ? fight.mode.getDisplayName() : "Duel");
        payload.addProperty("opponent", fight.opponentName);
        payload.addProperty("durationMs", fight.durationMs);

        var storage = com.pvpreview.PvPReviewClient.getStorage();
        if (storage != null) {
            var allMatches = storage.getAllMatches();
            if (allMatches != null && !allMatches.isEmpty()) {
                var overall = com.pvpreview.tactics.TierEstimator.estimateOverall(allMatches);
                if (overall != null && overall.label() != null) {
                    payload.addProperty("overallTier", overall.label());
                }
                java.util.Set<com.pvpreview.model.PvPMode> seenModes = java.util.EnumSet.noneOf(com.pvpreview.model.PvPMode.class);
                for (var f : allMatches) {
                    if (f.mode != null) seenModes.add(f.mode);
                }
                com.pvpreview.model.PvPMode bestMode = null;
                com.pvpreview.tactics.TierEstimator.TierResult bestTier = null;
                for (var mode : seenModes) {
                    var res = com.pvpreview.tactics.TierEstimator.estimateForMode(allMatches, mode);
                    if (res != null && !"—".equals(res.label()) && (bestTier == null || res.score() > bestTier.score())) {
                        bestTier = res;
                        bestMode = mode;
                    }
                }
                if (bestMode != null && bestTier != null) {
                    payload.addProperty("topMode", bestMode.getDisplayName());
                    payload.addProperty("topModeTier", bestTier.label());
                }
            }
        }

        final String mcName = username;
        final String baseUrl = resolveBaseUrl(cfg);
        CompletableFuture.runAsync(() -> {
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + "/v1/profile/match"))
                        .timeout(Duration.ofSeconds(6))
                        .header("Content-Type", "application/json")
                        .header("X-MC-Username", mcName)
                        .POST(HttpRequest.BodyPublishers.ofString(payload.toString(), StandardCharsets.UTF_8))
                        .build();
                HTTP.send(req, HttpResponse.BodyHandlers.discarding());
            } catch (Exception ignored) {
            }
        });
    }

    public static void syncProfileSummaryAsync(ModConfig cfg) {
        if (cfg == null) return;
        long now = System.currentTimeMillis();
        if ((now - lastProfileSyncMs) < 300_000L) return;
        var storage = com.pvpreview.PvPReviewClient.getStorage();
        if (storage == null) return;
        var allMatches = storage.getAllMatches();
        if (allMatches == null || allMatches.size() < 3) return;
        String username = null;
        try {
            var mc = net.minecraft.client.Minecraft.getInstance();
            if (mc != null && mc.getUser() != null) username = mc.getUser().getName();
        } catch (Throwable ignored) {}
        if (username == null || username.isBlank()) return;

        lastProfileSyncMs = now;
        var overall = com.pvpreview.tactics.TierEstimator.estimateOverall(allMatches);
        int wins = 0, decided = 0;
        java.util.Set<com.pvpreview.model.PvPMode> seenModes = java.util.EnumSet.noneOf(com.pvpreview.model.PvPMode.class);
        for (var f : allMatches) {
            if (f.result == com.pvpreview.model.FightResult.WIN) { wins++; decided++; }
            else if (f.result == com.pvpreview.model.FightResult.LOSS) { decided++; }
            if (f.mode != null) seenModes.add(f.mode);
        }
        com.pvpreview.model.PvPMode bestMode = null;
        com.pvpreview.tactics.TierEstimator.TierResult bestTier = null;
        for (var mode : seenModes) {
            var res = com.pvpreview.tactics.TierEstimator.estimateForMode(allMatches, mode);
            if (res != null && !"—".equals(res.label()) && (bestTier == null || res.score() > bestTier.score())) {
                bestTier = res;
                bestMode = mode;
            }
        }
        double wr = decided > 0 ? (wins * 100.0) / decided : 0.0;

        JsonObject payload = new JsonObject();
        payload.addProperty("overallTier", overall.label());
        if (bestMode != null && bestTier != null) {
            payload.addProperty("topMode", bestMode.getDisplayName());
            payload.addProperty("topModeTier", bestTier.label());
        }
        payload.addProperty("winRate", wr);
        payload.addProperty("matches", allMatches.size());

        final String mcName = username;
        final String baseUrl = resolveBaseUrl(cfg);
        CompletableFuture.runAsync(() -> {
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + "/v1/profile/sync"))
                        .timeout(Duration.ofSeconds(6))
                        .header("Content-Type", "application/json")
                        .header("X-MC-Username", mcName)
                        .POST(HttpRequest.BodyPublishers.ofString(payload.toString(), StandardCharsets.UTF_8))
                        .build();
                HTTP.send(req, HttpResponse.BodyHandlers.discarding());
            } catch (Exception ignored) {
            }
        });
    }

    public static CompletableFuture<Void> refreshAsync(ModConfig cfg) {
        if (cfg == null || fetching) return CompletableFuture.completedFuture(null);
        fetching = true;
        String baseUrl = resolveBaseUrl(cfg);
        return CompletableFuture.runAsync(() -> {
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + "/v1/cosmetics/directory"))
                        .timeout(Duration.ofSeconds(8))
                        .GET()
                        .build();
                HttpResponse<String> res = HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (res.statusCode() >= 200 && res.statusCode() < 300 && res.body() != null) {
                    JsonObject root = JsonParser.parseString(res.body()).getAsJsonObject();
                    if (root.has("users") && root.get("users").isJsonObject()) {
                        JsonObject users = root.getAsJsonObject("users");
                        Map<String, CosmeticEntry> fresh = new ConcurrentHashMap<>();
                        Map<String, java.util.Set<String>> freshFx = new ConcurrentHashMap<>();
                        java.util.Set<String> freshDiscord = ConcurrentHashMap.newKeySet();
                        for (Map.Entry<String, JsonElement> e : users.entrySet()) {
                            if (!e.getValue().isJsonObject()) continue;
                            JsonObject o = e.getValue().getAsJsonObject();
                            String uk = e.getKey().toLowerCase(Locale.ROOT);
                            String tier = o.has("tier") ? o.get("tier").getAsString() : "pro";
                            String cape = o.has("cape") ? o.get("cape").getAsString() : "tempo_obsidian";
                            boolean badge = !o.has("badge") || o.get("badge").getAsBoolean();
                            boolean hasDrip = o.has("drip") && o.get("drip").isJsonPrimitive() && o.get("drip").getAsBoolean();
                            String customTag = (o.has("customTag") && o.get("customTag").isJsonPrimitive())
                                    ? o.get("customTag").getAsString().trim() : "";
                            int customTagColor = 0xFBBF24;
                            if (o.has("customTagColor") && o.get("customTagColor").isJsonPrimitive()) {
                                String rawHex = o.get("customTagColor").getAsString().trim();
                                if (rawHex.startsWith("#")) rawHex = rawHex.substring(1);
                                try {
                                    if (rawHex.length() == 6) customTagColor = Integer.parseInt(rawHex, 16) & 0xFFFFFF;
                                } catch (NumberFormatException ignored) {}
                            }
                            fresh.put(uk, new CosmeticEntry(tier, cape, badge, hasDrip, customTag, customTagColor));
                            if (o.has("discordMember") && o.get("discordMember").isJsonPrimitive() && o.get("discordMember").getAsBoolean()) {
                                freshDiscord.add(uk);
                            }
                            if (o.has("killEffects") && o.get("killEffects").isJsonArray()) {
                                java.util.Set<String> set = ConcurrentHashMap.newKeySet();
                                for (JsonElement fxEl : o.getAsJsonArray("killEffects")) {
                                    if (fxEl != null && fxEl.isJsonPrimitive()) {
                                        String v = fxEl.getAsString().trim().toLowerCase(Locale.ROOT);
                                        if (!v.isEmpty()) set.add(v);
                                    }
                                }
                                if (!set.isEmpty()) freshFx.put(uk, set);
                            }
                        }
                        DIRECTORY.clear();
                        DIRECTORY.putAll(fresh);
                        UNLOCKED_KILL_EFFECTS.clear();
                        UNLOCKED_KILL_EFFECTS.putAll(freshFx);
                        DISCORD_MEMBERS.clear();
                        DISCORD_MEMBERS.addAll(freshDiscord);
                        lastFetchMs = System.currentTimeMillis();
                    }
                }
                // Also refresh active giveaways banner
                try {
                    HttpRequest gwReq = HttpRequest.newBuilder(URI.create(baseUrl + "/v1/giveaways/active"))
                            .timeout(Duration.ofSeconds(6))
                            .GET()
                            .build();
                    HttpResponse<String> gwRes = HTTP.send(gwReq, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                    if (gwRes.statusCode() >= 200 && gwRes.statusCode() < 300 && gwRes.body() != null) {
                        JsonObject gwRoot = JsonParser.parseString(gwRes.body()).getAsJsonObject();
                        if (gwRoot.has("giveaways") && gwRoot.get("giveaways").isJsonArray() && !gwRoot.getAsJsonArray("giveaways").isEmpty()) {
                            JsonObject first = gwRoot.getAsJsonArray("giveaways").get(0).getAsJsonObject();
                            String prize = first.has("prize") ? first.get("prize").getAsString() : "Giveaway";
                            int entries = first.has("entries") ? first.get("entries").getAsInt() : 0;
                            activeGiveawayBanner = "Giveaway Live: " + prize + " (" + entries + " entries) · Enter in Discord →";
                        } else {
                            activeGiveawayBanner = "";
                        }
                    }
                } catch (Exception ignored) {
                }
            } catch (Exception e) {
                LOGGER.debug("Cosmetics directory fetch skipped: {}", e.getMessage());
            } finally {
                fetching = false;
            }
        }, EXEC);
    }

    public static CompletableFuture<Boolean> selectAsync(ModConfig cfg, String cape, boolean badge) {
        if (cfg == null) return CompletableFuture.completedFuture(false);
        String mcUser = GeminiCoachService.getCurrentMcUsername();
        if (mcUser.isEmpty()) return CompletableFuture.completedFuture(false);

        String key = mcUser.toLowerCase(Locale.ROOT);
        CosmeticEntry prev = DIRECTORY.get(key);
        String tier = prev != null ? prev.tier() : "pro";
        boolean prevDrip = prev != null && prev.hasDrip();
        String prevTag = prev != null ? prev.customTag() : "";
        int prevTagCol = prev != null ? prev.customTagColor() : 0xFBBF24;
        DIRECTORY.put(key, new CosmeticEntry(tier, cape, badge, prevDrip, prevTag, prevTagCol));

        String baseUrl = resolveBaseUrl(cfg);
        String license = cfg.licenseKey != null ? cfg.licenseKey.trim() : "";

        return CompletableFuture.supplyAsync(() -> {
            try {
                JsonObject payload = new JsonObject();
                payload.addProperty("cape", cape);
                payload.addProperty("badge", badge);
                HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(baseUrl + "/v1/cosmetics/select"))
                        .timeout(Duration.ofSeconds(8))
                        .header("Content-Type", "application/json")
                        .header("X-MC-Username", mcUser);
                if (!license.isEmpty()) b.header("Authorization", "Bearer " + license);
                HttpResponse<String> res = HTTP.send(
                        b.POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(payload), StandardCharsets.UTF_8)).build(),
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                return res.statusCode() >= 200 && res.statusCode() < 300;
            } catch (Exception e) {
                LOGGER.debug("Cosmetics select failed: {}", e.getMessage());
                return false;
            }
        }, EXEC);
    }

    public static String getCustomTag(String mcUser) {
        if (mcUser == null || mcUser.isBlank()) return "";
        CosmeticEntry e = DIRECTORY.get(mcUser.trim().toLowerCase(Locale.ROOT));
        return (e != null && e.customTag() != null) ? e.customTag() : "";
    }

    public static String getCustomTagColorHex(String mcUser) {
        if (mcUser == null || mcUser.isBlank()) return "#FBBF24";
        CosmeticEntry e = DIRECTORY.get(mcUser.trim().toLowerCase(Locale.ROOT));
        int col = (e != null) ? (e.customTagColor() & 0xFFFFFF) : 0xFBBF24;
        return String.format(Locale.ROOT, "#%06X", col);
    }

    public static CompletableFuture<Boolean> selectTagAsync(ModConfig cfg, String customTag, String customTagColorHex) {
        if (cfg == null) return CompletableFuture.completedFuture(false);
        String mcUser = GeminiCoachService.getCurrentMcUsername();
        if (mcUser.isEmpty()) return CompletableFuture.completedFuture(false);

        String cleanTag = customTag == null ? "" : customTag.trim();
        String cleanHex = (customTagColorHex != null && customTagColorHex.matches("^#[0-9A-Fa-f]{6}$"))
                ? customTagColorHex.toUpperCase(Locale.ROOT)
                : "#FBBF24";
        int parsedCol = Integer.parseInt(cleanHex.substring(1), 16) & 0xFFFFFF;
        String cape = (cfg.selectedCape != null && !cfg.selectedCape.isBlank()) ? cfg.selectedCape : "tempo_obsidian";

        String key = mcUser.toLowerCase(Locale.ROOT);
        CosmeticEntry prev = DIRECTORY.get(key);
        String tier = prev != null ? prev.tier() : "pro";
        boolean prevDrip = prev != null && prev.hasDrip();
        DIRECTORY.put(key, new CosmeticEntry(tier, cape, true, prevDrip || isOwner(mcUser), cleanTag, parsedCol));

        String baseUrl = resolveBaseUrl(cfg);
        String license = cfg.licenseKey != null ? cfg.licenseKey.trim() : "";

        return CompletableFuture.supplyAsync(() -> {
            try {
                JsonObject payload = new JsonObject();
                payload.addProperty("cape", cape);
                payload.addProperty("badge", true);
                payload.addProperty("customTag", cleanTag);
                payload.addProperty("customTagColor", cleanHex);
                HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(baseUrl + "/v1/cosmetics/select"))
                        .timeout(Duration.ofSeconds(8))
                        .header("Content-Type", "application/json")
                        .header("X-MC-Username", mcUser);
                if (!license.isEmpty()) b.header("Authorization", "Bearer " + license);
                HttpResponse<String> res = HTTP.send(
                        b.POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(payload), StandardCharsets.UTF_8)).build(),
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                return res.statusCode() >= 200 && res.statusCode() < 300;
            } catch (Exception e) {
                LOGGER.debug("Custom tag save failed: {}", e.getMessage());
                return false;
            }
        }, EXEC);
    }

    public static Identifier getCapePreviewTextureId(String capeId) {
        if (capeId == null || capeId.isBlank() || "none".equals(capeId)) return null;
        if (isAnimatedCape(capeId)) {
            int idx = (int) ((System.currentTimeMillis() / ANIM_FRAME_MS) % ANIM_FRAME_COUNT);
            String suffix = idx < 10 ? "_f0" + idx : "_f" + idx;
            return Identifier.fromNamespaceAndPath("pvpreview", "textures/capes/" + capeId + suffix + ".png");
        }
        return Identifier.fromNamespaceAndPath("pvpreview", "textures/capes/" + capeId + ".png");
    }

    public static ClientAsset.ResourceTexture getCapeTexture(String playerName) {
        if (playerName == null || playerName.isBlank()) return null;
        String currentMc = GeminiCoachService.getCurrentMcUsername();
        String capeId;
        if (isOwner(playerName) && !isOwner(currentMc)) {
            // Everyone else with the mod ALWAYS sees crvzr wearing the [DEV] cape, regardless of local selection
            capeId = "tempo_crown";
        } else if (isOwner(playerName) && isOwner(currentMc)) {
            // Owner always sees their default Mojang cape on themselves while others see the Tempo cape
            return null;
        } else if (currentMc != null && !currentMc.isBlank() && playerName.trim().equalsIgnoreCase(currentMc)) {
            // Local player: respect local selection, defaulting to tempo_obsidian for everyone who installs the mod
            ModConfig cfg = com.pvpreview.PvPReviewClient.getConfig();
            String localSel = (cfg != null && cfg.selectedCape != null && !cfg.selectedCape.isBlank())
                    ? cfg.selectedCape
                    : "tempo_obsidian";
            if ("none".equals(localSel)) return null;
            CosmeticEntry entry = DIRECTORY.get(playerName.trim().toLowerCase(Locale.ROOT));
            capeId = (entry != null && entry.cape() != null && !"none".equals(entry.cape())) ? entry.cape() : localSel;
        } else {
            CosmeticEntry entry = DIRECTORY.get(playerName.trim().toLowerCase(Locale.ROOT));
            if (entry == null || entry.cape() == null || "none".equals(entry.cape())) return null;
            capeId = entry.cape();
        }
        if (isAnimatedCape(capeId)) {
            ClientAsset.ResourceTexture[] frames = ANIMATED_CAPE_TEXTURES.computeIfAbsent(capeId, id -> {
                ClientAsset.ResourceTexture[] arr = new ClientAsset.ResourceTexture[ANIM_FRAME_COUNT];
                for (int i = 0; i < ANIM_FRAME_COUNT; i++) {
                    String suffix = i < 10 ? "_f0" + i : "_f" + i;
                    arr[i] = new ClientAsset.ResourceTexture(
                            Identifier.fromNamespaceAndPath("pvpreview", "capes/" + id + suffix),
                            Identifier.fromNamespaceAndPath("pvpreview", "textures/capes/" + id + suffix + ".png"));
                }
                return arr;
            });
            int idx = (int) ((System.currentTimeMillis() / ANIM_FRAME_MS) % ANIM_FRAME_COUNT);
            return frames[idx];
        }
        return CAPE_TEXTURES.computeIfAbsent(capeId, id -> new ClientAsset.ResourceTexture(
                Identifier.fromNamespaceAndPath("pvpreview", "capes/" + id),
                Identifier.fromNamespaceAndPath("pvpreview", "textures/capes/" + id + ".png")));
    }

    public static boolean hasProBadge(String playerName) {
        if (playerName == null || playerName.isBlank()) return false;
        if (isOwner(playerName)) return true;
        CosmeticEntry entry = DIRECTORY.get(playerName.trim().toLowerCase(Locale.ROOT));
        return entry != null && entry.badge();
    }

    public static boolean isLifetimeBadge(String playerName) {
        if (playerName == null || playerName.isBlank()) return false;
        CosmeticEntry entry = DIRECTORY.get(playerName.trim().toLowerCase(Locale.ROOT));
        return entry != null && "lifetime".equals(entry.tier());
    }

    public static net.minecraft.network.chat.Component prependBadgeIfPro(String playerName, net.minecraft.network.chat.Component orig) {
        if (orig == null || playerName == null || playerName.isBlank()) return orig;
        CosmeticEntry entry = DIRECTORY.get(playerName.trim().toLowerCase(Locale.ROOT));
        if (entry != null && entry.hasDrip() && entry.customTag() != null && !entry.customTag().isEmpty()) {
            int tagCol = entry.customTagColor() & 0xFFFFFF;
            return net.minecraft.network.chat.Component.literal("[" + entry.customTag() + "] ")
                    .withStyle(s -> s.withColor(tagCol).withBold(false))
                    .append(orig);
        }
        if (!hasProBadge(playerName)) return orig;
        int col = isOwner(playerName) ? 0xE5192B : 0xFFFFFF;
        return net.minecraft.network.chat.Component.literal("T/ ")
                .withStyle(s -> s.withColor(col).withBold(false))
                .append(orig);
    }

    private static String resolveBaseUrl(ModConfig cfg) {
        String baseUrl = (cfg.coachServerUrl == null || cfg.coachServerUrl.isBlank())
                ? ModConfig.DEFAULT_COACH_SERVER_URL
                : cfg.coachServerUrl.trim();
        if (baseUrl.endsWith("/")) baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        return baseUrl;
    }
}
