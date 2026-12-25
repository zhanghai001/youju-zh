package com.ruoyi.file.controller;

import com.ruoyi.file.service.IToolService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthEndpoint;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ToolControllerTest
{
    @Test
    void reportsRecoveryWithoutRevealingHealthDetails() throws Exception
    {
        var endpoint = mock(HealthEndpoint.class);
        when(endpoint.health()).thenReturn(Health.down().withDetail("redis", "offline").build(), Health.up().build());
        var mvc = MockMvcBuilders.standaloneSetup(new ToolController(mock(IToolService.class), endpoint)).build();

        mvc.perform(get("/tools/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("unavailable"))
                .andExpect(jsonPath("$.data.redis").doesNotExist());
        mvc.perform(get("/tools/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ok"));
    }
}
