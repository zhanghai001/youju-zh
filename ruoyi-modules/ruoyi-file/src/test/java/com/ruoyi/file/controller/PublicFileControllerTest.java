package com.ruoyi.file.controller;

import com.ruoyi.file.service.ISysFileService;
import com.ruoyi.system.api.domain.SysFile;
import java.io.ByteArrayInputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class PublicFileControllerTest
{
    private ISysFileService service;
    private MockMvc mvc;

    @BeforeEach
    void setUp()
    {
        service = mock(ISysFileService.class);
        SysFileController controller = new SysFileController();
        ReflectionTestUtils.setField(controller, "sysFileService", service);
        mvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    void anonymousPreviewStreamsPublicFileWithoutUsingPrivateRead() throws Exception
    {
        SysFile file = new SysFile();
        file.setOriginalName("avatar.png");
        file.setFileSize(3L);
        file.setContentType("image/png");
        when(service.selectPublicFileById(42L)).thenReturn(file);
        when(service.openPublicFile(42L)).thenAnswer(call -> new ByteArrayInputStream(new byte[] {1, 2, 3}));
        mvc.perform(get("/public/preview/42"))
                .andExpect(status().isOk()).andExpect(content().bytes(new byte[] {1, 2, 3}))
                .andExpect(header().string("Content-Type", "image/png"))
                .andExpect(header().string("Content-Security-Policy", "sandbox"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));
        mvc.perform(get("/public/download/42"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "attachment; filename*=UTF-8''avatar.png"));
        verify(service, never()).selectFileById(any());
        verify(service, never()).openFile(any());
    }

    @Test
    void privateOrDeletedFileIsNotExposedByPublicRoutes() throws Exception
    {
        mvc.perform(get("/public/preview/42")).andExpect(status().isNotFound());
        mvc.perform(get("/public/download/42")).andExpect(status().isNotFound());
        verify(service, never()).openPublicFile(any());
    }

    @Test
    void publicReadRoutesDoNotAcceptWriteMethods() throws Exception
    {
        mvc.perform(post("/public/preview/42")).andExpect(status().isMethodNotAllowed());
        mvc.perform(delete("/public/download/42")).andExpect(status().isMethodNotAllowed());
        verifyNoInteractions(service);
    }
}
