package io.github.mnaputra.craftron.browser.stream;

import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.DecoderConfig;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.Frame;
import io.github.mnaputra.craftron.browser.stream.StreamFrameCodec.VideoChunk;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KeyframeRingBufferTest {

    private static VideoChunk video(int seq, int baseIndex, boolean keyframe, int layer) {
        return new VideoChunk(seq, baseIndex, seq * 33_333L, keyframe, layer, 1280, 720, new byte[]{1, 2});
    }

    @Test
    void snapshotStartsAtLatestKeyframeWithConfig() {
        KeyframeRingBuffer ring = new KeyframeRingBuffer();
        ring.onConfig(new DecoderConfig("{\"codec\":\"vp8\"}"));
        ring.onVideo(video(1, 1, true, 0));
        ring.onVideo(video(2, 1, false, 1));
        ring.onVideo(video(3, 2, true, 0));
        ring.onVideo(video(4, 2, false, 1));

        List<Frame> snap = ring.snapshotForNewViewer();
        assertEquals(3, snap.size());
        assertTrue(snap.get(0) instanceof DecoderConfig);
        assertEquals(3, ((VideoChunk) snap.get(1)).sequence());
        assertEquals(4, ((VideoChunk) snap.get(2)).sequence());
    }

    @Test
    void dropsUpperTemporalLayerBeforeHardDroppingToNextKeyframe() {
        ArrayDeque<Frame> queue = new ArrayDeque<>();
        queue.add(video(1, 1, true, 0));
        queue.add(video(2, 1, false, 1));
        queue.add(video(3, 2, false, 0));
        queue.add(video(4, 2, false, 1));

        // Soft limit 4: incoming upper-layer frame is dropped cleanly without hard drop
        boolean hardDrop1 = KeyframeRingBuffer.offerToViewerQueue(queue, video(5, 2, false, 1), 4, 6);
        assertFalse(hardDrop1);
        assertEquals(4, queue.size());

        // Incoming base-layer frame purges queued upper-layer frames first, keeping base layers intact
        boolean hardDrop2 = KeyframeRingBuffer.offerToViewerQueue(queue, video(6, 3, false, 0), 4, 6);
        assertFalse(hardDrop2);
        assertTrue(queue.stream().allMatch(f -> ((VideoChunk) f).temporalLayer() == 0));
        assertEquals(3, queue.size());

        // Push past hard limit with base-layer frames -> hard drop requests keyframe
        queue.add(video(7, 4, false, 0));
        queue.add(video(8, 5, false, 0));
        queue.add(video(9, 6, false, 0));
        boolean hardDrop3 = KeyframeRingBuffer.offerToViewerQueue(queue, video(10, 7, false, 0), 4, 6);
        assertTrue(hardDrop3);
        assertTrue(queue.isEmpty());

        // Keyframe always resumes cleanly
        boolean hardDrop4 = KeyframeRingBuffer.offerToViewerQueue(queue, video(11, 8, true, 0), 4, 6);
        assertFalse(hardDrop4);
        assertEquals(1, queue.size());
    }

    @Test
    void keyframeGateToleratesDroppedUpperLayerButResyncsOnMissingBaseLayer() {
        KeyframeGate gate = new KeyframeGate();
        assertFalse(gate.accept(false, 0, 1));
        assertTrue(gate.accept(true, 0, 1));
        // Upper layer dropped, next base layer (2) still decodes cleanly
        assertTrue(gate.accept(false, 0, 2));
        assertTrue(gate.accept(false, 1, 2));
        // Missing base layer 3 -> gate unsyncs until next keyframe
        assertFalse(gate.accept(false, 0, 4));
        assertFalse(gate.isSynced());
        assertTrue(gate.accept(true, 0, 5));
        assertTrue(gate.isSynced());
    }
}
