package com.yeyamo_mobile.api.media_service.application.thumbnail;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.media_service.domain.model.MediaType;

/**
 * Covers the retry at offset 0, which is what makes a clip shorter than one
 * second usable: the first pass seeks to 00:00:01 and produces nothing.
 *
 * <p>ffmpeg is not invoked. {@code newProcess} is overridden, so the test runs
 * identically on a machine without ffmpeg installed and in CI.</p>
 */
class VideoThumbnailStrategyTests {

    private static final byte[] JPEG = { (byte) 0xFF, (byte) 0xD8, 1, 2, 3 };

    /** Records the seek offsets ffmpeg was asked for, and fakes its effects. */
    private static final class ScriptedStrategy extends VideoThumbnailStrategy {
        private final List<String> seeks = new ArrayList<>();
        private final List<String> offsetsThatProduceAFrame;

        private ScriptedStrategy(String... offsetsThatProduceAFrame) {
            super("ffmpeg-not-installed", 20L);
            this.offsetsThatProduceAFrame = List.of(offsetsThatProduceAFrame);
        }

        @Override
        Process newProcess(List<String> command) throws IOException {
            String seek = command.get(command.indexOf("-ss") + 1);
            seeks.add(seek);
            Path output = Path.of(command.get(command.size() - 1));
            if (offsetsThatProduceAFrame.contains(seek)) {
                Files.write(output, JPEG);
            } else {
                // ffmpeg exits 0 but writes nothing when the seek is past the end.
                Files.write(output, new byte[0]);
            }
            return new FakeProcess();
        }
    }

    /** Minimal Process: exit 0, empty stderr. */
    private static final class FakeProcess extends Process {
        @Override public java.io.OutputStream getOutputStream() { return java.io.OutputStream.nullOutputStream(); }
        @Override public java.io.InputStream getInputStream() { return new ByteArrayInputStream(new byte[0]); }
        @Override public java.io.InputStream getErrorStream() { return new ByteArrayInputStream(new byte[0]); }
        @Override public int waitFor() { return 0; }
        @Override public boolean waitFor(long timeout, java.util.concurrent.TimeUnit unit) { return true; }
        @Override public int exitValue() { return 0; }
        @Override public void destroy() { }
    }

    @Test
    void takesTheFrameAtOneSecondWhenThereIsOne() {
        ScriptedStrategy strategy = new ScriptedStrategy("00:00:01", "0");

        ThumbnailStrategy.Thumbnail thumbnail = strategy.generate(new byte[] { 1, 2, 3 }, "video/mp4");

        assertArrayEquals(JPEG, thumbnail.bytes());
        assertEquals("image/jpeg", thumbnail.contentType());
        assertEquals(List.of("00:00:01"), strategy.seeks, "no retry is needed when the first pass works");
    }

    @Test
    void retriesAtOffsetZeroWhenSeekingToOneSecondProducesNothing() {
        // A clip shorter than one second: only offset 0 yields a frame.
        ScriptedStrategy strategy = new ScriptedStrategy("0");

        ThumbnailStrategy.Thumbnail thumbnail = strategy.generate(new byte[] { 1, 2, 3 }, "video/mp4");

        assertArrayEquals(JPEG, thumbnail.bytes());
        assertEquals(List.of("00:00:01", "0"), strategy.seeks,
                "the first pass must be retried from the start of the clip");
    }

    @Test
    void failsOnlyAfterBothOffsetsHaveBeenTried() {
        ScriptedStrategy strategy = new ScriptedStrategy();

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> strategy.generate(new byte[] { 1, 2, 3 }, "video/mp4"));

        assertEquals("FFmpeg could not generate video thumbnail", failure.getMessage());
        assertEquals(List.of("00:00:01", "0"), strategy.seeks);
    }

    @Test
    void appliesOnlyToVideo() {
        ScriptedStrategy strategy = new ScriptedStrategy("0");
        assertTrue(strategy.supports(MediaType.VIDEO));
        assertFalse(strategy.supports(MediaType.IMAGE));
        assertFalse(strategy.supports(MediaType.AUDIO));
    }
}
