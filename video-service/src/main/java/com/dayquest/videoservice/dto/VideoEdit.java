package com.dayquest.videoservice.dto;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * What the user did in the app's cut editor: which parts of the upload to keep
 * (seconds, in order) and whether to drop the sound. It travels to the CDN
 * transcode worker as user metadata on the raw object, which cuts the video
 * with ffmpeg ("edit-segments" / "edit-mute").
 */
public record VideoEdit(List<Segment> segments, boolean mute) {

    public record Segment(double start, double end) {
    }

    /** Shorter than this is not a real clip; matches the CDN worker's floor. */
    public static final double MIN_SEGMENT_SECONDS = 0.5;
    /** Bounds the ffmpeg filter graph one upload can ask for; matches the worker. */
    public static final int MAX_SEGMENTS = 20;

    public static final String META_SEGMENTS = "edit-segments";
    public static final String META_MUTE = "edit-mute";

    public VideoEdit {
        segments = List.copyOf(segments);
    }

    /**
     * Validates the optional request params. {@code segments} is "0-2.5,4-9";
     * the older {@code trimStart}/{@code trimEnd} pair is accepted as one segment.
     *
     * @return null when the client sent no edit at all
     * @throws IllegalArgumentException when the cut is malformed or unusable
     */
    public static VideoEdit of(String segments, Double trimStart, Double trimEnd, Boolean mute) {
        List<Segment> parsed;
        if (segments != null && !segments.isBlank()) {
            parsed = parseSegments(segments);
        } else if (trimStart != null || trimEnd != null) {
            if (trimStart == null || trimEnd == null) {
                throw new IllegalArgumentException("trimStart and trimEnd must be sent together");
            }
            parsed = List.of(new Segment(trimStart, trimEnd));
        } else {
            parsed = List.of();
        }
        validate(parsed);

        boolean muted = Boolean.TRUE.equals(mute);
        if (parsed.isEmpty() && !muted) {
            return null;
        }
        return new VideoEdit(parsed, muted);
    }

    private static List<Segment> parseSegments(String raw) {
        String[] parts = raw.split(",");
        if (parts.length > MAX_SEGMENTS) {
            throw new IllegalArgumentException("At most " + MAX_SEGMENTS + " segments");
        }
        List<Segment> out = new ArrayList<>(parts.length);
        for (String part : parts) {
            String p = part.trim();
            int dash = p.indexOf('-', 1); // skip a leading sign so "-1-4" fails validation, not parsing
            if (dash < 0) {
                throw new IllegalArgumentException("Segment must look like start-end: " + p);
            }
            try {
                out.add(new Segment(Double.parseDouble(p.substring(0, dash)), Double.parseDouble(p.substring(dash + 1))));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Segment must look like start-end: " + p);
            }
        }
        return out;
    }

    private static void validate(List<Segment> segments) {
        double prevEnd = 0;
        for (int i = 0; i < segments.size(); i++) {
            Segment s = segments.get(i);
            if (!Double.isFinite(s.start()) || !Double.isFinite(s.end()) || s.start() < 0
                    || s.end() - s.start() < MIN_SEGMENT_SECONDS) {
                throw new IllegalArgumentException(
                        "Each segment must start at 0 or later and keep at least " + MIN_SEGMENT_SECONDS + " seconds");
            }
            if (i > 0 && s.start() < prevEnd) {
                throw new IllegalArgumentException("Segments must be in order and must not overlap");
            }
            prevEnd = s.end();
        }
    }

    /** S3 user metadata for the raw upload. */
    public Map<String, String> toMetadata() {
        Map<String, String> meta = new HashMap<>();
        if (!segments.isEmpty()) {
            meta.put(META_SEGMENTS, segments.stream()
                    .map(s -> String.format(Locale.ROOT, "%.3f-%.3f", s.start(), s.end()))
                    .collect(Collectors.joining(",")));
        }
        if (mute) {
            meta.put(META_MUTE, "true");
        }
        return meta;
    }
}
