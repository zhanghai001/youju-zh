package com.ruoyi.file.support.tools;

import java.awt.geom.Point2D;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.apache.pdfbox.contentstream.PDFGraphicsStreamEngine;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;

/** 将 PDF 直线和矩形按原页码写到独立的 DXF 图层。 */
final class DxfWriter extends PDFGraphicsStreamEngine
{
    private final int layer;
    private final StringBuilder lines;
    private Point2D start;
    private Point2D current;

    private DxfWriter(PDPage page, int layer, StringBuilder lines)
    {
        super(page);
        this.layer = layer;
        this.lines = lines;
    }

    static Path export(PDDocument doc, List<Integer> indices, Path folder) throws IOException
    {
        var lines = new StringBuilder();
        for (int index : indices)
        {
            PDPage page = doc.getPage(index);
            new DxfWriter(page, index + 1, lines).processPage(page);
        }
        if (lines.isEmpty()) throw new IllegalArgumentException("未找到可导出的直线或矩形");
        Path path = folder.resolve("drawing.dxf");
        Files.writeString(path, "0\nSECTION\n2\nENTITIES\n" + lines + "0\nENDSEC\n0\nEOF\n");
        return path;
    }

    private void edge(Point2D a, Point2D b)
    {
        if (a == null || b == null || a.equals(b)) return;
        if (lines.length() > 32000000) throw new IllegalArgumentException("线段过多，请减少页数");
        lines.append("0\nLINE\n8\n").append(layer).append("\n10\n").append(a.getX())
                .append("\n20\n").append(a.getY()).append("\n11\n").append(b.getX())
                .append("\n21\n").append(b.getY()).append('\n');
    }

    @Override public void appendRectangle(Point2D a, Point2D b, Point2D c, Point2D d)
    {
        edge(a, b);
        edge(b, c);
        edge(c, d);
        edge(d, a);
        start = current = a;
    }

    @Override public void moveTo(float x, float y) { start = current = new Point2D.Float(x, y); }
    @Override public void lineTo(float x, float y)
    {
        Point2D next = new Point2D.Float(x, y);
        edge(current, next);
        current = next;
    }
    @Override public void curveTo(float a, float b, float c, float d, float x, float y) { current = new Point2D.Float(x, y); }
    @Override public Point2D getCurrentPoint() { return current; }
    @Override public void closePath() { edge(current, start); current = start; }
    @Override public void endPath() { current = start = null; }
    @Override public void strokePath() { endPath(); }
    @Override public void fillPath(int rule) { endPath(); }
    @Override public void fillAndStrokePath(int rule) { endPath(); }
    @Override public void drawImage(PDImage image) {}
    @Override public void clip(int rule) {}
    @Override public void shadingFill(COSName name) {}
}
