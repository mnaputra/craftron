package io.github.mnaputra.craftron.browser.media;

import java.util.Objects;

/**
 * Immutable metadata record for a stored server media asset.
 */
public record MediaAsset(
        String id,
        String sha256,
        String mimeType,
        String extension,
        long sizeBytes,
        long uploadedAtMs,
        String uploadedBy
) {
    public MediaAsset {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(sha256, "sha256");
        Objects.requireNonNull(mimeType, "mimeType");
        Objects.requireNonNull(extension, "extension");
        uploadedBy = uploadedBy == null ? "" : uploadedBy;
    }

    public String fileName() {
        return id + "." + extension;
    }
}
