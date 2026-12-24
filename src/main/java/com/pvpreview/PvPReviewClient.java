package com.pvpreview;

import com.mojang.blaze3d.platform.InputConstants;
import com.pvpreview.clip.ClipRecorderService;
import com.pvpreview.coach.GeminiCoachService;
import com.pvpreview.config.ModConfig;
import com.pvpreview.cosmetics.TempoCosmeticsManager;
import com.pvpreview.discord.DiscordRpcService;
import com.pvpreview.storage.FightStorage;
import com.pvpreview.tracker.CombatTracker;
import com.pvpreview.ui.PvPReviewScreen;
import com.pvpreview.update.UpdateChecker;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionResult;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;

/**
 * Main Fabric client entrypoint for PvP Review.
 * Default keybind: ';' (Semicolon) to open the PvP Review & Gemini Coach screen.
 */
public class PvPReviewClient implements ClientModInitializer {
    public static final String MOD_ID = "pvpreview";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static ModConfig config;
    private static FightStorage storage;
    private static CombatTracker tracker;
    private static GeminiCoachService coachService;
    private static DiscordRpcService discordRpc;
    private static ClipRecorderService clipRecorder;

    private static KeyMapping openReviewKey;
    private static KeyMapping splitFightKey;
    private static KeyMapping saveClipKey;

    @Override
    public void onInitializeClient() {
        Path configDir = FabricLoader.getInstance().getConfigDir();
        config = ModConfig.load(configDir);
        storage = new FightStorage(configDir, config.maxSavedMatches);
        tracker = new CombatTracker(config, storage);
        coachService = new GeminiCoachService();
        String initialUser = GeminiCoachService.getCurrentMcUsername();
        if (!initialUser.isEmpty()) {
            coachService.checkWhitelistAsync(config, initialUser);
        }
        TempoCosmeticsManager.refreshAsync(config);
        UpdateChecker.checkAsync();
        clipRecorder = new ClipRecorderService(config, configDir);
        discordRpc = new DiscordRpcService(config, tracker, storage);
        discordRpc.start();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            if (discordRpc != null) discordRpc.shutdown();
        }, "pvpreview-discord-shutdown"));

        KeyMapping.Category category = KeyMapping.Category.register(
                Identifier.fromNamespaceAndPath(MOD_ID, "main"));

        openReviewKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.pvpreview.open_review",
                InputConstants.Type.KEYSYM,
                GLFW.GLFW_KEY_SEMICOLON,
                category
        ));

        splitFightKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.pvpreview.split_match",
                InputConstants.Type.KEYSYM,
                GLFW.GLFW_KEY_APOSTROPHE,
                category
        ));

        saveClipKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.pvpreview.save_clip",
                InputConstants.Type.KEYSYM,
                GLFW.GLFW_KEY_F8,
                category
        ));

        // 20Hz combat telemetry tick + keybind polling (zero network polling in singleplayer)
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            tracker.onClientTick(client);
            if (clipRecorder != null) {
                clipRecorder.onClientTick(client);
            }
            if (client.getCurrentServer() != null) {
                TempoCosmeticsManager.refreshIfStale(config);
            }
            TempoCosmeticsManager.syncProfileSummaryAsync(config);

            while (openReviewKey.consumeClick()) {
                if (client.screen instanceof PvPReviewScreen) {
                    client.setScreen(null);
                } else {
                    client.setScreen(new PvPReviewScreen(client.screen));
                }
            }

            while (splitFightKey.consumeClick()) {
                if (tracker.manualSplitFight(client)) {
                    if (client.player != null) {
                        client.player.displayClientMessage(
                                Component.literal("§8[§bPvP Tempo§8] §aCurrent match saved & split."), false);
                    }
                }
            }

            while (saveClipKey.consumeClick()) {
                if (clipRecorder != null) {
                    clipRecorder.saveLast30sClip(client);
                }
            }
        });

        // Passive item use observation (potions, wind charges, gapples, pearls, xp bottles, bows)
        UseItemCallback.EVENT.register((player, world, hand) -> {
            if (world.isClientSide() && player == Minecraft.getInstance().player) {
                tracker.onItemUse(Minecraft.getInstance(), player.getItemInHand(hand));
            }
            return InteractionResult.PASS;
        });

        // Passive block/entity placement observation (crystals, anchors, rails, TNT carts, cobwebs, obsidian)
        UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
            if (world.isClientSide() && player == Minecraft.getInstance().player
                    && hand == net.minecraft.world.InteractionHand.MAIN_HAND) {
                tracker.onBlockPlaceUse(Minecraft.getInstance(), player.getItemInHand(hand), hitResult.getBlockPos());
            }
            return InteractionResult.PASS;
        });

        // Passive server game message observation to detect real duel end (mcpvp.club, practice servers, etc.)
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (message != null && tracker != null) {
                tracker.onGameMessage(Minecraft.getInstance(), message.getString());
            }
        });

        // Client-side /tempo command to open the PvP Tempo Overview screen directly
        net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal("tempo")
                        .executes(ctx -> {
                            Minecraft mc = Minecraft.getInstance();
                            mc.execute(() -> mc.setScreen(new PvPReviewScreen(null)));
                            return 1;
                        })));

        LOGGER.info("PvP Review initialized! Press ';' in-game to open fight analytics & Gemini Coach.");
    }

    public static ModConfig getConfig() {
        return config;
    }

    public static FightStorage getStorage() {
        return storage;
    }

    public static CombatTracker getTracker() {
        return tracker;
    }

    public static GeminiCoachService getCoachService() {
        return coachService;
    }

    public static KeyMapping getOpenReviewKey() {
        return openReviewKey;
    }

    public static KeyMapping getSplitFightKey() {
        return splitFightKey;
    }

    public static KeyMapping getSaveClipKey() {
        return saveClipKey;
    }

    public static ClipRecorderService getClipRecorder() {
        return clipRecorder;
    }
}
