package io.github.mnaputra.craftron.browser.media;

import java.util.Optional;

/**
 * Supported billboard/signage media formats identified strictly by magic bytes rather than file extension.
 */
public enum MediaType {
    PNG("image/png", "png", true),
    JPEG("image/jpeg", "jpg", true),
    GIF("image/gif", "gif", true),
    WEBP("image/webp", "webp", true),
    MP4("video/mp4", "mp4", false),
    WEBM("video/webm", "webm", false);

    public static final int HEADER_BYTES_NEEDED = 16;

    private static final byte[] PNG_SIG = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
    private static final byte[] JPEG_SIG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] GIF87_SIG = {'G', 'I', 'F', '8', '7', 'a'};
    private static final byte[] GIF89_SIG = {'G', 'I', 'F', '8', '9', 'a'};
    private static final byte[] RIFF_SIG = {'R', 'I', 'F', 'F'};
    private static final byte[] WEBP_SIG = {'W', 'E', 'B', 'P'};
    private static final byte[] FTYP_SIG = {'f', 't', 'y', 'p'};
    private static final byte[] EBML_SIG = {0x1A, 0x45, (byte) 0xDF, (byte) 0xA3};

    private final String mimeType;
    private final String extension;
    private final boolean image;

    MediaType(String mimeType, String extension, boolean image) {
        this.mimeType = mimeType;
        this.extension = extension;
        this.image = image;
    }

    public String mimeType() {
        return mimeType;
    }

    public String extension() {
        return extension;
    }

    public boolean isImage() {
        return image;
    }

    public boolean isVideo() {
        return !image;
    }

    public static Optional<MediaType> detect(byte[] header, int len) {
        if (header == null || len <= 0) {
            return Optional.empty();
        }
        if (matchesAt(header, len, 0, PNG_SIG)) {
            return Optional.of(PNG);
        }
        if (matchesAt(header, len, 0, JPEG_SIG)) {
            return Optional.of(JPEG);
        }
        if (matchesAt(header, len, 0, GIF87_SIG) || matchesAt(header, len, 0, GIF89_SIG)) {
            return Optional.of(GIF);
        }
        if (matchesAt(header, len, 0, RIFF_SIG) && matchesAt(header, len, 8, WEBP_SIG)) {
            return Optional.of(WEBP);
        }
        if (matchesAt(header, len, 4, FTYP_SIG)) {
            return Optional.of(MP4);
        }
        if (matchesAt(header, len, 0, EBML_SIG)) {
            return Optional.of(WEBM);
        }
        return Optional.empty();
    }

    public static Optional<MediaType> fromMimeType(String mimeType) {
        if (mimeType == null) {
            return Optional.empty();
        }
        String normalized = mimeType.trim().toLowerCase(java.util.Locale.ROOT);
        for (MediaType type : values()) {
            if (type.mimeType.equals(normalized)) {
                return Optional.of(type);
            }
        }
        return Optional.empty();
    }

    private static boolean matchesAt(byte[] data, int len, int offset, byte[] signature) {
        if (offset < 0 || len < offset + signature.length || data.length < offset + signature.length) {
            return false;
        }
        for (int i = 0; i < signature.length; i++) {
            if (data[offset + i] != signature[i]) {
                return false;
            }
        }
        return true;
    }
}
