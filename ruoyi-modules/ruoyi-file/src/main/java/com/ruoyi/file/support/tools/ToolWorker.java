package com.ruoyi.file.support.tools;

import com.ruoyi.file.domain.dto.ToolRequest;
import com.ruoyi.file.domain.vo.ToolResult;
import java.nio.file.Path;
import org.springframework.stereotype.Component;

/** 工具算法入口。权限、文件归属和存储生命周期由业务层统一管理。 */
@Component
public class ToolWorker
{
    private final QueryTools queries;

    public ToolWorker(QueryTools queries)
    {
        this.queries = queries;
    }

    public ToolResult run(Path folder, ToolRequest request) throws Exception
    {
        ToolJob job = new ToolJob(folder, request);
        if (job.action().startsWith("query.")) return queries.run(job);
        if (job.action().startsWith("pdf.")) return ToolJob.output(PdfTools.process(job));
        if (job.action().startsWith("img.")) return ToolJob.output(ImageTools.process(job));
        if (job.action().startsWith("av.")) return MediaTools.process(job);
        throw new IllegalArgumentException("不支持的工具类型");
    }
}
