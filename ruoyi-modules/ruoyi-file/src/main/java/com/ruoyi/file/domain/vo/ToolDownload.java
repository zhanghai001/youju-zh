package com.ruoyi.file.domain.vo;

import java.io.IOException;
import java.io.InputStream;

public record ToolDownload(InputStream stream, long size) implements AutoCloseable
{
    @Override
    public void close() throws IOException
    {
        stream.close();
    }
}
