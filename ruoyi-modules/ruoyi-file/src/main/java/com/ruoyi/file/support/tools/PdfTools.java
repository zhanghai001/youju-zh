package com.ruoyi.file.support.tools;

import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.encryption.*;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.pdmodel.graphics.image.*;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;

final class PdfTools
{
    private PdfTools() {}

    static Path process(ToolJob job) throws Exception
    {
        return switch (job.action())
        {
            case "pdf.csv", "pdf.txt", "pdf.docpdf", "pdf.xlpdf", "pdf.pptpdf" -> OfficeTools.convert(job);
            case "pdf.photo" -> photos(job);
            default -> edit(job);
        };
    }

    private static PDDocument load(Path path, String password) throws IOException
    {
        try
        {
            PDDocument doc = Loader.loadPDF(path.toFile(), password);
            if (doc.getNumberOfPages() > 500 || doc.getNumberOfPages() == 0)
            {
                doc.close();
                throw new IllegalArgumentException("PDF 页数应在 1 到 500 之间");
            }
            return doc;
        }
        catch (InvalidPasswordException e)
        {
            throw new IllegalArgumentException("请提供正确的原文件密码");
        }
    }

    static Path save(PDDocument doc, ToolJob job) throws IOException
    {
        if (doc.getNumberOfPages() == 0) throw new IllegalArgumentException("至少保留一页");
        String password = job.value("newpass");
        if (job.action().equals("pdf.lock") && password.isBlank()) throw new IllegalArgumentException("请输入新密码");
        if (!password.isEmpty())
        {
            var policy = new StandardProtectionPolicy(password, password, new AccessPermission());
            policy.setEncryptionKeyLength(256);
            policy.setPreferAES(true);
            doc.protect(policy);
        }
        else if (doc.isEncrypted()) doc.setAllSecurityToBeRemoved(true);
        Path output = job.folder().resolve("result.pdf");
        doc.save(output.toFile());
        return output;
    }

    static List<Integer> pages(String spec, int count)
    {
        Set<Integer> selected = new LinkedHashSet<>();
        String input = spec.isBlank() ? "1-" + count : spec.replace('，', ',');
        for (String part : input.split(",", -1))
        {
            String[] bounds = part.trim().split("\\s*-\\s*", -1);
            if (bounds.length > 2 || !Arrays.stream(bounds).allMatch(s -> s.matches("[0-9]{1,4}")))
                throw new IllegalArgumentException("页码示例 1,3-5");
            int first = Integer.parseInt(bounds[0]);
            int last = Integer.parseInt(bounds[bounds.length - 1]);
            if (first < 1 || last < first || last > count)
                throw new IllegalArgumentException("页码范围是 1 到 " + count);
            for (int i = first; i <= last; i++) selected.add(i - 1);
        }
        return List.copyOf(selected);
    }

    private static Path edit(ToolJob job) throws Exception
    {
        try (PDDocument doc = load(job.first(), job.value("password")))
        {
            List<Integer> selected = pages(job.action().equals("pdf.insert") ? "" : job.value("pages"), doc.getNumberOfPages());
            switch (job.action())
            {
                case "pdf.word", "pdf.excel", "pdf.ppt" -> { return OfficeTools.export(doc, selected, job); }
                case "pdf.render", "pdf.raster" -> { return render(doc, selected, job); }
                case "pdf.cad" -> { return DxfWriter.export(doc, selected, job.folder()); }
                case "pdf.images" -> {
                    List<Path> files = new ArrayList<>();
                    for (int index : selected) images(doc, doc.getPage(index).getResources(), job.folder(), files, new HashSet<>(), false);
                    return job.bundle(files);
                }
                case "pdf.compress" -> {
                    doc.getDocumentCatalog().setMetadata(null);
                    doc.setDocumentInformation(new PDDocumentInformation());
                    var visited = new HashSet<PDResources>();
                    for (var page : doc.getPages()) images(doc, page.getResources(), job.folder(), List.of(), visited, true);
                }
                case "pdf.split", "pdf.extract" -> { return split(doc, selected, job); }
                case "pdf.merge", "pdf.insert" -> { return combine(doc, job); }
                case "pdf.delete" -> {
                    if (selected.size() == doc.getNumberOfPages()) throw new IllegalArgumentException("至少保留一页");
                    selected.stream().sorted(Comparator.reverseOrder()).forEach(i -> doc.removePage(i.intValue()));
                }
                case "pdf.rotate" -> {
                    int angle = job.integer("angle", 90, 90, 270);
                    if (angle % 90 != 0) throw new IllegalArgumentException("旋转角度须为 90 的倍数");
                    for (int index : selected)
                    {
                        PDPage page = doc.getPage(index);
                        page.setRotation((page.getRotation() + angle) % 360);
                    }
                }
                case "pdf.water" -> watermark(doc, selected, job);
                case "pdf.lock", "pdf.unlock" -> { }
                default -> throw new IllegalArgumentException("未知文档操作");
            }
            return save(doc, job);
        }
    }

    private static void images(PDDocument doc, PDResources resources, Path folder, List<Path> files,
                               Set<PDResources> visited, boolean compress) throws IOException
    {
        if (resources == null || !visited.add(resources)) return;
        for (COSName key : resources.getXObjectNames())
        {
            var object = resources.getXObject(key);
            if (object instanceof PDFormXObject form)
            {
                images(doc, form.getResources(), folder, files, visited, compress);
            }
            else if (object instanceof PDImageXObject image)
            {
                if ((long) image.getWidth() * image.getHeight() > 45000000)
                    throw new IllegalArgumentException("内嵌图片过大");
                if (compress)
                {
                    int longest = Math.max(image.getWidth(), image.getHeight());
                    if (longest < 600 || image.getSoftMask() != null || image.isStencil()) continue;
                    double scale = Math.min(1, 1600.0 / longest);
                    var reduced = ImageTools.scale(image.getImage(), Math.max(1, (int) (image.getWidth() * scale)),
                            Math.max(1, (int) (image.getHeight() * scale)), false);
                    var jpeg = JPEGFactory.createFromImage(doc, reduced, .70f);
                    if (jpeg.getCOSObject().getLength() < image.getCOSObject().getLength()) resources.put(key, jpeg);
                }
                else
                {
                    if (files.size() >= 2000) throw new IllegalArgumentException("请减少提取页数");
                    Path path = folder.resolve("image-" + (files.size() + 1) + ".png");
                    ImageIO.write(image.getImage(), "png", path.toFile());
                    files.add(path);
                }
            }
        }
    }

    private static void watermark(PDDocument doc, List<Integer> selected, ToolJob job) throws IOException
    {
        String text = job.required("text");
        if (text.length() > 100) throw new IllegalArgumentException("水印文字过长");
        var label = new BufferedImage(64 * text.length() + 16, 90, BufferedImage.TYPE_INT_ARGB);
        var pen = label.createGraphics();
        pen.setFont(ToolFonts.watermark(56));
        pen.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        pen.setColor(new Color(70, 80, 85, (int) (job.number("opacity", 30, 1, 100) * 2.55)));
        pen.drawString(text, 4, 66);
        pen.dispose();
        var image = LosslessFactory.createFromImage(doc, label);
        for (int index : selected)
        {
            PDPage page = doc.getPage(index);
            var box = page.getCropBox();
            float w = Math.min(box.getWidth() * .88f, label.getWidth() / 2f);
            try (var stream = new PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true))
            {
                int count = Math.max(1, Math.min(100, (int) (box.getHeight() / 180)));
                for (int i = 0; i < count; i++)
                    stream.drawImage(image, box.getLowerLeftX() + box.getWidth() * .06f,
                            box.getLowerLeftY() + box.getHeight() * (i + .4f) / count, w, w * 90 / label.getWidth());
            }
        }
    }

    private static Path split(PDDocument doc, List<Integer> selected, ToolJob job) throws IOException
    {
        int step = job.action().equals("pdf.extract") ? selected.size() : job.integer("step", 1, 1, 500);
        List<Path> files = new ArrayList<>();
        for (int i = 0; i < selected.size(); i += step)
        {
            try (var part = new PDDocument())
            {
                for (int index : selected.subList(i, Math.min(i + step, selected.size()))) copyPage(part, doc.getPage(index));
                Path output = job.folder().resolve(String.format("part-%03d.pdf", files.size() + 1));
                part.save(output.toFile());
                files.add(output);
            }
        }
        return job.bundle(files);
    }

    private static void copyPage(PDDocument target, PDPage page) throws IOException
    {
        PDPage imported = target.importPage(page);
        if (page.getResources() != null) imported.setResources(page.getResources());
    }

    private static Path combine(PDDocument first, ToolJob job) throws IOException
    {
        if (job.inputs().size() < 2) throw new IllegalArgumentException("请至少选择两份 PDF");
        boolean insert = job.action().equals("pdf.insert");
        int count = first.getNumberOfPages();
        int at = insert ? job.integer("at", count, 0, count) : count;
        var sources = new ArrayList<PDDocument>();
        try (var combined = new PDDocument())
        {
            for (int i = 0; i < at; i++) copyPage(combined, first.getPage(i));
            for (Path path : job.inputs().subList(1, job.inputs().size()))
            {
                PDDocument other = load(path, job.value("password"));
                sources.add(other);
                for (int index : pages(insert ? job.value("pages") : "", other.getNumberOfPages()))
                    copyPage(combined, other.getPage(index));
            }
            for (int i = at; i < count; i++) copyPage(combined, first.getPage(i));
            return save(combined, job);
        }
        finally
        {
            for (var doc : sources) doc.close();
        }
    }

    static void addImage(PDDocument doc, BufferedImage image, PDRectangle box, float quality) throws IOException
    {
        var page = new PDPage(box);
        doc.addPage(page);
        float scale = Math.min(box.getWidth() / image.getWidth(), box.getHeight() / image.getHeight());
        float w = image.getWidth() * scale;
        float h = image.getHeight() * scale;
        try (var output = new PDPageContentStream(doc, page))
        {
            var jpeg = JPEGFactory.createFromImage(doc, image, quality);
            output.drawImage(jpeg, (box.getWidth() - w) / 2, (box.getHeight() - h) / 2, w, h);
        }
    }

    private static Path photos(ToolJob job) throws IOException
    {
        try (var doc = new PDDocument())
        {
            for (var path : job.inputs())
            {
                var src = ImageTools.read(path);
                double ratio = Math.min(1, 3508.0 / Math.max(src.getWidth(), src.getHeight()));
                if (ratio < 1) src = ImageTools.scale(src, Math.max(1, (int)(src.getWidth()*ratio)),
                        Math.max(1, (int)(src.getHeight()*ratio)), false);
                PDRectangle box = "A4".equals(job.value("paper")) ? PDRectangle.A4 : new PDRectangle(src.getWidth(), src.getHeight());
                addImage(doc, src, box, job.integer("quality", 90, 10, 100) / 100f);
            }
            return save(doc, job);
        }
    }

    static int resolution(PDDocument doc, List<Integer> indices, ToolJob job)
    {
        int dpi = job.integer("dpi", 120, 72, 300);
        double pixels = 0;
        for (int i : indices)
        {
            var box = doc.getPage(i).getCropBox();
            double area = box.getWidth() * box.getHeight() * Math.pow(dpi / 72.0, 2);
            pixels += area;
            if (!Double.isFinite(area) || area > 45000000 || pixels > 120000000)
                throw new IllegalArgumentException("请减少页数或降低分辨率");
        }
        return dpi;
    }

    private static Path render(PDDocument doc, List<Integer> indices, ToolJob job) throws IOException
    {
        int dpi = resolution(doc, indices, job);
        var renderer = new PDFRenderer(doc);
        String fmt = job.value("format").equals("PNG") ? "png" : "jpg";
        var type = job.value("gray").equals("灰度") ? ImageType.GRAY : ImageType.RGB;
        List<Path> files = new ArrayList<>();
        try (var raster = new PDDocument())
        {
            for (int i : indices)
            {
                BufferedImage image = renderer.renderImageWithDPI(i, dpi, type);
                if (job.action().equals("pdf.raster"))
                    addImage(raster, image, new PDRectangle(image.getWidth()*72f/dpi, image.getHeight()*72f/dpi), .86f);
                else
                {
                    Path output = job.folder().resolve("page-" + (i + 1) + "." + fmt);
                    ImageIO.write(image, fmt, output.toFile());
                    files.add(output);
                }
            }
            return raster.getNumberOfPages() > 0 ? save(raster, job) : job.bundle(files);
        }
    }
}
