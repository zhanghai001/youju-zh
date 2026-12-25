package com.ruoyi.file.support.tools;

import java.awt.Font;
import java.awt.FontFormatException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** PDF 字体嵌入和图片、视频水印使用同一份中文字体。 */
final class ToolFonts
{
    private static final String CONFIG = System.getenv("YOUJU_FONT");
    private static final Path FILE = Path.of(CONFIG == null || CONFIG.isBlank() ? "C:/Windows/Fonts/simhei.ttf" : CONFIG);
    private static volatile Font cached;

    private ToolFonts() {}

    static Path file()
    {
        if (!Files.isRegularFile(FILE)) throw new IllegalArgumentException("请配置中文 TrueType 字体 YOUJU_FONT");
        return FILE;
    }

    static Font watermark(int size)
    {
        Font font = cached;
        if (font == null)
        {
            try
            {
                font = Files.isRegularFile(FILE) ? Font.createFont(Font.TRUETYPE_FONT, FILE.toFile())
                        : new Font(Font.SANS_SERIF, Font.PLAIN, 12);
                cached = font;
            }
            catch (FontFormatException | IOException e)
            {
                throw new IllegalArgumentException("无法加载中文水印字体", e);
            }
        }
        return font.deriveFont(Font.BOLD, (float) size);
    }
}
