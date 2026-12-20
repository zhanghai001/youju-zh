package com.ruoyi.file.support.tools;

import com.ruoyi.file.domain.dto.ToolRequest;
import java.awt.image.BufferedImage;
import java.nio.ShortBuffer;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.bytedeco.javacv.FFmpegFrameGrabber;
import org.bytedeco.javacv.FFmpegFrameRecorder;
import org.bytedeco.javacv.Java2DFrameConverter;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ClassPathResource;
import static org.junit.jupiter.api.Assertions.*;

class MediaToolsTest
{
    @TempDir static Path dir;

    @BeforeAll
    static void sample() throws Exception
    {
        var image = new BufferedImage(160, 120, BufferedImage.TYPE_3BYTE_BGR);
        try (var converter = new Java2DFrameConverter();
             var recorder = new FFmpegFrameRecorder(dir.resolve("source.mp4").toFile(), 160, 120, 1))
        {
            recorder.setFrameRate(10);
            recorder.setSampleRate(44100);
            recorder.start();
            for (int i = 0; i < 12; i++)
            {
                recorder.record(converter.getFrame(image));
                short[] pcm = new short[4410];
                for (int j = 0; j < pcm.length; j++) pcm[j] = (short) (9000 * Math.sin(2 * Math.PI * j / 100));
                recorder.recordSamples(44100, 1, ShortBuffer.wrap(pcm));
            }
        }
    }

    private ToolJob job(String action, Map<String, String> values)
    {
        return new ToolJob(dir, new ToolRequest("av." + action, values, List.of("source.mp4")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"mp3", "m4a", "wav", "flac", "ogg", "opus"})
    void extractAudio(String format) throws Exception
    {
        var result = MediaTools.process(job("audio", Map.of("format", format, "volume", "响度均衡",
                "start", "0.2", "duration", "0.5")));
        try (var reader = new FFmpegFrameGrabber(dir.resolve(result.name()).toFile()))
        {
            reader.start();
            assertNotNull(reader.grabSamples());
            assertFalse(reader.hasVideo());
            assertEquals(500000, reader.getLengthInTime(), 120000);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"mp4", "mov", "mkv", "webm", "gif", "water", "repair"})
    void render(String target) throws Exception
    {
        boolean edit = List.of("water", "repair").contains(target);
        var result = MediaTools.process(job(edit ? target : "video", Map.of("format", edit ? "mp4" : target,
                "width", "128", "fps", "8", "text", "测试", "position", "右下")));
        try (var reader = new FFmpegFrameGrabber(dir.resolve(result.name()).toFile()))
        {
            reader.start();
            assertNotNull(reader.grabImage());
            assertEquals(edit ? 160 : 128, reader.getImageWidth());
            assertEquals(!target.equals("gif"), reader.hasAudio());
        }
    }

    @Test
    void speechFromVideo() throws Exception
    {
        if (new ClassPathResource("tools/models/model.int8.onnx").exists())
            assertFalse(MediaTools.process(job("subtitles", Map.of())).text().isBlank());
        else
            assertThrows(IllegalArgumentException.class, () -> MediaTools.process(job("speech", Map.of())));
    }
}
