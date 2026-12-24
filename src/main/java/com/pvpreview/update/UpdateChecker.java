package com.pvpreview.update;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

/**
 * Checks Modrinth once per launch (non-blocking) for a newer PvP Tempo release.
 */
public final class UpdateChecker {
    private static final Logger LOGGER = LoggerFactory.getLogger("pvpreview");
    private static final String PROJECT_ID = "b1MB40Om";
    private static final String TEMPO_VERSION_URL = "https://api.pvptempo.com/v1/version";
    private static final String FALLBACK_VERSION = "1.4.31";
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(6))
            .build();

    private static volatile boolean checked = false;
    private static volatile String latestVersion = null;
    private static volatile String downloadUrl = "https://pvptempo.com";

    private UpdateChecker() {}

    public static String getCurrentVersion() {
        return FabricLoader.getInstance()
                .getModContainer("pvpreview")
                .map(c -> c.getMetadata().getVersion().getFriendlyString())
                .orElse(FALLBACK_VERSION);
    }

    public static String getLatestAvailableVersion() {
        return latestVersion;
    }

    public static String getDownloadUrl() {
        return downloadUrl;
    }

    public static void checkAsync() {
        if (checked) return;
        checked = true;
        String cur = getCurrentVersion();
        CompletableFuture.runAsync(() -> {
            // 1) Check PvP Tempo API first (always reflects latest pvptempo.com build immediately)
            try {
                HttpRequest tempoReq = HttpRequest.newBuilder(URI.create(TEMPO_VERSION_URL))
                        .timeout(Duration.ofSeconds(6))
                        .header("User-Agent", "pvptempo/" + cur + " (pvptempo.com)")
                        .GET()
                        .build();
                HttpResponse<String> tempoRes = HTTP.send(tempoReq, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (tempoRes.statusCode() >= 200 && tempoRes.statusCode() < 300 && tempoRes.body() != null) {
                    JsonObject obj = JsonParser.parseString(tempoRes.body()).getAsJsonObject();
                    String ver = obj.has("version") ? stripBuildSuffix(obj.get("version").getAsString()) : "";
                    if (!ver.isEmpty() && compareSemver(ver, cur) > 0) {
                        latestVersion = ver;
                        if (obj.has("downloadUrl") && !obj.get("downloadUrl").getAsString().isBlank()) {
                            downloadUrl = obj.get("downloadUrl").getAsString().trim();
                        }
                        return;
                    }
                    if (!ver.isEmpty()) return; // Already up-to-date with pvptempo.com
                }
            } catch (Exception e) {
                LOGGER.debug("Tempo version check fallback: {}", e.getMessage());
            }

            // 2) Fallback to Modrinth API
            try {
                HttpRequest req = HttpRequest.newBuilder(
                                URI.create("https://api.modrinth.com/v2/project/" + PROJECT_ID + "/version"))
                        .timeout(Duration.ofSeconds(8))
                        .header("User-Agent", "pvptempo/" + cur + " (pvptempo.com)")
                        .GET()
                        .build();
                HttpResponse<String> res = HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (res.statusCode() < 200 || res.statusCode() >= 300 || res.body() == null) return;
                JsonArray arr = JsonParser.parseString(res.body()).getAsJsonArray();
                for (JsonElement el : arr) {
                    if (!el.isJsonObject()) continue;
                    JsonObject obj = el.getAsJsonObject();
                    String verNum = obj.has("version_number") ? obj.get("version_number").getAsString() : "";
                    String cleanVer = stripBuildSuffix(verNum);
                    if (!cleanVer.isEmpty() && compareSemver(cleanVer, cur) > 0) {
                        latestVersion = cleanVer;
                        if (obj.has("id")) {
                            downloadUrl = "https://modrinth.com/mod/" + PROJECT_ID + "/version/" + obj.get("id").getAsString();
                        }
                        return;
                    }
                }
            } catch (Exception e) {
                LOGGER.debug("Update check skipped: {}", e.getMessage());
            }
        });
    }

    private static String stripBuildSuffix(String v) {
        if (v == null) return "";
        int plus = v.indexOf('+');
        String core = plus >= 0 ? v.substring(0, plus) : v;
        if (core.startsWith("v") || core.startsWith("V")) core = core.substring(1);
        return core.trim();
    }

    private static int compareSemver(String a, String b) {
        String[] pa = a.split("[^0-9]+");
        String[] pb = b.split("[^0-9]+");
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            int va = (i < pa.length && !pa[i].isEmpty()) ? safeInt(pa[i]) : 0;
            int vb = (i < pb.length && !pb[i].isEmpty()) ? safeInt(pb[i]) : 0;
            if (va != vb) return Integer.compare(va, vb);
        }
        return 0;
    }

    private static int safeInt(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
