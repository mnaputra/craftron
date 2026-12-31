package io.github.mnaputra.craftron.browser.media;

import io.github.mnaputra.craftron.browser.BrowserFrameBuffer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Iterator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NativeImageDecoderTest {

    @TempDir
    Path tempDir;

    @Test
    void decodesPngWithLetterboxAndPreservesRgbInFrameBuffer() throws IOException {
        Path png = tempDir.resolve("red.png");
        BufferedImage src = solidImage(100, 100, Color.RED);
        ImageIO.write(src, "png", png.toFile());

        NativeImageDecoder.DecodedImage decoded = NativeImageDecoder.decode(png, MediaType.PNG, 200, 100);
        assertEquals(200, decoded.width());
        assertEquals(100, decoded.height());
        assertFalse(decoded.isAnimated());

        int[] pixels = decoded.frames().getFirst().pixels();
        assertEquals(200 * 100, pixels.length);
        // Center pixel should be opaque red
        int center = pixels[50 * 200 + 100];
        assertEquals(0xFF, (center >>> 24) & 0xFF);
        assertTrue(((center >>> 16) & 0xFF) > 240);
        assertTrue(((center >>> 8) & 0xFF) < 15);
        assertTrue((center & 0xFF) < 15);
        // Left letterbox pixel should be dark background #0E1117
        assertEquals(0xFF0E1117, pixels[50 * 200 + 5]);

        // Verify BrowserFrameBuffer.updateFromBgraInts does not swap R and B channels
        BrowserFrameBuffer fb = new BrowserFrameBuffer(200, 100);
        fb.updateFromBgraInts(pixels, 200, 100);
        fb.readSnapshot((w, h, argb) -> {
            assertEquals(200, w);
            assertEquals(100, h);
            int fbCenter = argb[50 * 200 + 100];
            assertTrue(((fbCenter >>> 16) & 0xFF) > 240, "Expected red channel > 240, got " + Integer.toHexString(fbCenter));
            assertTrue((fbCenter & 0xFF) < 15, "Expected blue channel < 15, got " + Integer.toHexString(fbCenter));
        });
    }

    @Test
    void decodesJpegImage() throws IOException {
        Path jpg = tempDir.resolve("blue.jpg");
        BufferedImage src = solidImage(160, 90, new Color(20, 60, 220));
        ImageIO.write(src, "jpg", jpg.toFile());

        NativeImageDecoder.DecodedImage decoded = NativeImageDecoder.decode(jpg, MediaType.JPEG, 160, 90);
        assertEquals(160, decoded.width());
        assertEquals(90, decoded.height());
        assertFalse(decoded.isAnimated());
        int center = decoded.frames().getFirst().pixels()[45 * 160 + 80];
        assertEquals(0xFF, (center >>> 24) & 0xFF);
        assertTrue((center & 0xFF) > 190);
        assertTrue(((center >>> 16) & 0xFF) < 50);
    }

    @Test
    void decodesTwoFrameAnimatedGifWithDelays() throws IOException {
        Path gif = tempDir.resolve("anim.gif");
        writeTwoFrameGif(gif, solidImage(64, 64, Color.RED), solidImage(64, 64, Color.GREEN), 12);

        NativeImageDecoder.DecodedImage decoded = NativeImageDecoder.decode(gif, MediaType.GIF, 128, 64);
        assertEquals(128, decoded.width());
        assertEquals(64, decoded.height());
        assertTrue(decoded.isAnimated());
        assertEquals(2, decoded.frames().size());
        assertEquals(120, decoded.frames().get(0).delayMs());
        assertEquals(120, decoded.frames().get(1).delayMs());

        int f0 = decoded.frames().get(0).pixels()[32 * 128 + 64];
        int f1 = decoded.frames().get(1).pixels()[32 * 128 + 64];
        assertTrue(((f0 >>> 16) & 0xFF) > 200);
        assertTrue(((f1 >>> 8) & 0xFF) > 200);
    }

    @Test
    void rendersOpaqueStatusCard() {
        int[] card = NativeImageDecoder.renderStatusCard(
                320, 180, "VIDEO (7A.4)", "Video signage: melaedit", "Native video playback arrives in Phase 7A.4");
        assertEquals(320 * 180, card.length);
        for (int p : card) {
            assertEquals(0xFF, (p >>> 24) & 0xFF);
        }
    }

    private static BufferedImage solidImage(int w, int h, Color color) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(color);
        g.fillRect(0, 0, w, h);
        g.dispose();
        return img;
    }

    private static void writeTwoFrameGif(Path output, BufferedImage frame1, BufferedImage frame2, int delayCentiseconds)
            throws IOException {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("gif");
        assertTrue(writers.hasNext(), "GIF writer must be available");
        ImageWriter writer = writers.next();
        try (ImageOutputStream ios = ImageIO.createImageOutputStream(output.toFile())) {
            writer.setOutput(ios);
            ImageWriteParam param = writer.getDefaultWriteParam();
            writer.prepareWriteSequence(null);
            for (BufferedImage frame : new BufferedImage[]{frame1, frame2}) {
                ImageTypeSpecifier spec = ImageTypeSpecifier.createFromBufferedImageType(frame.getType());
                IIOMetadata metadata = writer.getDefaultImageMetadata(spec, param);
                String format = metadata.getNativeMetadataFormatName();
                IIOMetadataNode root = (IIOMetadataNode) metadata.getAsTree(format);
                IIOMetadataNode gce = findOrCreateChild(root, "GraphicControlExtension");
                gce.setAttribute("disposalMethod", "none");
                gce.setAttribute("userInputFlag", "FALSE");
                gce.setAttribute("transparentColorFlag", "FALSE");
                gce.setAttribute("delayTime", Integer.toString(delayCentiseconds));
                gce.setAttribute("transparentColorIndex", "0");
                metadata.setFromTree(format, root);
                writer.writeToSequence(new IIOImage(frame, null, metadata), param);
            }
            writer.endWriteSequence();
        } finally {
            writer.dispose();
        }
    }

    private static IIOMetadataNode findOrCreateChild(IIOMetadataNode parent, String name) {
        for (int i = 0; i < parent.getLength(); i++) {
            if (parent.item(i).getNodeName().equalsIgnoreCase(name)) {
                return (IIOMetadataNode) parent.item(i);
            }
        }
        IIOMetadataNode node = new IIOMetadataNode(name);
        parent.appendChild(node);
        return node;
    }
}
