package com.ruoyi.file.support.tools;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.apache.poi.hwpf.extractor.WordExtractor;
import org.apache.poi.sl.usermodel.PictureData;
import org.apache.poi.sl.usermodel.SlideShowFactory;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.util.Units;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.*;

final class OfficeTools
{
    private OfficeTools() {}

    static Path convert(ToolJob job) throws Exception
    {
        Path source = job.first();
        if (source.toString().endsWith("x"))
        {
            try (var zip = new ZipFile(source.toFile()))
            {
                if (zip.stream().mapToLong(e -> e.getSize()).sum() > 150000000)
                    throw new IllegalArgumentException("文档解压后过大");
            }
        }
        if (job.action().equals("pdf.txt"))
        {
            String encoding = job.value("encoding");
            Charset charset = switch (encoding)
            {
                case "gb18030" -> Charset.forName("GB18030");
                case "utf-16" -> StandardCharsets.UTF_16;
                default -> StandardCharsets.UTF_8;
            };
            try (var word = new XWPFDocument())
            {
                String text = Files.readString(source, charset).replaceFirst("^\uFEFF", "");
                if (text.length() > 2000000) throw new IllegalArgumentException("文本过长，请分段处理");
                writeParagraph(word, text, false);
                return saveWord(word, job.folder());
            }
        }
        if (job.action().equals("pdf.csv")) return csv(job);
        try (var doc = new PDDocument())
        {
            switch (job.action())
            {
                case "pdf.docpdf" -> wordToPdf(source, doc);
                case "pdf.xlpdf" -> excelToPdf(source, doc);
                case "pdf.pptpdf" -> slidesToPdf(source, doc);
                default -> throw new IllegalArgumentException("不支持的文档");
            }
            return PdfTools.save(doc, job);
        }
    }

    static Path export(PDDocument doc, List<Integer> pages, ToolJob job) throws Exception
    {
        if (job.action().equals("pdf.excel")) return toExcel(doc, pages, job);
        PDFRenderer renderer = new PDFRenderer(doc);
        boolean picture = "整页图片".equals(job.value("mode"));
        boolean slides = job.action().equals("pdf.ppt");
        int dpi = (picture || slides) ? PdfTools.resolution(doc, pages, job) : 0;
        if (slides)
        {
            Path path = job.folder().resolve("result.pptx");
            try (var ppt = new XMLSlideShow(); var stream = Files.newOutputStream(path))
            {
                for (int i : pages)
                {
                    var image = renderer.renderImageWithDPI(i, dpi);
                    var bytes = new ByteArrayOutputStream();
                    ImageIO.write(image, "png", bytes);
                    var data = ppt.addPicture(bytes.toByteArray(), PictureData.PictureType.PNG);
                    if (ppt.getSlides().isEmpty())
                        ppt.setPageSize(new Dimension(image.getWidth() * 72 / dpi, image.getHeight() * 72 / dpi));
                    var size = ppt.getPageSize();
                    double scale = Math.min(size.getWidth()/image.getWidth(), size.getHeight()/image.getHeight());
                    int w = (int) (image.getWidth() * scale);
                    int h = (int) (image.getHeight() * scale);
                    ppt.createSlide().createPicture(data).setAnchor(new Rectangle((size.width-w)/2, (size.height-h)/2, w, h));
                }
                ppt.write(stream);
            }
            return path;
        }
        try (var word = new XWPFDocument())
        {
            var stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            boolean found = false;
            for (int i : pages)
            {
                boolean pageBreak = !word.getParagraphs().isEmpty();
                if (picture)
                {
                    var image = renderer.renderImageWithDPI(i, dpi);
                    var bytes = new ByteArrayOutputStream();
                    ImageIO.write(image, "png", bytes);
                    var paragraph = word.createParagraph();
                    paragraph.setPageBreak(pageBreak);
                    double scale = Math.min(420.0 / image.getWidth(), 640.0 / image.getHeight());
                    paragraph.createRun().addPicture(new ByteArrayInputStream(bytes.toByteArray()),
                            org.apache.poi.common.usermodel.PictureType.PNG, "page.png",
                            Units.toEMU(image.getWidth()*scale), Units.toEMU(image.getHeight()*scale));
                }
                else
                {
                    stripper.setStartPage(i+1);
                    stripper.setEndPage(i+1);
                    String text = stripper.getText(doc);
                    found |= !text.isBlank();
                    writeParagraph(word, text, pageBreak);
                }
            }
            if (!picture && !found) throw new IllegalArgumentException("未检测到文字，可尝试整页图片模式");
            return saveWord(word, job.folder());
        }
    }

    private static void writeParagraph(XWPFDocument word, String text, boolean pageBreak)
    {
        var paragraph = word.createParagraph();
        paragraph.setPageBreak(pageBreak);
        var run = paragraph.createRun();
        boolean first = true;
        for (String line : text.split("\\R", -1))
        {
            if (!first) run.addBreak();
            run.setText(line);
            first = false;
        }
    }

    private static Path saveWord(XWPFDocument word, Path folder) throws IOException
    {
        Path path = folder.resolve("result.docx");
        try (var out = Files.newOutputStream(path)) { word.write(out); }
        return path;
    }

    private static Path toExcel(PDDocument doc, List<Integer> pages, ToolJob job) throws IOException
    {
        var stripper = new PDFTextStripper()
        {
            private float lastY = Float.NaN;
            private float right;

            @Override
            protected void writeString(String text, List<TextPosition> positions) throws IOException
            {
                if (positions.isEmpty()) return;
                TextPosition start = positions.get(0);
                if (Math.abs(start.getYDirAdj() - lastY) < 3 && start.getXDirAdj() - right > 10)
                    getOutput().write('\t');
                var end = positions.get(positions.size() - 1);
                lastY = end.getYDirAdj();
                right = end.getXDirAdj() + end.getWidthDirAdj();
                super.writeString(text, positions);
            }
        };
        stripper.setSortByPosition(true);
        Path path = job.folder().resolve("result.xlsx");
        boolean found = false;
        try (var book = new XSSFWorkbook(); var out = Files.newOutputStream(path))
        {
            for (int i : pages)
            {
                Sheet sheet = book.createSheet("Page" + (i + 1));
                stripper.setStartPage(i+1);
                stripper.setEndPage(i+1);
                String text = stripper.getText(doc);
                found |= !text.isBlank();
                int n = 0;
                for (String line : text.lines().toList())
                {
                    Row row = sheet.createRow(n++);
                    int col = 0;
                    for (String value : line.split("\\t| {2,}")) row.createCell(col++).setCellValue(value.strip());
                }
            }
            if (!found) throw new IllegalArgumentException("未检测到文字表格");
            book.write(out);
        }
        return path;
    }

    private static Path csv(ToolJob job) throws IOException
    {
        var formatter = new DataFormatter();
        formatter.setUseCachedValuesForFormulaCells(true);
        boolean formula = "保留公式".equals(job.value("mode"));
        var files = new ArrayList<Path>();
        try (var book = WorkbookFactory.create(job.first().toFile(), null, true))
        {
            for (Sheet sheet : book)
            {
                Path path = job.folder().resolve("sheet-" + (files.size() + 1) + ".csv");
                try (var out = Files.newBufferedWriter(path))
                {
                    out.write('\uFEFF');
                    int line = 0;
                    for (Row row : sheet)
                    {
                        while (line < row.getRowNum()) { out.newLine(); line++; }
                        for (int col = 0; col < row.getLastCellNum(); col++)
                        {
                            if (col != 0) out.write(',');
                            Cell cell = row.getCell(col);
                            String value = formula && cell != null && cell.getCellType() == CellType.FORMULA
                                    ? "=" + cell.getCellFormula() : formatter.formatCellValue(cell);
                            out.write("\"" + value.replace("\"", "\"\"") + "\"");
                        }
                        out.newLine();
                        line++;
                    }
                }
                files.add(path);
            }
        }
        return job.bundle(files);
    }

    private static void slidesToPdf(Path source, PDDocument doc) throws IOException
    {
        try (var slides = SlideShowFactory.create(source.toFile(), null, true))
        {
            Dimension size = slides.getPageSize();
            if (size.width < 1 || size.height < 1 || size.width > 3000 || size.height > 3000 || slides.getSlides().size() > 500)
                throw new IllegalArgumentException("幻灯片尺寸或数量超出限制");
            for (var slide : slides.getSlides())
            {
                var image = new BufferedImage(size.width * 2, size.height * 2, BufferedImage.TYPE_INT_RGB);
                var graphics = image.createGraphics();
                try
                {
                    graphics.setColor(Color.WHITE);
                    graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
                    graphics.scale(2, 2);
                    slide.draw(graphics);
                }
                finally { graphics.dispose(); }
                PdfTools.addImage(doc, image, new PDRectangle(size.width, size.height), .95f);
            }
        }
    }

    private static void wordToPdf(Path source, PDDocument doc) throws IOException
    {
        try (var layout = new PdfLayout(doc, PDRectangle.A4); var input = Files.newInputStream(source))
        {
            if (source.toString().endsWith(".doc"))
            {
                try (var word = new WordExtractor(input))
                {
                    for (String paragraph : word.getParagraphText()) layout.paragraph(paragraph.strip(), 11, false);
                }
                return;
            }
            try (var word = new XWPFDocument(input))
            {
                for (var block : word.getBodyElements())
                {
                    if (block instanceof XWPFParagraph paragraph)
                    {
                        if (paragraph.isPageBreak()) layout.newPage();
                        Double size = paragraph.getRuns().isEmpty() ? null : paragraph.getRuns().get(0).getFontSizeAsDouble();
                        if (!paragraph.getText().isEmpty() || paragraph.getRuns().isEmpty())
                            layout.paragraph(paragraph.getText(), size == null ? 11 : size.floatValue(),
                                    paragraph.getAlignment() == ParagraphAlignment.CENTER);
                        for (var run : paragraph.getRuns())
                            for (var picture : run.getEmbeddedPictures())
                                layout.picture(picture.getPictureData().getData());
                    }
                    else if (block instanceof XWPFTable table)
                    {
                        for (var row : table.getRows())
                            layout.row(row.getTableCells().stream().map(XWPFTableCell::getText).toList());
                    }
                }
            }
        }
    }

    private static void excelToPdf(Path source, PDDocument doc) throws IOException
    {
        var formatter = new DataFormatter();
        formatter.setUseCachedValuesForFormulaCells(true);
        try (var book = WorkbookFactory.create(source.toFile(), null, true);
             var layout = new PdfLayout(doc, new PDRectangle(842, 595)))
        {
            for (var sheet : book)
            {
                layout.newPage();
                int columns = 1;
                for (Row row : sheet) columns = Math.max(columns, row.getLastCellNum());
                for (int start = 0; start < columns; start += 10)
                {
                    if (start > 0) layout.newPage();
                    layout.paragraph(sheet.getSheetName(), 14, false);
                    for (Row row : sheet)
                    {
                        List<String> cells = new ArrayList<>();
                        for (int col = start; col < Math.min(columns, start + 10); col++)
                            cells.add(formatter.formatCellValue(row.getCell(col)));
                        layout.row(cells);
                    }
                }
            }
        }
    }
}
