package com.ruoyi.file.service;

import com.ruoyi.common.core.domain.R;
import com.ruoyi.system.api.RemoteFileService;
import com.ruoyi.system.api.domain.SysFile;
import com.ruoyi.system.api.handler.RemoteExcelImageHandler;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ExcelFileBusinessTest
{
    @Test
    void embeddedImageUsesRegisteredImportBusiness()
    {
        RemoteFileService remote = mock(RemoteFileService.class);
        SysFile file = new SysFile();
        file.setPreviewUrl("http://localhost:9300/public/preview/42");
        when(remote.uploadForBusiness(any(), eq("Import"), eq("excel"), isNull())).thenReturn(R.ok(file));
        assertEquals(file.getPreviewUrl(), new RemoteExcelImageHandler(remote).upload(new byte[] {1}, "png"));
        verify(remote).uploadForBusiness(any(), eq("Import"), eq("excel"), isNull());
        verify(remote, never()).upload(any());
    }
}
