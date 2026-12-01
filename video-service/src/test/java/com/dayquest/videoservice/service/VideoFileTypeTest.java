package com.dayquest.videoservice.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

@DisplayName("VideoFileType sniffing")
class VideoFileTypeTest {

    private static byte[] ftyp(String brand) {
        byte[] head = {0, 0, 0, 0x20, 'f', 't', 'y', 'p', 0, 0, 0, 0};
        for (int i = 0; i < 4; i++) {
            head[8 + i] = (byte) brand.charAt(i);
        }
        return head;
    }

    @Test
    void detectsMp4Brands() {
        assertEquals(Optional.of(VideoFileType.MP4), VideoFileType.sniff(ftyp("isom")));
        assertEquals(Optional.of(VideoFileType.MP4), VideoFileType.sniff(ftyp("mp42")));
        assertEquals(Optional.of(VideoFileType.MP4), VideoFileType.sniff(ftyp("3gp5")));
    }

    @Test
    void detectsQuickTime() {
        assertEquals(Optional.of(VideoFileType.MOV), VideoFileType.sniff(ftyp("qt  ")));
    }

    @Test
    void detectsWebm() {
        assertEquals(Optional.of(VideoFileType.WEBM),
                VideoFileType.sniff(new byte[]{0x1A, 0x45, (byte) 0xDF, (byte) 0xA3, 1, 2, 3, 4, 5, 6, 7, 8}));
    }

    @Test
    void rejectsEverythingElse() {
        assertEquals(Optional.empty(), VideoFileType.sniff("GIF89a......".getBytes()));
        assertEquals(Optional.empty(), VideoFileType.sniff(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF}));
        assertEquals(Optional.empty(), VideoFileType.sniff(new byte[0]));
        assertEquals(Optional.empty(), VideoFileType.sniff((byte[]) null));
    }
}
