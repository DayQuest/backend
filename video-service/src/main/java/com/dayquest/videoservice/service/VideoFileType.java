package com.dayquest.videoservice.service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Optional;

/**
 * Video containers we accept, detected from the file's first bytes rather than
 * the client-supplied name or Content-Type (both are trivially forged).
 */
public enum VideoFileType {
    MP4(".mp4", "video/mp4"),
    MOV(".mov", "video/quicktime"),
    WEBM(".webm", "video/webm");

    private static final int HEADER_BYTES = 12;
    private static final byte[] EBML_MAGIC = {0x1A, 0x45, (byte) 0xDF, (byte) 0xA3};

    private final String extension;
    private final String contentType;

    VideoFileType(String extension, String contentType) {
        this.extension = extension;
        this.contentType = contentType;
    }

    public String extension() { return extension; }
    public String contentType() { return contentType; }

    /** Reads the first bytes of the stream (and closes it). */
    public static Optional<VideoFileType> sniff(InputStream in) throws IOException {
        try (in) {
            return sniff(in.readNBytes(HEADER_BYTES));
        }
    }

    /**
     * ISO base media (MP4/MOV/3GP, what phones record): bytes 4..7 are "ftyp",
     * the brand "qt  " marks QuickTime. WebM/Matroska start with the EBML magic.
     */
    public static Optional<VideoFileType> sniff(byte[] head) {
        if (head == null) {
            return Optional.empty();
        }
        if (head.length >= HEADER_BYTES
                && "ftyp".equals(new String(head, 4, 4, StandardCharsets.US_ASCII))) {
            String brand = new String(head, 8, 4, StandardCharsets.US_ASCII);
            return Optional.of("qt  ".equals(brand) ? MOV : MP4);
        }
        if (head.length >= EBML_MAGIC.length && Arrays.equals(Arrays.copyOf(head, EBML_MAGIC.length), EBML_MAGIC)) {
            return Optional.of(WEBM);
        }
        return Optional.empty();
    }
}
