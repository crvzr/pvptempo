package com.pvpreview.coach;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pvpreview.config.ModConfig;
import com.pvpreview.model.CoachMessage;
import com.pvpreview.model.FightRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * AI Coach client:
 * 1) Hosted Pro Backend (authenticated by user's monthly License Key; holds your Gemini API key server-side).
 * 2) Optional Local Antigravity CLI (`agy`) for personal/dev use.
 */
public class GeminiCoachService {
    private static final Logger LOGGER = LoggerFactory.getLogger("pvpreview");
    private static final Gson GSON = new Gson();
    private static final ExecutorService EXECUTOR = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "pvpreview-coach");
        t.setDaemon(true);
        return t;
    });

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build();

    private volatile boolean whitelistedLifetime = false;
    private volatile boolean proActiveByUsername = false;
    private volatile boolean earlyAccessUnlocked = false;
    private volatile String lastCheckedKey = "";
    private volatile long lastWhitelistCheckMs = 0L;
    private volatile int lastTokensUsed = -1;
    private volatile int lastMonthlyLimit = -1;
    private volatile int lastTokensRemaining = -1;

    // TEMP LOCAL PREVIEW: simulate Basic (non-Pro) user in-game
    public static final boolean TEMP_PREVIEW_BASIC = false;

    public boolean isWhitelistedLifetime() {
        return !TEMP_PREVIEW_BASIC && whitelistedLifetime;
    }

    public boolean isProActiveByUsername() {
        return !TEMP_PREVIEW_BASIC && proActiveByUsername;
    }

    public boolean hasActivePro(ModConfig cfg) {
        return !TEMP_PREVIEW_BASIC && (whitelistedLifetime || proActiveByUsername || (cfg != null && cfg.hasPaidLicense()));
    }

    public boolean isEarlyAccessUnlocked() {
        return !TEMP_PREVIEW_BASIC && (whitelistedLifetime || earlyAccessUnlocked);
    }

    public int getLastTokensUsed() {
        return lastTokensUsed;
    }

    public int getLastMonthlyLimit() {
        return lastMonthlyLimit;
    }

    public int getLastTokensRemaining() {
        return lastTokensRemaining;
    }

    public void invalidateWhitelistCache() {
        lastWhitelistCheckMs = 0L;
        lastCheckedKey = "";
    }

    /**
     * Checks POST /v1/whitelist/check to see if this Minecraft username has free Lifetime access.
     */
    public CompletableFuture<Boolean> checkWhitelistAsync(ModConfig config, String mcUsername) {
        String user = mcUsername != null ? mcUsername.trim() : "";
        if (config == null || user.isEmpty()) {
            return CompletableFuture.completedFuture(whitelistedLifetime);
        }
        String baseUrl = resolveBaseUrl(config);
        String cacheKey = baseUrl + "|" + user.toLowerCase(Locale.ROOT);
        long now = System.currentTimeMillis();
        if (cacheKey.equals(lastCheckedKey) && (now - lastWhitelistCheckMs) < 5 * 60 * 1000L) {
            return CompletableFuture.completedFuture(whitelistedLifetime);
        }
        return CompletableFuture.supplyAsync(() -> {
            try {
                JsonObject payload = new JsonObject();
                payload.addProperty("username", user);
                HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/v1/whitelist/check"))
                        .timeout(Duration.ofSeconds(8))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(payload), StandardCharsets.UTF_8))
                        .build();
                HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (response.statusCode() >= 200 && response.statusCode() < 300 && response.body() != null) {
                    JsonObject obj = JsonParser.parseString(response.body()).getAsJsonObject();
                    boolean hit = obj.has("whitelisted") && !obj.get("whitelisted").isJsonNull()
                            && obj.get("whitelisted").getAsBoolean();
                    boolean proHit = obj.has("proActive") && !obj.get("proActive").isJsonNull()
                            && obj.get("proActive").getAsBoolean();
                    whitelistedLifetime = hit;
                    proActiveByUsername = proHit;
                    updateUsageFromJson(obj);
                    lastCheckedKey = cacheKey;
                    lastWhitelistCheckMs = System.currentTimeMillis();
                    return hit || proHit;
                }
            } catch (Exception e) {
                LOGGER.debug("Whitelist check skipped/failed: {}", e.getMessage());
            }
            return whitelistedLifetime;
        }, EXECUTOR);
    }

    /**
     * Fetches live monthly token usage for any tier via POST /v1/usage.
     */
    public CompletableFuture<Void> refreshUsageAsync(ModConfig config) {
        if (config == null) return CompletableFuture.completedFuture(null);
        return CompletableFuture.runAsync(() -> {
            try {
                String baseUrl = resolveBaseUrl(config);
                String license = config.licenseKey != null ? config.licenseKey.trim() : "";
                String mcUser = getCurrentMcUsername();
                HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(baseUrl + "/v1/usage"))
                        .timeout(Duration.ofSeconds(8))
                        .header("Content-Type", "application/json");
                if (!license.isEmpty()) b.header("Authorization", "Bearer " + license);
                if (!mcUser.isEmpty()) b.header("X-MC-Username", mcUser);
                HttpResponse<String> res = httpClient.send(
                        b.POST(HttpRequest.BodyPublishers.ofString("{}", StandardCharsets.UTF_8)).build(),
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (res.statusCode() >= 200 && res.statusCode() < 300 && res.body() != null) {
                    JsonObject obj = JsonParser.parseString(res.body()).getAsJsonObject();
                    updateUsageFromJson(obj);
                }
            } catch (Exception e) {
                LOGGER.debug("Usage refresh failed: {}", e.getMessage());
            }
        }, EXECUTOR);
    }

    private void updateUsageFromJson(JsonObject obj) {
        if (obj == null) return;
        if (obj.has("earlyAccess") && !obj.get("earlyAccess").isJsonNull()) {
            earlyAccessUnlocked = obj.get("earlyAccess").getAsBoolean();
        }
        if (obj.has("tokensUsed") && !obj.get("tokensUsed").isJsonNull()) {
            lastTokensUsed = obj.get("tokensUsed").getAsInt();
        }
        if (obj.has("monthlyLimit") && !obj.get("monthlyLimit").isJsonNull()) {
            lastMonthlyLimit = obj.get("monthlyLimit").getAsInt();
        }
        if (obj.has("tokensRemaining") && !obj.get("tokensRemaining").isJsonNull()) {
            lastTokensRemaining = obj.get("tokensRemaining").getAsInt();
        }
    }

    private static String resolveBaseUrl(ModConfig config) {
        String baseUrl = (config.coachServerUrl == null || config.coachServerUrl.isBlank())
                ? ModConfig.DEFAULT_COACH_SERVER_URL
                : config.coachServerUrl.trim();
        if (baseUrl.endsWith("/")) baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        return baseUrl;
    }

    public static String getCurrentMcUsername() {
        try {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            if (mc != null && mc.getUser() != null && mc.getUser().getName() != null) {
                return mc.getUser().getName().trim();
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    public record CoachReply(boolean success, String text, String backendUsed, Integer tokensRemaining) {
        public CoachReply(boolean success, String text, String backendUsed) {
            this(success, text, backendUsed, null);
        }
    }

    public record MatchReviewResult(boolean success, List<String> well, List<String> better,
                                    String error, Integer tokensRemaining) {
        public MatchReviewResult(boolean success, List<String> well, List<String> better, String error) {
            this(success, well, better, error, null);
        }
    }

    /**
     * Requests a concise two-part review ("What went well" + "What to do better") for the Overview screen.
     */
    public CompletableFuture<MatchReviewResult> requestMatchReview(ModConfig config, FightRecord fight) {
        return CompletableFuture.supplyAsync(() -> {
            CoachReply raw = callHostedBackend(config, "/v1/coach/review", fight, List.of(),
                    "Give the WELL and BETTER lists for this fight.", null);
            if (!raw.success()) {
                return new MatchReviewResult(false, List.of(), List.of(), raw.text(), raw.tokensRemaining());
            }
            MatchReviewResult parsed = parseReviewSections(raw.text());
            return new MatchReviewResult(parsed.success(), parsed.well(), parsed.better(), parsed.error(), raw.tokensRemaining());
        }, EXECUTOR);
    }

    /**
     * Answers a follow-up player question in the chatbot section.
     */
    public CompletableFuture<CoachReply> askCoach(ModConfig config, FightRecord fight,
                                                  List<CoachMessage> history, String userQuestion) {
        return CompletableFuture.supplyAsync(() ->
                callHostedBackend(config, "/v1/coach/chat", fight, history, userQuestion, null), EXECUTOR);
    }

    public CompletableFuture<CoachReply> requestSessionReport(ModConfig config, FightRecord fight, String sessionContext) {
        String q = "Give a crisp 3-bullet Session Report on my recent games: 1) biggest improvement, 2) #1 recurring leak, 3) exact focus for my next 5 fights.";
        return CompletableFuture.supplyAsync(() ->
                callHostedBackend(config, "/v1/coach/chat", fight, List.of(), q, sessionContext), EXECUTOR);
    }

    public CompletableFuture<CoachReply> requestOpponentScout(ModConfig config, FightRecord fight, String opponentName, String scoutContext) {
        String q = "Write a crisp 2-sentence scouting report on how " + opponentName + " fights and the #1 way to beat them.";
        return CompletableFuture.supplyAsync(() ->
                callHostedBackend(config, "/v1/coach/chat", fight, List.of(), q, scoutContext), EXECUTOR);
    }

    public CompletableFuture<CoachReply> requestTrainingRoutine(ModConfig config, FightRecord fight, String routineContext) {
        String q = "Build a personalized 3-step training routine based on my estimated tier and biggest weaknesses. Name specific Tempo Practice tab drills where they match and give exact reps or in-game goals for my next session.";
        return CompletableFuture.supplyAsync(() ->
                callHostedBackend(config, "/v1/coach/chat", fight, List.of(), q, routineContext), EXECUTOR);
    }

    public CompletableFuture<CoachReply> requestTierBenchmark(ModConfig config, FightRecord fight, String benchmarkContext) {
        String q = "Compare my playstyle and stats directly against LT1/HT1 players in this mode, and explain the top 2 things holding me back from reaching the next tier.";
        return CompletableFuture.supplyAsync(() ->
                callHostedBackend(config, "/v1/coach/chat", fight, List.of(), q, benchmarkContext), EXECUTOR);
    }

    public record TrialStartResult(boolean success, String licenseKey, String message) {
    }

    /**
     * Activates a 3-day free trial for a new user via POST /v1/trial/start.
     */
    public CompletableFuture<TrialStartResult> startFreeTrial(ModConfig config) {
        return CompletableFuture.supplyAsync(() -> {
            String baseUrl = (config.coachServerUrl == null || config.coachServerUrl.isBlank())
                    ? ModConfig.DEFAULT_COACH_SERVER_URL
                    : config.coachServerUrl.trim();
            if (baseUrl.endsWith("/")) baseUrl = baseUrl.substring(0, baseUrl.length() - 1);

            try {
                JsonObject payload = new JsonObject();
                payload.addProperty("installId", config.installId != null ? config.installId : "");
                HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/v1/trial/start"))
                        .timeout(Duration.ofSeconds(15))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(payload), StandardCharsets.UTF_8))
                        .build();

                HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                String body = response.body() != null ? response.body() : "";
                if (response.statusCode() >= 200 && response.statusCode() < 300) {
                    String key = extractJsonField(body, "licenseKey");
                    if (key != null && !key.isBlank()) {
                        return new TrialStartResult(true, key.trim(), "3-day free trial activated.");
                    }
                }
                String err = extractJsonField(body, "error");
                return new TrialStartResult(false, "", err != null ? err : "Could not start trial (HTTP " + response.statusCode() + ").");
            } catch (Exception e) {
                LOGGER.warn("Trial activation request failed", e);
                return new TrialStartResult(false, "", "Server not reachable yet (" + baseUrl + ").");
            }
        }, EXECUTOR);
    }

    public String getStatusLabel(ModConfig config) {
        if (whitelistedLifetime) {
            return "Lifetime";
        }
        if (proActiveByUsername || (config != null && config.hasPaidLicense())) {
            return (config != null && config.licenseKey != null && config.licenseKey.trim().startsWith("LIFE-")) ? "Lifetime" : "Pro Active";
        }
        if (config.isTrialActive()) {
            long remHours = Math.max(1, config.getTrialRemainingMs() / (60L * 60L * 1000L));
            long days = remHours / 24;
            long hrs = remHours % 24;
            return days > 0 ? String.format("Free Trial (%dd %dh left)", days, hrs)
                    : String.format("Free Trial (%dh left)", hrs);
        }
        if (config.isTrialExpired()) {
            return "Trial Ended";
        }
        return "Free Trial";
    }

    private CoachReply callHostedBackend(ModConfig config, String endpoint, FightRecord fight,
                                         List<CoachMessage> history, String userQuestion, String contextOverride) {
        String license = config.licenseKey != null ? config.licenseKey.trim() : "";
        String mcUser = getCurrentMcUsername();
        if (license.isEmpty() && !whitelistedLifetime && !proActiveByUsername && !config.isTrialActive() && mcUser.isEmpty()) {
            return new CoachReply(false,
                    "Tempo Pro required. Subscribe at pvptempo.com (auto-unlocks by your Minecraft username).",
                    "Pro");
        }

        String baseUrl = resolveBaseUrl(config);

        try {
            JsonObject payload = new JsonObject();
            payload.addProperty("mode", fight != null && fight.mode != null ? fight.mode.getDisplayName() : "Duel");
            payload.addProperty("matchSummary", (contextOverride != null && !contextOverride.isBlank())
                    ? contextOverride
                    : CoachPromptBuilder.buildMatchContext(fight));
            payload.addProperty("question", userQuestion);

            JsonArray histArr = new JsonArray();
            if (history != null) {
                int start = Math.max(0, history.size() - 10);
                for (int i = start; i < history.size(); i++) {
                    CoachMessage m = history.get(i);
                    if ("system".equals(m.role)) continue;
                    JsonObject item = new JsonObject();
                    item.addProperty("role", m.role);
                    String msgText = (m.matchContext != null && !m.matchContext.isBlank() && "user".equals(m.role))
                            ? "[" + m.matchContext + "] " + m.text
                            : m.text;
                    item.addProperty("text", msgText);
                    histArr.add(item);
                }
            }
            payload.add("history", histArr);

            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder(URI.create(baseUrl + endpoint))
                    .timeout(Duration.ofSeconds(35))
                    .header("Content-Type", "application/json");
            if (!license.isEmpty()) {
                reqBuilder.header("Authorization", "Bearer " + license);
            }
            if (!mcUser.isEmpty()) {
                reqBuilder.header("X-MC-Username", mcUser);
            }
            HttpRequest request = reqBuilder
                    .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(payload), StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int code = response.statusCode();
            String body = response.body() != null ? response.body() : "";

            if (code == 401 || code == 403) {
                return new CoachReply(false, "Invalid or expired license key. Check Settings or renew your subscription.", "Pro");
            }
            if (code == 429) {
                return new CoachReply(false, "Monthly AI token limit reached. Top up or wait for your next billing cycle.", "Pro");
            }
            if (code < 200 || code >= 300) {
                String err = extractJsonField(body, "error");
                return new CoachReply(false,
                        err != null ? err : "Coach server error (HTTP " + code + ").",
                        "Pro");
            }

            JsonObject root = JsonParser.parseString(body).getAsJsonObject();
            updateUsageFromJson(root);
            String reply = root.has("reply") && !root.get("reply").isJsonNull()
                    ? root.get("reply").getAsString().trim()
                    : "";
            Integer remaining = root.has("tokensRemaining") && !root.get("tokensRemaining").isJsonNull()
                    ? root.get("tokensRemaining").getAsInt()
                    : null;

            if (reply.isEmpty()) {
                return new CoachReply(false, "Coach server returned an empty response.", "Pro", remaining);
            }
            return new CoachReply(true, cleanOutput(reply), "Pro", remaining);
        } catch (Exception e) {
            LOGGER.warn("Hosted Coach request failed", e);
            return new CoachReply(false, "Could not reach Coach server (" + baseUrl + ").", "Pro");
        }
    }

    private CoachReply callAgyCli(ModConfig config, String prompt) {
        return new CoachReply(false,
                "Local CLI is disabled. Use PvP Tempo Pro or Lifetime.",
                "Pro");
    }

    public static MatchReviewResult parseReviewSections(String rawText) {
        List<String> well = new ArrayList<>();
        List<String> better = new ArrayList<>();
        if (rawText == null || rawText.isBlank()) {
            return new MatchReviewResult(false, well, better, "Empty response from Coach.", null);
        }

        int section = 0;
        for (String rawLine : rawText.split("\n")) {
            String line = rawLine.trim();
            if (line.isEmpty()) continue;

            String upper = line.toUpperCase(Locale.ROOT);
            if (upper.startsWith("WELL:") || upper.startsWith("GOOD:") || upper.startsWith("WHAT WENT WELL")) {
                section = 1;
                String after = stripHeader(line);
                if (!after.isEmpty()) well.add(stripBullet(after));
                continue;
            }
            if (upper.startsWith("BETTER:") || upper.startsWith("IMPROVE:") || upper.startsWith("FIX:")
                    || upper.startsWith("WHAT TO DO BETTER") || upper.startsWith("WHAT TO IMPROVE")) {
                section = 2;
                String after = stripHeader(line);
                if (!after.isEmpty()) better.add(stripBullet(after));
                continue;
            }

            String cleaned = stripBullet(line);
            if (cleaned.isEmpty()) continue;
            if (section == 1) well.add(cleaned);
            else if (section == 2) better.add(cleaned);
            else if (well.size() < 2) well.add(cleaned);
            else better.add(cleaned);
        }

        return new MatchReviewResult(!well.isEmpty() || !better.isEmpty(), well, better, null, null);
    }

    private static String stripHeader(String line) {
        int colon = line.indexOf(':');
        return (colon >= 0 && colon + 1 < line.length()) ? line.substring(colon + 1).trim() : "";
    }

    private static String stripBullet(String line) {
        String s = line.trim();
        while (s.startsWith("-") || s.startsWith("*") || s.startsWith("•")) {
            s = s.substring(1).trim();
        }
        return s;
    }

    private static String extractJsonField(String json, String field) {
        try {
            JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
            if (obj.has(field) && !obj.get(field).isJsonNull()) {
                return obj.get(field).getAsString();
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static JsonObject parseAgyRootJson(String stdout) {
        if (stdout == null || stdout.isBlank()) return null;
        try {
            JsonElement whole = JsonParser.parseString(stdout.trim());
            if (whole.isJsonObject()) return whole.getAsJsonObject();
        } catch (Exception ignored) {
        }
        String[] lines = stdout.split("\n");
        for (int i = lines.length - 1; i >= 0; i--) {
            String trimmed = lines[i].trim();
            if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) continue;
            try {
                JsonElement el = JsonParser.parseString(trimmed);
                if (el.isJsonObject()) {
                    JsonObject obj = el.getAsJsonObject();
                    if (obj.has("response") || obj.has("status") || obj.has("error")) return obj;
                }
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    public static String extractTextFromAgyJson(String stdout) {
        JsonObject root = parseAgyRootJson(stdout);
        if (root != null && root.has("response") && !root.get("response").isJsonNull()) {
            String resp = root.get("response").getAsString().trim();
            if (!resp.isEmpty()) return resp;
        }
        return null;
    }

    public static String extractErrorFromAgyJson(String stdout) {
        JsonObject root = parseAgyRootJson(stdout);
        if (root != null && root.has("error") && !root.get("error").isJsonNull()) {
            return root.get("error").getAsString().trim();
        }
        return null;
    }

    static String cleanOutput(String raw) {
        if (raw == null) return "";
        return raw.replaceAll("\\u001B\\[[;\\d]*m", "")
                .replace("**", "")
                .replace("\r\n", "\n")
                .trim();
    }

    private static volatile String cachedCliCmd;
    private static volatile String cachedCliPath;
    private static volatile long cachedCliAtMs;

    public static String resolveCliBinary(String configured) {
        String cmd = (configured == null || configured.isBlank()) ? "agy" : configured.trim();
        long now = System.currentTimeMillis();
        if (cmd.equals(cachedCliCmd) && (now - cachedCliAtMs) < 10_000L) {
            return cachedCliPath;
        }
        String resolved = resolveCliBinaryUncached(cmd);
        cachedCliCmd = cmd;
        cachedCliPath = resolved;
        cachedCliAtMs = now;
        return resolved;
    }

    private static String resolveCliBinaryUncached(String cmd) {
        Path direct = Path.of(cmd);
        if (direct.isAbsolute() && Files.isExecutable(direct)) return direct.toString();

        String pathEnv = System.getenv("PATH");
        boolean isWindows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        String[] candidates = isWindows ? new String[]{cmd, cmd + ".exe", cmd + ".cmd"} : new String[]{cmd};

        if (pathEnv != null) {
            for (String dir : pathEnv.split(File.pathSeparator)) {
                if (dir.isBlank()) continue;
                for (String name : candidates) {
                    Path p = Path.of(dir, name);
                    if (Files.isRegularFile(p) && Files.isExecutable(p)) return p.toString();
                }
            }
        }

        String home = System.getProperty("user.home", "");
        String[] extraDirs = {"/usr/bin", "/usr/local/bin", home + "/.local/bin", home + "/.gemini/antigravity/bin", "/opt/homebrew/bin"};
        for (String dir : extraDirs) {
            for (String name : candidates) {
                Path p = Path.of(dir, name);
                if (Files.isRegularFile(p) && Files.isExecutable(p)) return p.toString();
            }
        }
        return null;
    }

    private static String readFully(InputStream in) {
        try (InputStream stream = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = stream.read(buf)) != -1) out.write(buf, 0, n);
            return out.toString(StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }
}
