package com.ruoyi.file.support.tools;

import java.io.Closeable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

/** Word 段落及工作表排版。按字体实际宽度换行，嵌入字体子集以保留可检索文字。 */
final class PdfLayout implements Closeable
{
    private static final float MARGIN = 36;
    private final PDDocument doc;
    private final PDRectangle paper;
    private final PDType0Font font;
    private PDPageContentStream stream;
    private float y;

    PdfLayout(PDDocument doc, PDRectangle paper) throws IOException
    {
        this.doc = doc;
        this.paper = paper;
        font = PDType0Font.load(doc, ToolFonts.file().toFile());
    }

    void newPage() throws IOException
    {
        if (stream != null) stream.close();
        if (doc.getNumberOfPages() >= 500) throw new IllegalArgumentException("文档超过 500 页");
        PDPage page = new PDPage(paper);
        doc.addPage(page);
        stream = new PDPageContentStream(doc, page);
        y = paper.getHeight() - MARGIN;
    }

    private List<String> wrap(String value, float size, float limit) throws IOException
    {
        List<String> lines = new ArrayList<>();
        for (String paragraph : value.split("\\R", -1))
        {
            StringBuilder line = new StringBuilder();
            float width = 0;
            for (int i = 0; i < paragraph.length(); )
            {
                int code = paragraph.codePointAt(i);
                i += Character.charCount(code);
                String glyph = Character.isISOControl(code) ? " " : Character.toString(code);
                float advance;
                try { advance = size * font.getStringWidth(glyph) / 1000; }
                catch (IllegalArgumentException unsupported)
                {
                    glyph = "?";
                    advance = size * font.getStringWidth(glyph) / 1000;
                }
                if (width + advance > limit && !line.isEmpty())
                {
                    lines.add(line.toString());
                    line.setLength(0);
                    width = 0;
                }
                line.append(glyph);
                width += advance;
            }
            lines.add(line.toString());
        }
        return lines;
    }

    private void text(String line, float size, float x, float baseline) throws IOException
    {
        stream.beginText();
        stream.setFont(font, size);
        stream.newLineAtOffset(x, baseline);
        stream.showText(line);
        stream.endText();
    }

    void paragraph(String value, float fontSize, boolean center) throws IOException
    {
        float size = Math.max(7, Math.min(54, fontSize));
        for (String line : wrap(value, size, paper.getWidth() - 2*MARGIN))
        {
            if (stream == null || y < MARGIN + 1.4f*size) newPage();
            float x = center ? (paper.getWidth() - font.getStringWidth(line)*size/1000) / 2 : MARGIN;
            text(line, size, x, y-size);
            y -= size * 1.4f;
        }
        y -= 4;
    }

    void row(List<String> cells) throws IOException
    {
        if (cells.isEmpty()) return;
        float w = (paper.getWidth() - 2*MARGIN) / cells.size();
        var wrapped = new ArrayList<List<String>>();
        int count = 1;
        for (String value : cells)
        {
            List<String> lines = wrap(value, 9, w-8);
            wrapped.add(lines);
            count = Math.max(count, lines.size());
        }
        int start = 0;
        while (start < count)
        {
            if (stream == null || y < MARGIN + 19) newPage();
            int end = Math.min(count, start + (int)((y - MARGIN - 6)/13));
            float height = (end-start) * 13 + 6;
            for (int i = 0; i < cells.size(); i++)
            {
                float x = MARGIN + w*i;
                stream.addRect(x, y-height, w, height);
                stream.stroke();
                var lines = wrapped.get(i);
                for (int k = start; k < Math.min(end, lines.size()); k++)
                    text(lines.get(k), 9, x+4, y-13-(k-start)*13);
            }
            start = end;
            y -= height;
        }
    }

    void picture(byte[] data) throws IOException
    {
        var picture = PDImageXObject.createFromByteArray(doc, data, "image");
        float scale = Math.min(1, Math.min((paper.getWidth()-2*MARGIN)/picture.getWidth(),
                (paper.getHeight()-2*MARGIN)/picture.getHeight()));
        float height = picture.getHeight() * scale;
        if (stream == null || y < MARGIN + height) newPage();
        stream.drawImage(picture, MARGIN, y-height, picture.getWidth()*scale, height);
        y -= height + 6;
    }

    @Override
    public void close() throws IOException
    {
        if (stream != null) stream.close();
    }
}
