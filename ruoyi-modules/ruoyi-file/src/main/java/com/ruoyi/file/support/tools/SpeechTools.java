package com.ruoyi.file.support.tools;

import com.k2fsa.sherpa.onnx.FeatureConfig;
import com.k2fsa.sherpa.onnx.OfflineModelConfig;
import com.k2fsa.sherpa.onnx.OfflineParaformerModelConfig;
import com.k2fsa.sherpa.onnx.OfflineRecognizer;
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig;
import java.io.IOException;
import java.nio.ShortBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.StringJoiner;
import org.bytedeco.javacv.FFmpegFrameGrabber;
import org.bytedeco.javacv.Frame;
import org.springframework.core.io.ClassPathResource;

final class SpeechTools
{
    private static final int RATE = 16000;

    static String recognize(FFmpegFrameGrabber source, Path folder, long start, long end) throws Exception
    {
        var model = OfflineModelConfig.builder()
                .setParaformer(OfflineParaformerModelConfig.builder().setModel(resource(folder, "model.int8.onnx")).build())
                .setTokens(resource(folder, "tokens.txt")).setNumThreads(3).setDebug(false).build();
        var config = OfflineRecognizerConfig.builder().setOfflineModelConfig(model)
                .setFeatureConfig(FeatureConfig.builder().setFeatureDim(80).setSampleRate(RATE).build()).build();
        var recognizer = new OfflineRecognizer(config);
        try
        {
            StringJoiner lines = new StringJoiner("\n");
            float[] block = new float[RATE * 25];
            int index = 0;
            Frame frame;
            while ((frame = source.grabSamples()) != null && source.getTimestamp() < end)
            {
                if (source.getTimestamp() < start) continue;
                var samples = (ShortBuffer) frame.samples[0];
                while (samples.hasRemaining())
                {
                    block[index++] = samples.get() / 32768f;
                    if (index == block.length)
                    {
                        lines.add(decode(recognizer, block));
                        index = 0;
                    }
                }
            }
            if (index > 0) lines.add(decode(recognizer, Arrays.copyOf(block, index)));
            String text = lines.toString().strip();
            return text.isEmpty() ? "没有识别到人声" : text;
        }
        finally
        {
            recognizer.release();
        }
    }

    private static String decode(OfflineRecognizer recognizer, float[] samples)
    {
        var stream = recognizer.createStream();
        try
        {
            stream.acceptWaveform(samples, RATE);
            recognizer.decode(stream);
            return recognizer.getResult(stream).getText();
        }
        finally
        {
            stream.release();
        }
    }

    private static String resource(Path folder, String name) throws IOException
    {
        var resource = new ClassPathResource("tools/models/" + name);
        if (!resource.exists()) throw new IllegalArgumentException("未部署中文语音识别模型");
        Path file = folder.resolve(name);
        try (var input = resource.getInputStream()) { Files.copy(input, file); }
        return file.toString();
    }
}
