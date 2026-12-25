package com.ruoyi.file.support.tools;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import javax.imageio.ImageIO;
import nu.pattern.OpenCV;
import org.opencv.core.*;
import org.opencv.imgcodecs.Imgcodecs;
import org.opencv.imgproc.Imgproc;
import org.opencv.photo.Photo;

final class ImageTools
{
    static { OpenCV.loadLocally(); }

    private ImageTools() {}

    static Path process(ToolJob job) throws IOException
    {
        List<Path> files = new ArrayList<>();
        List<BufferedImage> images = new ArrayList<>();
        long pixels = 0;
        for (Path path : job.inputs())
        {
            BufferedImage image = read(path);
            pixels += (long) image.getWidth() * image.getHeight();
            if (pixels > 45000000) throw new IllegalArgumentException("图片总像素过大，请减少图片数量");
            switch (job.action())
            {
                case "img.join" -> images.add(image);
                case "img.grid" -> grid(image, job, files);
                default -> save(edit(image, job), job, files);
            }
        }
        if (!images.isEmpty()) save(join(images, job), job, files);
        return job.bundle(files);
    }

    static BufferedImage read(Path path) throws IOException
    {
        try (var stream = ImageIO.createImageInputStream(path.toFile()))
        {
            var readers = ImageIO.getImageReaders(stream);
            if (readers.hasNext())
            {
                var reader = readers.next();
                try
                {
                    reader.setInput(stream);
                    checkSize(reader.getWidth(0), reader.getHeight(0));
                }
                finally { reader.dispose(); }
            }
        }
        MatOfByte input = new MatOfByte(Files.readAllBytes(path));
        try
        {
            Mat image = Imgcodecs.imdecode(input, Imgcodecs.IMREAD_COLOR);
            try
            {
                if (image.empty()) throw new IllegalArgumentException("无法读取图片");
                return buffered(image);
            }
            finally { image.release(); }
        }
        finally { input.release(); }
    }

    private static void checkSize(int width, int height)
    {
        if (width <= 0 || height <= 0 || width > 60000 || height > 60000 || (long) width * height > 45000000)
            throw new IllegalArgumentException("图片尺寸超出限制");
    }

    private static BufferedImage canvas(int width, int height)
    {
        checkSize(width, height);
        return new BufferedImage(width, height, BufferedImage.TYPE_3BYTE_BGR);
    }

    private static BufferedImage buffered(Mat mat)
    {
        BufferedImage image = canvas(mat.cols(), mat.rows());
        mat.get(0, 0, ((DataBufferByte) image.getRaster().getDataBuffer()).getData());
        return image;
    }

    private static Mat matrix(BufferedImage image)
    {
        int width = image.getWidth();
        int height = image.getHeight();
        if (image.getType() != BufferedImage.TYPE_3BYTE_BGR || image.getRaster().getParent() != null)
            image = scale(image, width, height, false);
        Mat mat = new Mat(height, width, CvType.CV_8UC3);
        mat.put(0, 0, ((DataBufferByte) image.getRaster().getDataBuffer()).getData());
        return mat;
    }

    static BufferedImage scale(BufferedImage source, int width, int height, boolean crop)
    {
        BufferedImage result = canvas(width, height);
        Graphics2D g = result.createGraphics();
        double ratio = Math.max((double) width / source.getWidth(), (double) height / source.getHeight());
        int w = crop ? (int) Math.round(source.getWidth() * ratio) : width;
        int h = crop ? (int) Math.round(source.getHeight() * ratio) : height;
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(source, (width - w) / 2, (height - h) / 2, w, h, Color.WHITE, null);
        g.dispose();
        return result;
    }

    private static void save(BufferedImage image, ToolJob job, List<Path> files) throws IOException
    {
        boolean jpg = job.value("format").equals("JPG") || job.action().equals("img.compress");
        String suffix = jpg ? ".jpg" : ".png";
        Path output = job.folder().resolve("image-" + (files.size() + 1) + suffix);
        Mat mat = matrix(image);
        MatOfByte bytes = new MatOfByte();
        MatOfInt settings = new MatOfInt(Imgcodecs.IMWRITE_JPEG_QUALITY, job.integer("quality", 78, 5, 100));
        try
        {
            if (!Imgcodecs.imencode(suffix, mat, bytes, settings)) throw new IOException("图片编码失败");
            Files.write(output, bytes.toArray());
            files.add(output);
        }
        finally
        {
            mat.release();
            bytes.release();
            settings.release();
        }
    }

    private static void grid(BufferedImage image, ToolJob job, List<Path> files) throws IOException
    {
        int n = job.integer("grid", 3, 2, 4);
        int side = Math.min(image.getWidth(), image.getHeight()) / n;
        if (side < 1) throw new IllegalArgumentException("图片太小，无法切分");
        int left = (image.getWidth() - side * n) / 2;
        int top = (image.getHeight() - side * n) / 2;
        for (int y = 0; y < n; y++)
            for (int x = 0; x < n; x++)
                save(image.getSubimage(left + x * side, top + y * side, side, side), job, files);
    }

    private static BufferedImage join(List<BufferedImage> images, ToolJob job)
    {
        boolean horizontal = job.value("direction").equals("横向");
        int gap = job.integer("gap", 0, 0, 200);
        int length = gap * (images.size() - 1);
        int cross = 0;
        for (var image : images)
        {
            length += horizontal ? image.getWidth() : image.getHeight();
            cross = Math.max(cross, horizontal ? image.getHeight() : image.getWidth());
        }
        var output = canvas(horizontal ? length : cross, horizontal ? cross : length);
        Graphics2D g = output.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, output.getWidth(), output.getHeight());
        int offset = 0;
        for (var image : images)
        {
            g.drawImage(image, horizontal ? offset : 0, horizontal ? 0 : offset, null);
            offset += gap + (horizontal ? image.getWidth() : image.getHeight());
        }
        g.dispose();
        return output;
    }

    private static BufferedImage edit(BufferedImage image, ToolJob job)
    {
        int width = image.getWidth();
        int height = image.getHeight();
        return switch (job.action())
        {
            case "img.scan" -> scan(image);
            case "img.bead" -> bead(image, job);
            case "img.id" -> portrait(image, job);
            case "img.format", "img.compress" -> image;
            case "img.resize" -> {
                int w = job.integer("width", 800, 1, 6000);
                int h = job.integer("height", (int) Math.round((double) height * w / width), 1, 6000);
                yield scale(image, w, h, false);
            }
            case "img.water" -> {
                watermark(image, job.required("text"), "", (float) job.number("opacity", 55, 1, 100) / 100);
                yield image;
            }
            case "img.repair" -> repair(image, percent(job, "x", width), percent(job, "y", height),
                    percent(job, "w", width), percent(job, "h", height));
            default -> throw new IllegalArgumentException("未知图片操作");
        };
    }

    private static int percent(ToolJob job, String key, int length)
    {
        return (int) Math.round(job.number(key, 10, 0, 100) * length / 100);
    }

    static void watermark(BufferedImage image, String text, String position, float opacity)
    {
        if (text.length() > 128) throw new IllegalArgumentException("水印最多 128 个字符");
        Graphics2D g = image.createGraphics();
        int width = image.getWidth();
        int height = image.getHeight();
        int size = Math.max(12, width / 28);
        g.setFont(ToolFonts.watermark(size));
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setComposite(AlphaComposite.SrcOver.derive(opacity));
        int step = Math.max(size * 10, g.getFontMetrics().stringWidth(text) + size);
        int x0 = position.contains("右") ? Math.max(0, width - g.getFontMetrics().stringWidth(text) - 12) : 12;
        int y0 = position.contains("下") ? height - 12 : size + 6;
        for (int y = y0; y < height; y += position.isEmpty() ? size * 5 : height)
        {
            for (int x = x0; x < width; x += position.isEmpty() ? step : width)
            {
                g.setColor(Color.DARK_GRAY);
                g.drawString(text, x + 1, y + 1);
                g.setColor(Color.WHITE);
                g.drawString(text, x, y);
            }
        }
        g.dispose();
    }

    static BufferedImage repair(BufferedImage image, int x, int y, int w, int h)
    {
        int width = image.getWidth();
        int height = image.getHeight();
        w = Math.min(w, width - x);
        h = Math.min(h, height - y);
        if (w <= 0 || h <= 0 || (long) w * h > width * (long) height * 0.47)
            throw new IllegalArgumentException("请框选一小块需要修复的区域");
        Mat source = matrix(image);
        Mat mask = Mat.zeros(height, width, CvType.CV_8U);
        Mat result = new Mat();
        try
        {
            Imgproc.rectangle(mask, new Rect(x, y, w, h), Scalar.all(255), -1);
            Photo.inpaint(source, mask, result, 4, Photo.INPAINT_TELEA);
            return buffered(result);
        }
        finally { source.release(); mask.release(); result.release(); }
    }

    private static BufferedImage portrait(BufferedImage source, ToolJob job)
    {
        boolean small = job.value("size").equals("一寸");
        int w = small ? 295 : 413;
        int h = small ? 413 : 579;
        Mat image = matrix(scale(source, w, h, true));
        Mat mask = Mat.zeros(h, w, CvType.CV_8U);
        Mat background = new Mat();
        Mat foreground = new Mat();
        try
        {
            Imgproc.grabCut(image, mask, new Rect(8, 6, w - 16, h - 6), background, foreground, 5, Imgproc.GC_INIT_WITH_RECT);
            Core.compare(mask, Scalar.all(Imgproc.GC_PR_BGD), background, Core.CMP_EQ);
            Core.compare(mask, Scalar.all(Imgproc.GC_BGD), mask, Core.CMP_EQ);
            Core.bitwise_or(mask, background, mask);
            var color = switch (job.value("color"))
            {
                case "蓝色" -> new Scalar(224, 143, 60);
                case "红色" -> new Scalar(47, 40, 213);
                default -> Scalar.all(255);
            };
            image.setTo(color, mask);
            return buffered(image);
        }
        finally { image.release(); mask.release(); background.release(); foreground.release(); }
    }

    private static BufferedImage scan(BufferedImage image)
    {
        Mat source = matrix(image);
        Mat gray = new Mat();
        Mat edges = new Mat();
        Mat hierarchy = new Mat();
        List<MatOfPoint> contours = new ArrayList<>();
        try
        {
            Imgproc.cvtColor(source, gray, Imgproc.COLOR_BGR2GRAY);
            Imgproc.GaussianBlur(gray, edges, new Size(5, 5), 0);
            Imgproc.Canny(edges, edges, 45, 140);
            Imgproc.findContours(edges, contours, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE);
            contours.sort(Comparator.comparingDouble((MatOfPoint p) -> Imgproc.contourArea(p)).reversed());
            for (var contour : contours)
            {
                if (Imgproc.contourArea(contour) < gray.total() * .18) break;
                if (correct(gray, contour)) break;
            }
            Imgproc.adaptiveThreshold(gray, gray, 255, Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C, Imgproc.THRESH_BINARY, 35, 12);
            Imgproc.cvtColor(gray, source, Imgproc.COLOR_GRAY2BGR);
            return buffered(source);
        }
        finally
        {
            contours.forEach(Mat::release);
            source.release(); gray.release(); edges.release(); hierarchy.release();
        }
    }

    private static boolean correct(Mat gray, MatOfPoint contour)
    {
        MatOfPoint2f curve = new MatOfPoint2f(contour.toArray());
        MatOfPoint2f corners = new MatOfPoint2f();
        MatOfPoint2f target = new MatOfPoint2f();
        try
        {
            Imgproc.approxPolyDP(curve, corners, .02 * Imgproc.arcLength(curve, true), true);
            if (corners.total() != 4) return false;
            List<Point> pts = List.of(corners.toArray());
            var sum = Comparator.comparingDouble((Point p) -> p.x + p.y);
            var diff = Comparator.comparingDouble((Point p) -> p.x - p.y);
            Point a = java.util.Collections.min(pts, sum);
            Point b = java.util.Collections.max(pts, diff);
            Point c = java.util.Collections.max(pts, sum);
            Point d = java.util.Collections.min(pts, diff);
            if (List.of(a,b,c,d).stream().distinct().count() < 4) return false;
            int w = (int) Math.hypot(b.x - a.x, b.y - a.y);
            int h = (int) Math.hypot(d.x - a.x, d.y - a.y);
            checkSize(w, h);
            corners.fromArray(a, b, c, d);
            target.fromArray(new Point(0, 0), new Point(w-1, 0), new Point(w-1, h-1), new Point(0, h-1));
            Mat transform = Imgproc.getPerspectiveTransform(corners, target);
            Mat warped = new Mat();
            try
            {
                Imgproc.warpPerspective(gray, warped, transform, new Size(w, h));
                warped.copyTo(gray);
            }
            finally { transform.release(); warped.release(); }
            return true;
        }
        finally { curve.release(); corners.release(); target.release(); }
    }

    private static BufferedImage bead(BufferedImage source, ToolJob job)
    {
        int width = job.integer("width", 40, 10, 90);
        int height = Math.max(1, Math.min(120, Math.round((float) width * source.getHeight() / source.getWidth())));
        int count = Math.min(width * height, job.integer("colors", 16, 2, 32));
        Mat grid = matrix(scale(source, width, height, false));
        Mat samples = grid.reshape(1, width * height);
        Mat labels = new Mat();
        Mat centers = new Mat();
        try
        {
            samples.convertTo(samples, CvType.CV_32F);
            Core.kmeans(samples, count, labels, new TermCriteria(TermCriteria.EPS | TermCriteria.MAX_ITER, 16, 1),
                    1, Core.KMEANS_PP_CENTERS, centers);
            var sheet = canvas(Math.max(width * 28, 450), height * 28 + count * 44 + 20);
            var g = sheet.createGraphics();
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
            g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 15));
            var colors = new LinkedHashMap<Color, Integer>();
            int[] totals = new int[count];
            for (int i = 0; i < width * height; i++)
            {
                int k = (int) labels.get(i, 0)[0];
                Color color = new Color((int) centers.get(k, 2)[0], (int) centers.get(k, 1)[0], (int) centers.get(k, 0)[0]);
                int code = colors.computeIfAbsent(color, ignored -> colors.size());
                totals[code]++;
                int x = i % width * 28;
                int y = i / width * 28;
                g.setColor(color);
                g.fillRect(x, y, 27, 27);
                g.setColor(color.getRed() + color.getGreen() + color.getBlue() < 380 ? Color.WHITE : Color.BLACK);
                g.drawString(String.valueOf(code + 1), x + 5, y + 19);
            }
            colors.forEach((color, code) -> {
                int y = height * 28 + 12 + code * 44;
                g.setColor(color);
                g.fillRect(12, y, 30, 30);
                g.setColor(Color.BLACK);
                g.drawString(String.format("%d     #%06X     × %d", code + 1, color.getRGB() & 0xffffff, totals[code]), 58, y + 21);
            });
            g.dispose();
            return sheet.getSubimage(0, 0, sheet.getWidth(), height * 28 + 44 * colors.size() + 20);
        }
        finally { grid.release(); samples.release(); labels.release(); centers.release(); }
    }
}
