package com.pvpreview.discord;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.pvpreview.config.ModConfig;
import com.pvpreview.model.FightRecord;
import com.pvpreview.model.FightResult;
import com.pvpreview.storage.FightStorage;
import com.pvpreview.tracker.CombatTracker;
import com.pvpreview.ui.PvPReviewScreen;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Pure-Java cross-platform Discord Rich Presence IPC client (Windows named pipes + Linux/macOS Unix sockets).
 * Runs on a low-overhead background thread; silently no-ops when Discord is closed or disabled in Settings.
 */
public final class DiscordRpcService {
    private static final Logger LOGGER = LoggerFactory.getLogger("pvpreview");
    private static final Gson GSON = new Gson();
    private static final String CLIENT_ID = "1581560045328666636";
    private static final long START_EPOCH_SEC = System.currentTimeMillis() / 1000L;

    private static final int OP_HANDSHAKE = 0;
    private static final int OP_FRAME = 1;
    private static final int OP_CLOSE = 2;

    private final ModConfig config;
    private final CombatTracker tracker;
    private final FightStorage storage;

    private volatile boolean started = false;
    private volatile boolean stopRequested = false;
    private volatile String lastSignature = "";
    private volatile long lastAttemptMs = 0L;
    private volatile long lastTickUpdateMs = 0L;

    private SocketChannel unixChannel;
    private RandomAccessFile winPipe;
    private boolean connected = false;

    public DiscordRpcService(ModConfig config, CombatTracker tracker, FightStorage storage) {
        this.config = config;
        this.tracker = tracker;
        this.storage = storage;
    }

    public void start() {
        if (started) return;
        started = true;
        Thread t = new Thread(this::runLoop, "pvpreview-discord-rpc");
        t.setDaemon(true);
        t.start();
    }

    public void shutdown() {
        stopRequested = true;
        closeConnection();
    }

    private void runLoop() {
        while (!stopRequested) {
            try {
                if (config == null || !config.discordRichPresence) {
                    if (connected) {
                        clearActivity();
                        closeConnection();
                    }
                    lastSignature = "";
                    Thread.sleep(2500L);
                    continue;
                }

                long now = System.currentTimeMillis();
                if (!connected) {
                    if (now - lastAttemptMs >= 15_000L) {
                        lastAttemptMs = now;
                        if (connect()) {
                            lastSignature = "";
                        }
                    }
                    if (!connected) {
                        Thread.sleep(2500L);
                        continue;
                    }
                }

                if (now - lastTickUpdateMs >= 4_000L) {
                    lastTickUpdateMs = now;
                    pushPresenceIfChanged();
                }

                Thread.sleep(1000L);
            } catch (InterruptedException ignored) {
                break;
            } catch (Throwable t) {
                LOGGER.debug("Discord RPC loop error: {}", t.getMessage());
                closeConnection();
            }
        }
    }

    private volatile long lastRefreshMs = 0L;

    private void pushPresenceIfChanged() {
        String[] statePair = computePresenceText();
        String details = statePair[0];
        String state = statePair[1];
        String sig = details + "|" + state;
        long now = System.currentTimeMillis();
        if (sig.equals(lastSignature) && (now - lastRefreshMs) < 15_000L) return;
        lastRefreshMs = now;

        JsonObject activity = new JsonObject();
        activity.addProperty("details", details);
        activity.addProperty("state", state);

        JsonObject timestamps = new JsonObject();
        timestamps.addProperty("start", START_EPOCH_SEC);
        activity.add("timestamps", timestamps);

        JsonObject assets = new JsonObject();
        assets.addProperty("large_image", "tempo_logo");
        assets.addProperty("large_text", "PvP Tempo · pvptempo.com");
        activity.add("assets", assets);

        JsonArray buttons = new JsonArray();
        JsonObject btn = new JsonObject();
        btn.addProperty("label", "Get PvP Tempo");
        btn.addProperty("url", "https://pvptempo.com");
        buttons.add(btn);
        activity.add("buttons", buttons);

        JsonObject args = new JsonObject();
        args.addProperty("pid", ProcessHandle.current().pid());
        args.add("activity", activity);

        JsonObject frame = new JsonObject();
        frame.addProperty("cmd", "SET_ACTIVITY");
        frame.add("args", args);
        frame.addProperty("nonce", UUID.randomUUID().toString());

        if (sendPacket(OP_FRAME, GSON.toJson(frame))) {
            // Drain Discord's SET_ACTIVITY reply so the IPC buffer never fills up & drops the connection
            if (readFrame()) {
                lastSignature = sig;
            } else {
                closeConnection();
            }
        } else {
            closeConnection();
        }
    }

    private void clearActivity() {
        try {
            JsonObject args = new JsonObject();
            args.addProperty("pid", ProcessHandle.current().pid());
            JsonObject frame = new JsonObject();
            frame.addProperty("cmd", "SET_ACTIVITY");
            frame.add("args", args);
            frame.addProperty("nonce", UUID.randomUUID().toString());
            if (sendPacket(OP_FRAME, GSON.toJson(frame))) {
                readFrame();
            }
        } catch (Exception ignored) {
        }
    }

    private String[] computePresenceText() {
        Minecraft mc = Minecraft.getInstance();
        int wins = 0;
        int losses = 0;
        long cutoff = System.currentTimeMillis() - 4 * 3600_000L;
        List<FightRecord> fights = storage != null ? storage.getAllMatches() : List.of();
        for (FightRecord f : fights) {
            if (f.startedAtEpochMs < cutoff) break;
            if (f.result == FightResult.WIN) wins++;
            else if (f.result == FightResult.LOSS) losses++;
        }
        String sessionStr = (wins + losses) > 0
                ? "Session: " + wins + "W - " + losses + "L"
                : "pvptempo.com";
        if (storage != null) {
            int streak = storage.getPlayerStats().currentWinStreak;
            if (streak >= 2) {
                sessionStr = sessionStr + " · " + streak + "W Streak";
            }
        }

        if (mc != null && mc.screen instanceof PvPReviewScreen) {
            FightRecord latest = fights.isEmpty() ? null : fights.get(0);
            if (latest != null && latest.opponentName != null && !latest.opponentName.isBlank()) {
                String mode = latest.mode != null ? latest.mode.getDisplayName() : "PvP";
                return new String[]{"Reviewing " + mode + " vs " + latest.opponentName, sessionStr};
            }
            return new String[]{"Reviewing matches with AI Coach", sessionStr};
        }

        if (tracker != null && tracker.isFightActive()) {
            FightRecord live = tracker.getLiveSnapshot();
            String opp = live != null ? live.opponentName : null;
            String mode = (live != null && live.mode != null) ? live.mode.getDisplayName() : "PvP";
            String oppPart = (opp != null && !opp.isBlank()) ? " vs " + opp : "";
            return new String[]{"Fighting" + oppPart + " (" + mode + ")", sessionStr};
        }

        if (mc != null && mc.getCurrentServer() != null) {
            String srv = mc.getCurrentServer().ip != null ? mc.getCurrentServer().ip : "Multiplayer";
            return new String[]{"In PvP Lobby · " + srv, sessionStr};
        }

        return new String[]{"In Menu · Ready for duels", "pvptempo.com"};
    }

    private boolean connect() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            for (int i = 0; i < 10; i++) {
                try {
                    RandomAccessFile pipe = new RandomAccessFile("\\\\.\\pipe\\discord-ipc-" + i, "rw");
                    winPipe = pipe;
                    if (performHandshake()) {
                        connected = true;
                        return true;
                    }
                    closeConnection();
                } catch (IOException ignored) {
                }
            }
            return false;
        }

        String[] baseDirs = new String[] {
                System.getenv("XDG_RUNTIME_DIR"),
                System.getenv("TMPDIR"),
                System.getenv("TMP"),
                System.getenv("TEMP"),
                "/tmp"
        };
        for (String dir : baseDirs) {
            if (dir == null || dir.isBlank()) continue;
            for (String sub : new String[]{"", "app/com.discordapp.Discord", "snap.discord"}) {
                Path base = sub.isEmpty() ? Path.of(dir) : Path.of(dir, sub);
                for (int i = 0; i < 10; i++) {
                    Path sock = base.resolve("discord-ipc-" + i);
                    if (!Files.exists(sock)) continue;
                    try {
                        SocketChannel ch = SocketChannel.open(StandardProtocolFamily.UNIX);
                        ch.connect(UnixDomainSocketAddress.of(sock));
                        unixChannel = ch;
                        if (performHandshake()) {
                            connected = true;
                            return true;
                        }
                        closeConnection();
                    } catch (IOException ignored) {
                    }
                }
            }
        }
        return false;
    }

    private boolean performHandshake() {
        JsonObject hs = new JsonObject();
        hs.addProperty("v", 1);
        hs.addProperty("client_id", CLIENT_ID);
        if (!sendPacket(OP_HANDSHAKE, GSON.toJson(hs))) {
            return false;
        }
        // Drain handshake ACK non-blockingly / briefly so Discord registers the session
        return readFrame();
    }

    private boolean sendPacket(int opcode, String json) {
        try {
            byte[] payload = json.getBytes(StandardCharsets.UTF_8);
            ByteBuffer buf = ByteBuffer.allocate(8 + payload.length).order(ByteOrder.LITTLE_ENDIAN);
            buf.putInt(opcode);
            buf.putInt(payload.length);
            buf.put(payload);
            buf.flip();
            if (winPipe != null) {
                winPipe.write(buf.array());
                return true;
            }
            if (unixChannel != null) {
                while (buf.hasRemaining()) {
                    unixChannel.write(buf);
                }
                return true;
            }
        } catch (IOException e) {
            LOGGER.debug("Discord IPC write failed: {}", e.getMessage());
        }
        return false;
    }

    private boolean readFrame() {
        try {
            ByteBuffer hdr = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);
            if (winPipe != null) {
                byte[] hBytes = new byte[8];
                winPipe.readFully(hBytes);
                hdr.put(hBytes).flip();
                int op = hdr.getInt();
                int len = hdr.getInt();
                if (len > 0 && len < 65536) {
                    byte[] body = new byte[len];
                    winPipe.readFully(body);
                }
                return op != OP_CLOSE;
            }
            if (unixChannel != null) {
                while (hdr.hasRemaining()) {
                    if (unixChannel.read(hdr) < 0) return false;
                }
                hdr.flip();
                int op = hdr.getInt();
                int len = hdr.getInt();
                if (len > 0 && len < 65536) {
                    ByteBuffer body = ByteBuffer.allocate(len);
                    while (body.hasRemaining()) {
                        if (unixChannel.read(body) < 0) return false;
                    }
                }
                return op != OP_CLOSE;
            }
        } catch (IOException ignored) {
        }
        return false;
    }

    private void closeConnection() {
        connected = false;
        if (unixChannel != null) {
            try { unixChannel.close(); } catch (IOException ignored) {}
            unixChannel = null;
        }
        if (winPipe != null) {
            try { winPipe.close(); } catch (IOException ignored) {}
            winPipe = null;
        }
    }
}
