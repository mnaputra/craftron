package io.github.mnaputra.craftron.browser.media;

import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.stream.ImageInputStream;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Pure-Java decoder for PNG, JPEG, and multi-frame Animated GIF signage images, producing opaque
 * packed {@code 0xFFRRGGBB} pixel arrays compatible with {@code BrowserFrameBuffer.updateFromBgraInts}.
 */
public final class NativeImageDecoder {
    public static final int MAX_WIDTH = 1920;
    public static final int MAX_HEIGHT = 1080;
    public static final int MAX_GIF_FRAMES = 300;
    private static final int DEFAULT_GIF_DELAY_MS = 100;
    private static final int MIN_GIF_DELAY_MS = 20;
    private static final int BACKGROUND_ARGB = 0xFF0E1117;
    private static final Color BACKGROUND_COLOR = new Color(0x0E, 0x11, 0x17);
    private static final Color BORDER_COLOR = new Color(0x28, 0x31, 0x42);
    private static final Color BADGE_BG_COLOR = new Color(0x1F, 0x6F, 0xEB);
    private static final Color TEXT_PRIMARY = new Color(0xF0, 0xF4, 0xF8);
    private static final Color TEXT_SECONDARY = new Color(0x94, 0xA3, 0xB8);

    public record Frame(int[] pixels, int delayMs) {
        public Frame {
            delayMs = Math.max(MIN_GIF_DELAY_MS, delayMs);
        }
    }

    public record DecodedImage(int width, int height, List<Frame> frames) {
        public DecodedImage {
            frames = List.copyOf(frames);
            if (frames.isEmpty()) {
                throw new IllegalArgumentException("DecodedImage must contain at least one frame");
            }
        }

        public boolean isAnimated() {
            return frames.size() > 1;
        }
    }

    private NativeImageDecoder() {}

    public static DecodedImage decode(Path file, MediaType type, int targetWidth, int targetHeight) throws IOException {
        int outW = Math.clamp(targetWidth, 1, MAX_WIDTH);
        int outH = Math.clamp(targetHeight, 1, MAX_HEIGHT);
        if (type == MediaType.GIF) {
            return decodeGif(file, outW, outH);
        }
        BufferedImage image = ImageIO.read(file.toFile());
        if (image == null) {
            throw new IOException("Unsupported or unreadable image format: " + type);
        }
        int[] pixels = scaleLetterbox(image, outW, outH);
        return new DecodedImage(outW, outH, List.of(new Frame(pixels, DEFAULT_GIF_DELAY_MS)));
    }

    private static DecodedImage decodeGif(Path file, int outW, int outH) throws IOException {
        Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("gif");
        if (!readers.hasNext()) {
            throw new IOException("No GIF ImageReader available in this JDK runtime");
        }
        ImageReader reader = readers.next();
        try (ImageInputStream iis = ImageIO.createImageInputStream(file.toFile())) {
            if (iis == null) {
                throw new IOException("Could not open GIF stream: " + file);
            }
            reader.setInput(iis, false, false);
            int numFrames = Math.min(reader.getNumImages(true), MAX_GIF_FRAMES);
            if (numFrames <= 0) {
                throw new IOException("GIF contains no frames");
            }

            int[] logicalSize = readGifLogicalScreenSize(reader.getStreamMetadata());
            BufferedImage firstImg = reader.read(0);
            int canvasW = logicalSize != null && logicalSize[0] > 0 ? logicalSize[0] : firstImg.getWidth();
            int canvasH = logicalSize != null && logicalSize[1] > 0 ? logicalSize[1] : firstImg.getHeight();
            canvasW = Math.max(1, canvasW);
            canvasH = Math.max(1, canvasH);

            BufferedImage canvas = new BufferedImage(canvasW, canvasH, BufferedImage.TYPE_INT_ARGB);
            BufferedImage previousCanvas = null;
            List<Frame> frames = new ArrayList<>(numFrames);

            for (int i = 0; i < numFrames; i++) {
                BufferedImage frameImg = (i == 0) ? firstImg : reader.read(i);
                GifFrameMeta meta = readGifFrameMeta(reader.getImageMetadata(i));

                if ("restoreToPrevious".equals(meta.disposalMethod)) {
                    previousCanvas = copyImage(canvas);
                }

                Graphics2D g = canvas.createGraphics();
                g.drawImage(frameImg, meta.left, meta.top, null);
                g.dispose();

                int[] pixels = scaleLetterbox(canvas, outW, outH);
                frames.add(new Frame(pixels, meta.delayMs));

                if ("restoreToBackgroundColor".equals(meta.disposalMethod)) {
                    Graphics2D cg = canvas.createGraphics();
                    cg.setBackground(new Color(0, 0, 0, 0));
                    int w = meta.width > 0 ? meta.width : frameImg.getWidth();
                    int h = meta.height > 0 ? meta.height : frameImg.getHeight();
                    cg.clearRect(meta.left, meta.top, w, h);
                    cg.dispose();
                } else if ("restoreToPrevious".equals(meta.disposalMethod) && previousCanvas != null) {
                    Graphics2D cg = canvas.createGraphics();
                    cg.setBackground(new Color(0, 0, 0, 0));
                    cg.clearRect(0, 0, canvasW, canvasH);
                    cg.drawImage(previousCanvas, 0, 0, null);
                    cg.dispose();
                }
            }
            return new DecodedImage(outW, outH, frames);
        } finally {
            reader.dispose();
        }
    }

    private static int[] scaleLetterbox(BufferedImage src, int outW, int outH) {
        BufferedImage dst = new BufferedImage(outW, outH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = dst.createGraphics();
        g.setColor(BACKGROUND_COLOR);
        g.fillRect(0, 0, outW, outH);

        int srcW = Math.max(1, src.getWidth());
        int srcH = Math.max(1, src.getHeight());
        double scale = Math.min((double) outW / srcW, (double) outH / srcH);
        int drawW = Math.max(1, (int) Math.round(srcW * scale));
        int drawH = Math.max(1, (int) Math.round(srcH * scale));
        int drawX = (outW - drawW) / 2;
        int drawY = (outH - drawH) / 2;

        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(src, drawX, drawY, drawW, drawH, null);
        g.dispose();

        int[] pixels = ((DataBufferInt) dst.getRaster().getDataBuffer()).getData();
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = pixels[i] | 0xFF000000;
        }
        return pixels;
    }

    /**
     * Renders a dark signage status card into packed opaque {@code 0xFFRRGGBB} pixels.
     */
    public static int[] renderStatusCard(int width, int height, String badge, String title, String subtitle) {
        int outW = Math.clamp(width, 64, MAX_WIDTH);
        int outH = Math.clamp(height, 48, MAX_HEIGHT);
        BufferedImage img = new BufferedImage(outW, outH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

        g.setColor(BACKGROUND_COLOR);
        g.fillRect(0, 0, outW, outH);

        int margin = Math.max(4, Math.min(outW, outH) / 24);
        g.setColor(BORDER_COLOR);
        g.drawRoundRect(margin, margin, outW - margin * 2 - 1, outH - margin * 2 - 1, margin * 2, margin * 2);

        int baseFont = Math.max(10, Math.min(outW, outH) / 14);
        int centerX = outW / 2;
        int centerY = outH / 2;

        if (badge != null && !badge.isBlank()) {
            Font badgeFont = new Font(Font.SANS_SERIF, Font.BOLD, Math.max(9, (int) (baseFont * 0.72)));
            g.setFont(badgeFont);
            FontMetrics bfm = g.getFontMetrics();
            int bw = bfm.stringWidth(badge) + baseFont;
            int bh = bfm.getHeight() + Math.max(4, baseFont / 3);
            int bx = centerX - bw / 2;
            int by = centerY - (int) (baseFont * 2.4);
            g.setColor(BADGE_BG_COLOR);
            g.fillRoundRect(bx, by, bw, bh, bh, bh);
            g.setColor(Color.WHITE);
            g.drawString(badge, centerX - bfm.stringWidth(badge) / 2, by + (bh - bfm.getHeight()) / 2 + bfm.getAscent());
        }

        if (title != null && !title.isBlank()) {
            Font titleFont = new Font(Font.SANS_SERIF, Font.BOLD, Math.max(11, baseFont));
            g.setFont(titleFont);
            FontMetrics tfm = g.getFontMetrics();
            String fitted = truncate(title, tfm, outW - margin * 6);
            g.setColor(TEXT_PRIMARY);
            g.drawString(fitted, centerX - tfm.stringWidth(fitted) / 2, centerY + tfm.getAscent() / 3);
        }

        if (subtitle != null && !subtitle.isBlank()) {
            Font subFont = new Font(Font.SANS_SERIF, Font.PLAIN, Math.max(9, (int) (baseFont * 0.68)));
            g.setFont(subFont);
            FontMetrics sfm = g.getFontMetrics();
            String fitted = truncate(subtitle, sfm, outW - margin * 6);
            g.setColor(TEXT_SECONDARY);
            g.drawString(fitted, centerX - sfm.stringWidth(fitted) / 2, centerY + (int) (baseFont * 1.45));
        }

        g.dispose();
        int[] pixels = ((DataBufferInt) img.getRaster().getDataBuffer()).getData();
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = pixels[i] | 0xFF000000;
        }
        return pixels;
    }

    private static String truncate(String text, FontMetrics fm, int maxWidth) {
        if (maxWidth <= 0 || fm.stringWidth(text) <= maxWidth) {
            return text;
        }
        String ellipsis = "...";
        int target = text.length();
        while (target > 0 && fm.stringWidth(text.substring(0, target) + ellipsis) > maxWidth) {
            target--;
        }
        return target == 0 ? "" : text.substring(0, target) + ellipsis;
    }

    private static BufferedImage copyImage(BufferedImage source) {
        BufferedImage copy = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = copy.createGraphics();
        g.drawImage(source, 0, 0, null);
        g.dispose();
        return copy;
    }

    private record GifFrameMeta(int left, int top, int width, int height, int delayMs, String disposalMethod) {}

    private static int[] readGifLogicalScreenSize(IIOMetadata metadata) {
        if (metadata == null) {
            return null;
        }
        try {
            Node root = metadata.getAsTree("javax_imageio_gif_stream_1.0");
            for (Node node = root.getFirstChild(); node != null; node = node.getNextSibling()) {
                if ("LogicalScreenDescriptor".equals(node.getNodeName())) {
                    NamedNodeMap attrs = node.getAttributes();
                    int w = parseAttrInt(attrs, "logicalScreenWidth", 0);
                    int h = parseAttrInt(attrs, "logicalScreenHeight", 0);
                    return new int[]{w, h};
                }
            }
        } catch (IllegalArgumentException ignored) {
            return null;
        }
        return null;
    }

    private static GifFrameMeta readGifFrameMeta(IIOMetadata metadata) {
        int left = 0;
        int top = 0;
        int width = 0;
        int height = 0;
        int delayMs = DEFAULT_GIF_DELAY_MS;
        String disposal = "none";
        if (metadata == null) {
            return new GifFrameMeta(left, top, width, height, delayMs, disposal);
        }
        try {
            Node root = metadata.getAsTree("javax_imageio_gif_image_1.0");
            for (Node node = root.getFirstChild(); node != null; node = node.getNextSibling()) {
                if ("ImageDescriptor".equals(node.getNodeName())) {
                    NamedNodeMap attrs = node.getAttributes();
                    left = parseAttrInt(attrs, "imageLeftPosition", 0);
                    top = parseAttrInt(attrs, "imageTopPosition", 0);
                    width = parseAttrInt(attrs, "imageWidth", 0);
                    height = parseAttrInt(attrs, "imageHeight", 0);
                } else if ("GraphicControlExtension".equals(node.getNodeName())) {
                    NamedNodeMap attrs = node.getAttributes();
                    int centiseconds = parseAttrInt(attrs, "delayTime", 0);
                    delayMs = centiseconds > 0 ? Math.max(MIN_GIF_DELAY_MS, centiseconds * 10) : DEFAULT_GIF_DELAY_MS;
                    Node disposalNode = attrs.getNamedItem("disposalMethod");
                    if (disposalNode != null && disposalNode.getNodeValue() != null) {
                        disposal = disposalNode.getNodeValue();
                    }
                }
            }
        } catch (IllegalArgumentException ignored) {
            // Fall back to defaults
        }
        return new GifFrameMeta(left, top, width, height, delayMs, disposal);
    }

    private static int parseAttrInt(NamedNodeMap attrs, String name, int fallback) {
        if (attrs == null) {
            return fallback;
        }
        Node item = attrs.getNamedItem(name);
        if (item == null || item.getNodeValue() == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(item.getNodeValue());
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }
}
