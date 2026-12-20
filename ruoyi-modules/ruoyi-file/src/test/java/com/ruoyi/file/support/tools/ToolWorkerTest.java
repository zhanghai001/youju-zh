package com.ruoyi.file.support.tools;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.file.domain.dto.ToolRequest;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.hslf.usermodel.HSLFSlideShow;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

class ToolWorkerTest
{
    @TempDir Path dir;
    private final QueryTools queries = new QueryTools(new ObjectMapper());
    private final ToolWorker worker = new ToolWorker(queries);

    private Path run(String action, Map<String, String> fields, String... files) throws Exception
    {
        var result = worker.run(dir, new ToolRequest(action, fields, List.of(files)));
        assertTrue(result.size() > 0);
        return dir.resolve(result.name());
    }

    private BufferedImage photo() throws Exception
    {
        var image = new BufferedImage(180, 160, BufferedImage.TYPE_3BYTE_BGR);
        var g = image.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(12, 12, 156, 136);
        g.setColor(Color.BLUE);
        g.fillOval(60, 42, 50, 70);
        g.dispose();
        ImageIO.write(image, "png", dir.resolve("source.png").toFile());
        return image;
    }

    private void document() throws Exception
    {
        try (var doc = new PDDocument())
        {
            for (int i = 1; i <= 2; i++)
            {
                var page = new PDPage(new PDRectangle(240, 240));
                doc.addPage(page);
                try (var stream = new PDPageContentStream(doc, page))
                {
                    stream.addRect(10, 10, 220, 220);
                    stream.stroke();
                    stream.beginText();
                    stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 14);
                    stream.newLineAtOffset(24, 190);
                    stream.showText("Sample " + i);
                    stream.endText();
                    stream.drawImage(LosslessFactory.createFromImage(doc, photo()), 24, 24, 100, 80);
                }
            }
            doc.save(dir.resolve("input.pdf").toFile());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"rotate", "compress", "water", "delete", "extract", "merge", "insert", "raster"})
    void pdfEditing(String action) throws Exception
    {
        document();
        Path output = run("pdf." + action, Map.of("pages", "2", "text", "查阅", "at", "1"), "input.pdf", "input.pdf");
        try (var pdf = Loader.loadPDF(output.toFile()))
        {
            int expected = switch (action) {
                case "delete", "extract", "raster" -> 1;
                case "insert" -> 3;
                case "merge" -> 4;
                default -> 2;
            };
            assertEquals(expected, pdf.getNumberOfPages());
            if (action.equals("rotate")) assertEquals(90, pdf.getPage(1).getRotation());
            if (action.equals("extract")) assertTrue(new PDFTextStripper().getText(pdf).contains("Sample 2"));
        }
    }

    @Test
    void passwordRoundTrip() throws Exception
    {
        document();
        var locked = run("pdf.lock", Map.of("newpass", "sample"), "input.pdf");
        Files.move(locked, dir.resolve("protected.pdf"));
        assertThrows(IllegalArgumentException.class, () -> run("pdf.unlock", Map.of("password", "wrong"), "protected.pdf"));
        var unlocked = run("pdf.unlock", Map.of("password", "sample"), "protected.pdf");
        try (var pdf = Loader.loadPDF(unlocked.toFile())) { assertFalse(pdf.isEncrypted()); }
    }

    @ParameterizedTest
    @ValueSource(strings = {"split", "images", "render"})
    void multiPageFiles(String action) throws Exception
    {
        document();
        var file = run("pdf." + action, Map.of(), "input.pdf");
        try (var zip = new ZipFile(file.toFile())) { assertEquals(2, zip.size()); }
    }

    @Test
    void vectorExportAndPhotoImport() throws Exception
    {
        document();
        assertTrue(Files.readString(run("pdf.cad", Map.of(), "input.pdf")).contains("LINE"));
        var file = run("pdf.photo", Map.of(), "source.png");
        try (var pdf = Loader.loadPDF(file.toFile())) { assertEquals(1, pdf.getNumberOfPages()); }
    }

    @ParameterizedTest
    @ValueSource(strings = {"word", "excel", "ppt"})
    void officeRoundTrip(String action) throws Exception
    {
        document();
        var file = run("pdf." + action, Map.of(), "input.pdf").getFileName().toString();
        String operation = switch (action) {
            case "word" -> "pdf.docpdf";
            case "excel" -> "pdf.xlpdf";
            default -> "pdf.pptpdf";
        };
        var result = run(operation, Map.of(), file);
        try (var pdf = Loader.loadPDF(result.toFile()))
        {
            assertEquals(2, pdf.getNumberOfPages());
            if (!action.equals("ppt")) assertTrue(new PDFTextStripper().getText(pdf).contains("Sample"));
        }
    }

    @Test
    void legacyExcelAndPowerPoint() throws Exception
    {
        try (var book = new HSSFWorkbook(); var output = Files.newOutputStream(dir.resolve("source.xls")))
        {
            book.createSheet("报表").createRow(0).createCell(0).setCellValue("旧版数据");
            book.write(output);
        }
        var excel = run("pdf.xlpdf", Map.of(), "source.xls");
        try (var pdf = Loader.loadPDF(excel.toFile()))
        {
            assertTrue(new PDFTextStripper().getText(pdf).contains("旧版数据"));
        }
        try (var slides = new HSLFSlideShow(); var output = Files.newOutputStream(dir.resolve("source.ppt")))
        {
            slides.createSlide().createTextBox().setText("Office");
            slides.write(output);
        }
        var ppt = run("pdf.pptpdf", Map.of(), "source.ppt");
        try (var pdf = Loader.loadPDF(ppt.toFile())) { assertEquals(1, pdf.getNumberOfPages()); }
    }

    @Test
    void chineseWatermarkAndPictureMode() throws Exception
    {
        assertEquals(-1, ToolFonts.watermark(16).canDisplayUpTo("仅供查阅"));
        document();
        var pdf = run("pdf.water", Map.of("text", "仅供查阅"), "input.pdf");
        var word = run("pdf.word", Map.of("mode", "整页图片"), pdf.getFileName().toString());
        try (var in = Files.newInputStream(word); var doc = new XWPFDocument(in))
        {
            assertEquals(2, doc.getAllPictures().size());
        }
    }

    @Test
    void csvAndWordContent() throws Exception
    {
        document();
        var excel = run("pdf.excel", Map.of("pages", "1"), "input.pdf");
        var csv = run("pdf.csv", Map.of(), excel.getFileName().toString());
        assertTrue(Files.readString(csv).contains("Sample 1"));
        Files.writeString(dir.resolve("sample.txt"), "有据工具箱");
        var word = run("pdf.txt", Map.of(), "sample.txt");
        try (var in = Files.newInputStream(word); var doc = new XWPFDocument(in))
        {
            assertEquals("有据工具箱", doc.getParagraphs().get(0).getText());
        }
        var result = run("pdf.docpdf", Map.of(), word.getFileName().toString());
        try (var pdf = Loader.loadPDF(result.toFile()))
        {
            assertTrue(new PDFTextStripper().getText(pdf).contains("有据工具箱"));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"scan", "bead", "compress", "format", "join", "grid", "resize", "id", "water", "repair"})
    void images(String action) throws Exception
    {
        photo();
        String[] inputs = action.equals("join") ? new String[]{"source.png", "source.png"} : new String[]{"source.png"};
        var path = run("img." + action, Map.of("text", "预览", "width", "42", "size", "一寸", "format", "JPG"), inputs);
        if (action.equals("grid"))
        {
            try (var zip = new ZipFile(path.toFile())) { assertEquals(9, zip.size()); }
            return;
        }
        var image = ImageIO.read(path.toFile());
        assertNotNull(image);
        if (action.equals("resize")) assertEquals(42, image.getWidth());
        if (action.equals("join")) assertEquals(320, image.getHeight());
    }

    @Test
    void queries() throws Exception
    {
        var params = Map.of("text", "0 9 * * 1-5", "length", "24", "from", "CNY", "to", "USD", "date", "2024-02-10");
        var fx = new ToolJob(dir, new ToolRequest("query.fx", params, List.of()));
        assertTrue(queries.exchange(fx, "{\"rates\":{\"USD\":0.15}}").startsWith("15.0000 USD"));
        assertTrue(queries.oil("北京", "<table><tr><td>北京</td><td>7.5</td><td>8</td><td>9</td><td>7</td></tr></table>")
                .contains("7.5"));
        assertEquals(24, worker.run(dir, new ToolRequest("query.password", params, List.of())).text().length());
        assertEquals(6, worker.run(dir, new ToolRequest("query.cron", params, List.of())).text().lines().count());
        assertTrue(worker.run(dir, new ToolRequest("query.calendar", params, List.of())).text().contains("初一"));
    }
}
