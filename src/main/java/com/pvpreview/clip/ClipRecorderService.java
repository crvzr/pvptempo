package com.pvpreview.clip;

import com.mojang.blaze3d.platform.NativeImage;
import com.pvpreview.PvPReviewClient;
import com.pvpreview.config.ModConfig;
import com.pvpreview.export.MatchCardExporter;
import com.pvpreview.tracker.CombatTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Opt-in (OFF by default) POV match replay + 30s instant clipper for Tempo Pro,
 * with selectable quality presets (LOW / BALANCED / HIGH).
 */
public final class ClipRecorderService {
    private static final Logger LOGGER = LoggerFactory.getLogger("pvpreview");
    private static final int TCLIP_MAGIC = 0x54434C50; // "TCLP"
    private static final int MAX_SAVED_REPLAYS = 15;
    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    public record QualityPreset(String id, String label, int fps, int downscale, float jpegQuality) {}

    public static QualityPreset resolvePreset(String id) {
        String k = id == null ? "BALANCED" : id.trim().toUpperCase(Locale.ROOT);
        return switch (k) {
            case "LOW" -> new QualityPreset("LOW", "Low (10fps)", 10, 4, 0.62f);
            case "HIGH" -> new QualityPreset("HIGH", "High (24fps)", 24, 2, 0.84f);
            default -> new QualityPreset("BALANCED", "Balanced (15fps)", 15, 2, 0.74f);
        };
    }

    public record PovFrame(long relMs, byte[] jpeg) {}

    public static final class PovReplayClip {
        public final int fps;
        public final List<PovFrame> frames;

        public PovReplayClip(int fps, List<PovFrame> frames) {
            this.fps = Math.max(1, fps);
            this.frames = frames;
        }

        public long durationMs() {
            if (frames.isEmpty()) return 0L;
            return Math.max(100L, frames.get(frames.size() - 1).relMs());
        }
    }

    private final ModConfig config;
    private final Path replaysDir;
    private final Deque<byte[]> ringBuffer = new ArrayDeque<>();
    private final List<PovFrame> activeMatchFrames = new ArrayList<>();
    private String activeMatchId = null;
    private long activeMatchStartMs = 0L;
    private int activeMatchFps = 15;

    private final ExecutorService encoderExec = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "pvpreview-clip-encoder");
        t.setDaemon(true);
        return t;
    });
    private final ExecutorService ioExec = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "pvpreview-clip-io");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean captureInFlight = new AtomicBoolean(false);
    private final AtomicBoolean savingClip = new AtomicBoolean(false);
    private long lastCaptureMs = 0L;

    public ClipRecorderService(ModConfig config, Path configDir) {
        this.config = config;
        this.replaysDir = configDir.resolve("pvpreview").resolve("replays");
    }

    public void onClientTick(Minecraft mc) {
        if (mc == null || config == null || !config.replayRecordingEnabled) {
            clearBuffers();
            return;
        }
        if (mc.level == null || mc.player == null || mc.getMainRenderTarget() == null || mc.screen != null) {
            return;
        }
        if (PvPReviewClient.getCoachService() == null || !PvPReviewClient.getCoachService().hasActivePro(config)) {
            return;
        }

        CombatTracker tracker = PvPReviewClient.getTracker();
        boolean inFight = tracker != null && tracker.isFightActive();
        // Only capture frames during active fights (0% FPS overhead in lobbies/hubs)
        if (!inFight) {
            return;
        }

        QualityPreset preset = resolvePreset(config.replayQuality);
        long intervalMs = Math.max(40L, 1000L / preset.fps());
        // Adaptive FPS guard: back off capture rate if client FPS dips so low-end GPUs don't stall
        int curFps = mc.getFps();
        if (curFps > 0 && curFps < 35) {
            intervalMs = Math.max(intervalMs * 2L, 200L);
        }
        int maxRingFrames = preset.fps() * 30;
        int maxMatchFrames = preset.fps() * 180;

        var live = tracker.getLiveSnapshot();
        if (live != null && live.id != null && !live.id.equals(activeMatchId)) {
            synchronized (activeMatchFrames) {
                activeMatchFrames.clear();
                activeMatchId = live.id;
                activeMatchStartMs = live.startedAtEpochMs > 0 ? live.startedAtEpochMs : System.currentTimeMillis();
                activeMatchFps = preset.fps();
            }
        }

        long now = System.currentTimeMillis();
        if (now - lastCaptureMs < intervalMs) return;
        if (!captureInFlight.compareAndSet(false, true)) return;
        lastCaptureMs = now;

        final boolean recordMatchNow = inFight && mc.screen == null;
        final long captureTs = now;
        final float jpgQ = preset.jpegQuality();
        final var renderTarget = mc.getMainRenderTarget();
        int desiredDownscale = preset.downscale();
        if (config.advancedRecordingSettings && config.replayResolutionHeight > 0 && renderTarget.height > 0) {
            int targetH = Math.max(240, Math.min(1080, config.replayResolutionHeight));
            desiredDownscale = Math.max(1, Math.min(6, (int) Math.round(renderTarget.height / (double) targetH)));
        }
        final int gpuDownscale = pickSafeDownscale(renderTarget.width, renderTarget.height, desiredDownscale);
        final int cpuDownscale = Math.max(1, desiredDownscale / gpuDownscale);

        try {
            Screenshot.takeScreenshot(renderTarget, gpuDownscale, img -> {
                if (img == null) {
                    captureInFlight.set(false);
                    return;
                }
                encoderExec.execute(() -> {
                    try {
                        byte[] jpeg = encodeJpeg(img, jpgQ, cpuDownscale);
                        if (jpeg != null) {
                            synchronized (ringBuffer) {
                                while (ringBuffer.size() >= maxRingFrames) {
                                    ringBuffer.pollFirst();
                                }
                                ringBuffer.addLast(jpeg);
                            }
                            if (recordMatchNow) {
                                synchronized (activeMatchFrames) {
                                    if (activeMatchId != null && activeMatchFrames.size() < maxMatchFrames) {
                                        long rel = Math.max(0L, captureTs - activeMatchStartMs);
                                        activeMatchFrames.add(new PovFrame(rel, jpeg));
                                    }
                                }
                            }
                        }
                    } catch (Throwable t) {
                        LOGGER.debug("Clip frame encode failed: {}", t.getMessage());
                    } finally {
                        try { img.close(); } catch (Throwable ignored) {}
                        captureInFlight.set(false);
                    }
                });
            });
        } catch (Throwable t) {
            captureInFlight.set(false);
        }
    }

    public void onFightSaved(String fightId) {
        if (fightId == null || fightId.isBlank()) return;
        List<PovFrame> snapshot;
        int fpsSnap;
        synchronized (activeMatchFrames) {
            if (activeMatchFrames.size() < 4) {
                activeMatchFrames.clear();
                activeMatchId = null;
                return;
            }
            snapshot = new ArrayList<>(activeMatchFrames);
            fpsSnap = activeMatchFps;
            activeMatchFrames.clear();
            activeMatchId = null;
        }
        ioExec.execute(() -> {
            try {
                Files.createDirectories(replaysDir);
                Path file = replaysDir.resolve(sanitizeId(fightId) + ".tclip");
                try (DataOutputStream dos = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(file)))) {
                    dos.writeInt(TCLIP_MAGIC);
                    dos.writeInt(fpsSnap);
                    dos.writeInt(snapshot.size());
                    for (PovFrame pf : snapshot) {
                        dos.writeLong(pf.relMs());
                        dos.writeInt(pf.jpeg().length);
                        dos.write(pf.jpeg());
                    }
                }
                pruneOldReplays();
            } catch (Exception e) {
                LOGGER.debug("Could not save match POV replay: {}", e.getMessage());
            }
        });
    }

    public void onFightDiscarded() {
        synchronized (activeMatchFrames) {
            activeMatchFrames.clear();
            activeMatchId = null;
        }
    }

    public PovReplayClip loadMatchReplay(String fightId) {
        if (fightId == null || fightId.isBlank()) return null;
        Path file = replaysDir.resolve(sanitizeId(fightId) + ".tclip");
        if (!Files.exists(file)) return null;
        try (DataInputStream dis = new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
            int magic = dis.readInt();
            if (magic != TCLIP_MAGIC) return null;
            int fps = dis.readInt();
            int count = dis.readInt();
            if (count <= 0 || count > 6000) return null;
            List<PovFrame> frames = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                long relMs = dis.readLong();
                int len = dis.readInt();
                if (len <= 0 || len > 2_000_000) break;
                byte[] bytes = dis.readNBytes(len);
                if (bytes.length == len) {
                    frames.add(new PovFrame(relMs, bytes));
                }
            }
            return frames.isEmpty() ? null : new PovReplayClip(fps, frames);
        } catch (Exception e) {
            LOGGER.debug("Failed to load POV replay {}: {}", fightId, e.getMessage());
            return null;
        }
    }

    public static NativeImage decodeFrameToNativeImage(byte[] jpegBytes) {
        try {
            BufferedImage bi = ImageIO.read(new ByteArrayInputStream(jpegBytes));
            if (bi == null) return null;
            int w = bi.getWidth();
            int h = bi.getHeight();
            NativeImage ni = new NativeImage(w, h, false);
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    ni.setPixel(x, y, 0xFF000000 | (bi.getRGB(x, y) & 0x00FFFFFF));
                }
            }
            return ni;
        } catch (Exception e) {
            return null;
        }
    }

    public void exportMatchReplayMp4(Minecraft mc, String fightId) {
        if (!savingClip.compareAndSet(false, true)) {
            notifyPlayer(mc, "§eAlready exporting a clip...");
            return;
        }
        notifyPlayer(mc, "§bExporting POV match replay to .mp4...");
        ioExec.execute(() -> {
            try {
                PovReplayClip clip = loadMatchReplay(fightId);
                if (clip == null || clip.frames.isEmpty()) {
                    notifyPlayer(mc, "§cNo POV replay found for this match.");
                    return;
                }
                List<byte[]> jpegs = new ArrayList<>(clip.frames.size());
                for (PovFrame pf : clip.frames) jpegs.add(pf.jpeg());
                exportJpegsToMp4(mc, jpegs, clip.fps, "tempo-replay-" + sanitizeId(fightId) + ".mp4");
            } finally {
                savingClip.set(false);
            }
        });
    }

    public void saveLast30sClip(Minecraft mc) {
        if (PvPReviewClient.getCoachService() == null || !PvPReviewClient.getCoachService().hasActivePro(config)) {
            notifyPlayer(mc, "§cTempo Pro required for 30s Instant Clips (pvptempo.com).");
            return;
        }
        if (!config.replayRecordingEnabled) {
            notifyPlayer(mc, "§eEnable 'POV Replays & 30s Clips' in Tempo Settings -> Recording first.");
            return;
        }
        if (!savingClip.compareAndSet(false, true)) {
            notifyPlayer(mc, "§eAlready saving a clip...");
            return;
        }
        QualityPreset preset = resolvePreset(config.replayQuality);
        List<byte[]> snapshot;
        synchronized (ringBuffer) {
            snapshot = new ArrayList<>(ringBuffer);
        }
        if (snapshot.size() < 8) {
            savingClip.set(false);
            notifyPlayer(mc, "§eNot enough frames buffered yet — play for a few seconds first.");
            return;
        }
        notifyPlayer(mc, "§bSaving last " + Math.max(1, snapshot.size() / preset.fps()) + "s clip...");
        ioExec.execute(() -> {
            try {
                exportJpegsToMp4(mc, snapshot, preset.fps(), "tempo-clip-" + LocalDateTime.now().format(TS_FMT) + ".mp4");
            } finally {
                savingClip.set(false);
            }
        });
    }

    private void exportJpegsToMp4(Minecraft mc, List<byte[]> jpegs, int fps, String filename) {
        try {
            Path outDir = MatchCardExporter.resolveExportDir(mc.gameDirectory.toPath(), config.pngExportDir);
            Files.createDirectories(outDir);
            Path outMp4 = outDir.resolve(filename);

            String ffmpegCmd = resolveFfmpeg();
            if (ffmpegCmd == null) {
                String aviName = filename.endsWith(".mp4")
                        ? filename.substring(0, filename.length() - 4) + ".avi"
                        : filename + ".avi";
                Path outAvi = outDir.resolve(aviName);
                writeMjpegAvi(outAvi, jpegs, Math.max(1, fps));
                notifyPlayer(mc, "§aSaved clip: §f" + outAvi.getFileName() + " §7(install ffmpeg for .mp4)");
                return;
            }

            ProcessBuilder pb = new ProcessBuilder(
                    ffmpegCmd, "-y", "-v", "error",
                    "-f", "image2pipe", "-vcodec", "mjpeg", "-framerate", String.valueOf(Math.max(1, fps)),
                    "-i", "-",
                    "-vf", "pad=ceil(iw/2)*2:ceil(ih/2)*2",
                    "-c:v", "libx264", "-preset", "veryfast", "-crf", "21",
                    "-pix_fmt", "yuv420p", "-movflags", "+faststart",
                    outMp4.toAbsolutePath().toString()
            );
            Process proc = pb.start();
            try (OutputStream os = proc.getOutputStream()) {
                for (byte[] frame : jpegs) {
                    os.write(frame);
                }
                os.flush();
            }
            int code = proc.waitFor();
            if (code == 0 && Files.exists(outMp4)) {
                notifyPlayer(mc, "§aSaved .mp4 clip: §f" + outMp4.getFileName());
            } else {
                notifyPlayer(mc, "§cClip export failed (ffmpeg exit " + code + ").");
            }
        } catch (Exception e) {
            LOGGER.warn("Failed to export clip: {}", e.getMessage());
            notifyPlayer(mc, "§cClip export failed: " + e.getMessage());
        }
    }

    private void pruneOldReplays() {
        try (var stream = Files.list(replaysDir)) {
            List<Path> files = stream
                    .filter(p -> p.getFileName().toString().endsWith(".tclip"))
                    .sorted(Comparator.comparingLong((Path p) -> p.toFile().lastModified()).reversed())
                    .toList();
            for (int i = MAX_SAVED_REPLAYS; i < files.size(); i++) {
                Files.deleteIfExists(files.get(i));
            }
        } catch (Exception ignored) {
        }
    }

    private void clearBuffers() {
        synchronized (ringBuffer) {
            ringBuffer.clear();
        }
        synchronized (activeMatchFrames) {
            activeMatchFrames.clear();
            activeMatchId = null;
        }
    }

    private static String sanitizeId(String id) {
        return id.replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    private static int pickSafeDownscale(int width, int height, int desired) {
        int target = Math.max(1, desired);
        for (int d = target; d >= 1; d--) {
            if (target % d == 0 && width % d == 0 && height % d == 0) {
                return d;
            }
        }
        return 1;
    }

    private static byte[] encodeJpeg(NativeImage img, float quality, int cpuDownscale) throws Exception {
        int srcW = img.getWidth();
        int srcH = img.getHeight();
        int[] argb = img.getPixels();
        int step = Math.max(1, cpuDownscale);
        BufferedImage bi;
        if (step <= 1) {
            bi = new BufferedImage(srcW, srcH, BufferedImage.TYPE_INT_RGB);
            bi.setRGB(0, 0, srcW, srcH, argb, 0, srcW);
        } else {
            int outW = Math.max(2, srcW / step);
            int outH = Math.max(2, srcH / step);
            int[] scaled = new int[outW * outH];
            for (int y = 0; y < outH; y++) {
                int srcRow = (y * step) * srcW;
                int dstRow = y * outW;
                for (int x = 0; x < outW; x++) {
                    scaled[dstRow + x] = argb[srcRow + (x * step)];
                }
            }
            bi = new BufferedImage(outW, outH, BufferedImage.TYPE_INT_RGB);
            bi.setRGB(0, 0, outW, outH, scaled, 0, outW);
        }

        ByteArrayOutputStream baos = new ByteArrayOutputStream(28672);
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
        if (!writers.hasNext()) return null;
        ImageWriter writer = writers.next();
        try (MemoryCacheImageOutputStream mcios = new MemoryCacheImageOutputStream(baos)) {
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(quality);
            writer.setOutput(mcios);
            writer.write(null, new IIOImage(bi, null, null), param);
        } finally {
            writer.dispose();
        }
        return baos.toByteArray();
    }

    private static void writeMjpegAvi(Path outAvi, List<byte[]> jpegs, int fps) throws Exception {
        if (jpegs == null || jpegs.isEmpty()) throw new IllegalArgumentException("No frames");
        BufferedImage first = ImageIO.read(new ByteArrayInputStream(jpegs.get(0)));
        if (first == null) throw new IllegalStateException("Could not decode first frame");
        int w = first.getWidth();
        int h = first.getHeight();
        int frameCount = jpegs.size();
        int usecPerFrame = Math.max(1, 1_000_000 / Math.max(1, fps));

        int maxFrameSize = 0;
        long moviDataSize = 4; // "movi"
        for (byte[] f : jpegs) {
            maxFrameSize = Math.max(maxFrameSize, f.length);
            int padded = (f.length + 1) & ~1;
            moviDataSize += 8L + padded;
        }

        // Build hdrl LIST in memory
        ByteArrayOutputStream hdrlBuf = new ByteArrayOutputStream(256);
        writeAscii(hdrlBuf, "hdrl");
        // avih (56 bytes)
        writeAscii(hdrlBuf, "avih");
        writeLeInt(hdrlBuf, 56);
        writeLeInt(hdrlBuf, usecPerFrame);
        writeLeInt(hdrlBuf, maxFrameSize * fps);
        writeLeInt(hdrlBuf, 0);
        writeLeInt(hdrlBuf, 0x10); // AVIF_HASINDEX
        writeLeInt(hdrlBuf, frameCount);
        writeLeInt(hdrlBuf, 0);
        writeLeInt(hdrlBuf, 1); // 1 stream
        writeLeInt(hdrlBuf, maxFrameSize);
        writeLeInt(hdrlBuf, w);
        writeLeInt(hdrlBuf, h);
        for (int i = 0; i < 4; i++) writeLeInt(hdrlBuf, 0);

        // strl LIST
        ByteArrayOutputStream strlBuf = new ByteArrayOutputStream(160);
        writeAscii(strlBuf, "strl");
        // strh (56 bytes)
        writeAscii(strlBuf, "strh");
        writeLeInt(strlBuf, 56);
        writeAscii(strlBuf, "vids");
        writeAscii(strlBuf, "MJPG");
        writeLeInt(strlBuf, 0);
        writeLeInt(strlBuf, 0);
        writeLeInt(strlBuf, 0);
        writeLeInt(strlBuf, 1);
        writeLeInt(strlBuf, fps);
        writeLeInt(strlBuf, 0);
        writeLeInt(strlBuf, frameCount);
        writeLeInt(strlBuf, maxFrameSize);
        writeLeInt(strlBuf, 0xFFFFFFFF);
        writeLeInt(strlBuf, 0);
        writeLeShort(strlBuf, 0);
        writeLeShort(strlBuf, 0);
        writeLeShort(strlBuf, w);
        writeLeShort(strlBuf, h);
        // strf (BITMAPINFOHEADER, 40 bytes)
        writeAscii(strlBuf, "strf");
        writeLeInt(strlBuf, 40);
        writeLeInt(strlBuf, 40);
        writeLeInt(strlBuf, w);
        writeLeInt(strlBuf, h);
        writeLeShort(strlBuf, 1);
        writeLeShort(strlBuf, 24);
        writeAscii(strlBuf, "MJPG");
        writeLeInt(strlBuf, w * h * 3);
        writeLeInt(strlBuf, 0);
        writeLeInt(strlBuf, 0);
        writeLeInt(strlBuf, 0);
        writeLeInt(strlBuf, 0);

        byte[] strlBytes = strlBuf.toByteArray();
        writeAscii(hdrlBuf, "LIST");
        writeLeInt(hdrlBuf, strlBytes.length);
        hdrlBuf.write(strlBytes);
        byte[] hdrlBytes = hdrlBuf.toByteArray();

        int idx1Size = frameCount * 16;
        long riffSize = 4L + (8L + hdrlBytes.length) + (8L + moviDataSize) + (8L + idx1Size);

        try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(outAvi))) {
            writeAscii(out, "RIFF");
            writeLeInt(out, (int) riffSize);
            writeAscii(out, "AVI ");

            writeAscii(out, "LIST");
            writeLeInt(out, hdrlBytes.length);
            out.write(hdrlBytes);

            writeAscii(out, "LIST");
            writeLeInt(out, (int) moviDataSize);
            writeAscii(out, "movi");

            int[] offsets = new int[frameCount];
            int curOffset = 4;
            for (int i = 0; i < frameCount; i++) {
                byte[] f = jpegs.get(i);
                offsets[i] = curOffset;
                writeAscii(out, "00dc");
                writeLeInt(out, f.length);
                out.write(f);
                if ((f.length & 1) == 1) out.write(0);
                curOffset += 8 + ((f.length + 1) & ~1);
            }

            writeAscii(out, "idx1");
            writeLeInt(out, idx1Size);
            for (int i = 0; i < frameCount; i++) {
                writeAscii(out, "00dc");
                writeLeInt(out, 0x10); // AVIIF_KEYFRAME
                writeLeInt(out, offsets[i]);
                writeLeInt(out, jpegs.get(i).length);
            }
        }
    }

    private static void writeAscii(OutputStream out, String s) throws Exception {
        for (int i = 0; i < s.length(); i++) out.write(s.charAt(i) & 0xFF);
    }

    private static void writeLeInt(OutputStream out, int v) throws Exception {
        out.write(v & 0xFF);
        out.write((v >>> 8) & 0xFF);
        out.write((v >>> 16) & 0xFF);
        out.write((v >>> 24) & 0xFF);
    }

    private static void writeLeShort(OutputStream out, int v) throws Exception {
        out.write(v & 0xFF);
        out.write((v >>> 8) & 0xFF);
    }

    private static String resolveFfmpeg() {
        for (String cand : new String[]{"ffmpeg", "/usr/bin/ffmpeg", "/usr/local/bin/ffmpeg", "/opt/homebrew/bin/ffmpeg"}) {
            try {
                Process p = new ProcessBuilder(cand, "-version").start();
                if (p.waitFor() == 0) return cand;
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private static void notifyPlayer(Minecraft mc, String msg) {
        if (mc == null) return;
        mc.execute(() -> {
            if (mc.player != null) {
                mc.player.displayClientMessage(Component.literal("§8[§cTempo§8] " + msg), false);
            }
        });
    }
}
