package com.ruoyi.file.support.tools;

import com.ruoyi.file.domain.vo.ToolResult;
import java.nio.ShortBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;
import org.bytedeco.javacv.FFmpegFrameGrabber;
import org.bytedeco.javacv.FFmpegFrameRecorder;
import org.bytedeco.javacv.Frame;
import org.bytedeco.javacv.FrameGrabber;
import org.bytedeco.javacv.Java2DFrameConverter;

import static org.bytedeco.ffmpeg.global.avcodec.*;
import static org.bytedeco.ffmpeg.global.avutil.*;

/** 流式转码，时间戳统一使用微秒。 */
final class MediaTools
{
    private static final Set<String> AUDIO = Set.of("mp3", "m4a", "wav", "flac", "ogg", "opus");
    private static final Set<String> VIDEO = Set.of("mp4", "mov", "webm", "mkv", "gif");

    static ToolResult process(ToolJob job) throws Exception
    {
        long start = (long) (job.number("start", 0, 0, 36000) * 1_000_000);
        long end = start + (long) (job.number("duration", 600, 0.1, 600) * 1_000_000);
        boolean speech = Set.of("av.speech", "av.subtitles").contains(job.action());
        boolean audio = job.action().equals("av.audio");
        if (!speech && !audio && !Set.of("av.video", "av.water", "av.repair").contains(job.action()))
            throw new IllegalArgumentException("未知音视频操作");
        try (var source = new FFmpegFrameGrabber(job.first().toFile()))
        {
            source.setOption("protocol_whitelist", "file,pipe");
            source.setOption("format_whitelist", "mov,mp4,m4a,3gp,3g2,mj2,matroska,webm,avi,flv,mpeg,mpegts,asf,mp3,flac,ogg,wav,aac,amr,gif");
            source.setVideoOption("threads", "2");
            source.setSampleMode(FrameGrabber.SampleMode.SHORT);
            source.start();
            if ((audio || speech) && !source.hasAudio()) throw new IllegalArgumentException("文件中没有音轨");
            if (!audio && !speech && !source.hasVideo()) throw new IllegalArgumentException("文件中没有视频轨道");
            if (source.hasAudio())
            {
                source.setAudioChannels(speech ? 1 : Math.min(2, source.getAudioChannels()));
                source.setSampleRate(speech ? 16000 : 48000);
            }
            if (start > 0) source.setTimestamp(start);
            if (speech) return ToolJob.text(SpeechTools.recognize(source, job.folder(), start, end));
            return ToolJob.output(transcode(source, job, audio, start, end));
        }
    }

    private static Path transcode(FFmpegFrameGrabber source, ToolJob job, boolean audio, long start, long end)
            throws Exception
    {
        String format = job.value("format").toLowerCase(Locale.ROOT);
        if (format.isBlank() && !audio) format = "mp4";
        if (!(audio ? AUDIO : VIDEO).contains(format)) throw new IllegalArgumentException("请选择目标格式");
        Path path = job.folder().resolve((audio ? "audio." : "video.") + format);
        boolean resize = job.action().equals("av.video");
        int width = resize ? job.integer("width", 720, 64, 1920) : source.getImageWidth();
        width = width / 2 * 2;
        int height = audio ? 0 : 2 * (int) Math.round(0.5 * width * source.getImageHeight() / source.getImageWidth());
        if (!audio && (width < 2 || height < 2 || (long) width * height > 8300000))
            throw new IllegalArgumentException("视频分辨率超出范围");
        int channels = format.equals("gif") || !source.hasAudio() ? 0 : source.getAudioChannels();
        try (var out = new FFmpegFrameRecorder(path.toFile(), audio ? 0 : width, height, channels))
        {
            out.setFormat(switch (format) {
                case "m4a" -> "mp4";
                case "mkv" -> "matroska";
                default -> format;
            });
            if (!audio)
            {
                double rate = source.getVideoFrameRate();
                out.setFrameRate(resize ? job.integer("fps", 25, 1, 60) : rate > 0 ? Math.min(60, rate) : 25);
                configureVideo(out, format);
            }
            if (channels > 0) configureAudio(out, format);
            out.start();
            copyFrames(source, out, job, path, audio, start, end);
        }
        return path;
    }

    private static void configureAudio(FFmpegFrameRecorder out, String format)
    {
        out.setSampleRate(48000);
        out.setAudioBitrate(128000);
        switch (format)
        {
            case "mp3" -> out.setAudioCodec(AV_CODEC_ID_MP3);
            case "wav" -> out.setAudioCodec(AV_CODEC_ID_PCM_S16LE);
            case "flac" -> out.setAudioCodec(AV_CODEC_ID_FLAC);
            case "ogg" -> out.setAudioCodecName("libvorbis");
            case "opus", "webm" -> out.setAudioCodecName("libopus");
            default -> out.setAudioCodec(AV_CODEC_ID_AAC);
        }
    }

    private static void configureVideo(FFmpegFrameRecorder out, String format)
    {
        out.setVideoOption("threads", "3");
        out.setPixelFormat(AV_PIX_FMT_YUV420P);
        switch (format)
        {
            case "gif" -> {
                out.setVideoCodec(AV_CODEC_ID_GIF);
                out.setPixelFormat(AV_PIX_FMT_RGB8);
            }
            case "webm" -> {
                out.setVideoCodecName("libvpx-vp9");
                out.setVideoOption("deadline", "realtime");
            }
            default -> {
                out.setVideoCodecName("libx264");
                out.setVideoOption("preset", "veryfast");
            }
        }
    }

    private static void copyFrames(FFmpegFrameGrabber source, FFmpegFrameRecorder out, ToolJob job,
            Path path, boolean audio, long start, long end) throws Exception
    {
        long deadline = System.nanoTime() + 85_000_000_000L;
        boolean normalize = "响度均衡".equals(job.value("volume"));
        int next = 0;
        long samples = 0;
        try (var reader = new Java2DFrameConverter(); var writer = new Java2DFrameConverter())
        {
            Frame frame;
            while ((frame = audio ? source.grabSamples() : source.grab()) != null)
            {
                long timestamp = source.getTimestamp();
                if (timestamp >= end) break;
                if (timestamp < start) continue;
                if (System.nanoTime() > deadline || Files.size(path) > 100L * 1024 * 1024)
                    throw new IllegalArgumentException("转码超限，请缩短处理时长");
                if (frame.samples != null && out.getAudioChannels() > 0)
                {
                    ShortBuffer buffer = (ShortBuffer) frame.samples[0];
                    if (normalize) normalize(buffer);
                    samples += buffer.remaining();
                    out.recordSamples(frame.sampleRate, frame.audioChannels, frame.samples);
                }
                if (frame.image == null || audio) continue;
                int target = (int) Math.round((timestamp - start) * out.getFrameRate() / 1_000_000);
                if (target < next) continue;
                Frame edited = edit(frame, reader, writer, job);
                while (next <= target)
                {
                    out.record(edited);
                    next++;
                }
            }
        }
        if (audio ? samples == 0 : next == 0) throw new IllegalArgumentException("所选范围内没有可用内容");
    }

    private static Frame edit(Frame frame, Java2DFrameConverter reader, Java2DFrameConverter writer, ToolJob job)
    {
        if (job.action().equals("av.video")) return frame;
        var image = reader.getBufferedImage(frame);
        if (job.action().equals("av.water"))
            ImageTools.watermark(image, job.required("text"), job.required("position"), 1f);
        else
            image = ImageTools.repair(image, job.integer("x", 10, 1, 6000), job.integer("y", 10, 1, 6000),
                    job.integer("w", 10, 1, 6000), job.integer("h", 10, 1, 6000));
        return writer.getFrame(image);
    }

    private static void normalize(ShortBuffer buffer)
    {
        double sum = 0;
        int peak = 1;
        for (int i = buffer.position(); i < buffer.limit(); i++)
        {
            int value = buffer.get(i);
            sum += (double) value * value;
            peak = Math.max(peak, Math.abs(value));
        }
        double rms = Math.sqrt(sum / Math.max(1, buffer.remaining()));
        double gain = Math.min(32767.0 / peak, Math.min(4, 3300 / Math.max(1, rms)));
        for (int i = buffer.position(); i < buffer.limit(); i++) buffer.put(i, (short) (buffer.get(i) * gain));
    }
}
