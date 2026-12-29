package io.github.mnaputra.craftron.browser.stream;

import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.DecoderConfig;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.Frame;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.VideoChunk;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Per-screen keyframe-aligned ring buffer and viewer backpressure helper for {@code StreamRelayServer}.
 * <p>
 * Keeps the latest {@link DecoderConfig} and the current GOP starting from the most recent VP8 keyframe so newly
 * joining viewers can begin decoding immediately. Under viewer queue congestion, drops upper temporal-layer frames
 * ({@code layer > 0}) first to preserve smooth playback ({@code L1T2}), and only drops back to the next keyframe if
 * the viewer still cannot keep up.
 */
public final class KeyframeRingBuffer {
    public static final int DEFAULT_MAX_GOP_FRAMES = 90;
    public static final int SOFT_DROP_THRESHOLD = 12;
    public static final int HARD_DROP_THRESHOLD = 24;

    private final int maxGopFrames;
    private DecoderConfig latestConfig;
    private final ArrayDeque<VideoChunk> currentGop = new ArrayDeque<>();

    public KeyframeRingBuffer() {
        this(DEFAULT_MAX_GOP_FRAMES);
    }

    public KeyframeRingBuffer(int maxGopFrames) {
        this.maxGopFrames = Math.max(2, maxGopFrames);
    }

    public synchronized void onConfig(DecoderConfig config) {
        this.latestConfig = config;
    }

    public synchronized void onVideo(VideoChunk chunk) {
        if (chunk.keyframe()) {
            currentGop.clear();
        }
        if (currentGop.size() >= maxGopFrames) {
            // GOP grew past bound without a keyframe: drop oldest upper-layer frames first, else oldest
            if (!dropOneUpperLayer(currentGop)) {
                currentGop.pollFirst();
            }
        }
        currentGop.addLast(chunk);
    }

    public synchronized DecoderConfig latestConfig() {
        return latestConfig;
    }

    /**
     * Returns the latest decoder config (if any) followed by all frames from the most recent keyframe forward.
     */
    public synchronized List<Frame> snapshotForNewViewer() {
        List<Frame> snapshot = new ArrayList<>(currentGop.size() + 1);
        if (latestConfig != null) {
            snapshot.add(latestConfig);
        }
        snapshot.addAll(currentGop);
        return snapshot;
    }

    public synchronized void clear() {
        latestConfig = null;
        currentGop.clear();
    }

    /**
     * Enqueues a frame into a viewer's outbound queue with two-stage backpressure:
     * <ol>
     *     <li>If queue length >= {@link #SOFT_DROP_THRESHOLD}, drop upper temporal-layer video frames first
     *     (including incoming {@code layer > 0} frames) so base-layer playback continues smoothly.</li>
     *     <li>If queue length still >= {@link #HARD_DROP_THRESHOLD}, clear queued video frames so the viewer jumps
     *     cleanly to the next keyframe without stalling the relay or host.</li>
     * </ol>
     *
     * @return {@code true} if a hard video drop occurred (caller may request a keyframe from the host)
     */
    public static boolean offerToViewerQueue(ArrayDeque<Frame> queue, Frame incoming, int softLimit, int hardLimit) {
        if (incoming instanceof VideoChunk video) {
            if (queue.size() >= softLimit && !video.keyframe() && video.temporalLayer() > 0) {
                return false;
            }
            if (queue.size() >= softLimit) {
                dropUpperLayerVideo(queue);
            }
            if (queue.size() >= hardLimit) {
                queue.removeIf(f -> f instanceof VideoChunk);
                if (video.keyframe()) {
                    queue.addLast(video);
                    return false;
                }
                return true;
            }
            queue.addLast(video);
            return false;
        }
        if (queue.size() >= hardLimit * 2) {
            // Keep latest audio/config bounded too
            queue.pollFirst();
        }
        queue.addLast(incoming);
        return false;
    }

    private static boolean dropOneUpperLayer(ArrayDeque<VideoChunk> deque) {
        Iterator<VideoChunk> it = deque.iterator();
        while (it.hasNext()) {
            VideoChunk v = it.next();
            if (!v.keyframe() && v.temporalLayer() > 0) {
                it.remove();
                return true;
            }
        }
        return false;
    }

    private static void dropUpperLayerVideo(ArrayDeque<Frame> deque) {
        deque.removeIf(f -> f instanceof VideoChunk v && !v.keyframe() && v.temporalLayer() > 0);
    }
}
