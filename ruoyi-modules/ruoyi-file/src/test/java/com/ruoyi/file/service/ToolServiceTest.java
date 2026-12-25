package com.ruoyi.file.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.file.domain.ToolFile;
import com.ruoyi.file.domain.dto.ToolRequest;
import com.ruoyi.file.domain.vo.ToolDownload;
import com.ruoyi.file.mapper.ToolFileMapper;
import com.ruoyi.file.service.impl.ToolServiceImpl;
import com.ruoyi.file.support.ToolStorage;
import com.ruoyi.file.support.tools.QueryTools;
import com.ruoyi.file.support.tools.ToolWorker;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ToolServiceTest
{
    private final String token = "mp_7_" + UUID.randomUUID();
    private final String authorization = "Bearer " + token;
    private final ToolStorage storage = mock(ToolStorage.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class, RETURNS_DEEP_STUBS);
    private SqlSession session;
    private ToolFileMapper files;

    @BeforeEach
    void setUp() throws Exception
    {
        JdbcDataSource db = new JdbcDataSource();
        db.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL");
        var config = new MybatisConfiguration(new Environment("test", new JdbcTransactionFactory(), db));
        config.setMapUnderscoreToCamelCase(false);
        config.addMapper(ToolFileMapper.class);
        session = new MybatisSqlSessionFactoryBuilder().build(config).openSession(true);
        try (var statement = session.getConnection().createStatement())
        {
            statement.execute(Files.readString(Path.of("../../sql/ry_tool_file.sql")));
        }
        files = session.getMapper(ToolFileMapper.class);
        when(redis.opsForValue().get("member:session:7")).thenReturn(token);
    }

    @AfterEach
    void close()
    {
        session.close();
    }

    private IToolService service(ToolWorker worker)
    {
        var service = new ToolServiceImpl(storage, worker, redis);
        ReflectionTestUtils.setField(service, "baseMapper", files);
        return service;
    }

    @Test
    void queryCannotProcessMemberFiles() throws Exception
    {
        var worker = mock(ToolWorker.class);
        var service = service(worker);
        var job = new ToolRequest("pdf.word", Map.of(), List.of("file.pdf"));
        assertThrows(IllegalArgumentException.class, () -> service.query(job));
        assertThrows(IllegalArgumentException.class, () -> service.query(new ToolRequest("query.qr", Map.of(), job.files())));
        assertThrows(SecurityException.class, () -> service.process(null, job));
        assertThrows(SecurityException.class, () -> service.download(null, "result.pdf"));
        verifyNoInteractions(worker, storage);
    }

    @Test
    void uploadChecksOwnershipPurposeAndExpiryAndCleansOnlyExpiredRows() throws Exception
    {
        var service = service(mock(ToolWorker.class));
        var part = new MockMultipartFile("file", new byte[]{1, 2});
        String key = "a".repeat(32) + ".pdf";
        when(storage.put(eq(7L), eq(false), eq("pdf"), any(), eq(2L))).thenReturn(key);
        assertEquals(key, service.upload(authorization, part, "pdf"));
        ToolFile row = files.selectById(key);
        assertEquals(7L, row.getMemberId());
        assertEquals(2L, row.getFileSize());
        assertFalse(row.getOutput());
        assertTrue(row.getExpireAt() > System.currentTimeMillis());
        assertThrows(IllegalArgumentException.class, () -> service.download(authorization, key));
        row.setOutput(true);
        row.setMemberId(8L);
        files.updateById(row);
        assertThrows(IllegalArgumentException.class, () -> service.download(authorization, key));
        row.setMemberId(7L);
        row.setExpireAt(1L);
        files.updateById(row);
        assertThrows(IllegalArgumentException.class, () -> service.download(authorization, key));
        verify(storage, never()).get(any());
        verify(storage, never()).getLegacy(anyLong(), anyBoolean(), anyString());
        row.setFileKey("b".repeat(32) + ".pdf");
        row.setExpireAt(System.currentTimeMillis() + 60000);
        files.insert(row);
        service.cleanExpiredFiles();
        assertNull(files.selectById(key));
        assertNotNull(files.selectById(row.getFileKey()));
        verify(storage).expire();
    }

    @Test
    void failedRegistrationRemovesTheUploadedObject() throws Exception
    {
        var service = service(mock(ToolWorker.class));
        var brokenMapper = mock(ToolFileMapper.class);
        ReflectionTestUtils.setField(service, "baseMapper", brokenMapper);
        var part = new MockMultipartFile("file", new byte[]{1});
        String key = "d".repeat(32) + ".png";
        when(storage.put(eq(7L), eq(false), eq("png"), any(), eq(1L))).thenReturn(key);
        when(brokenMapper.insert(any(ToolFile.class))).thenThrow(new IllegalStateException("写入失败"));
        assertThrows(IllegalStateException.class, () -> service.upload(authorization, part, "png"));
        verify(storage).remove(7, false, key);
    }

    @Test
    void missingMetadataChecksOnlyLegacyPath() throws Exception
    {
        var service = service(mock(ToolWorker.class));
        String key = "c".repeat(32) + ".png";
        when(storage.getLegacy(7, true, key)).thenReturn(new ToolDownload(InputStream.nullInputStream(), 0));
        try (var download = service.download(authorization, key))
        {
            assertEquals(0, download.size());
        }
        verify(storage, never()).get(any());
    }

    @Test
    void fileServiceExecutesBundledToolsAndScopesFilesByMember() throws Exception
    {
        var mapper = new ObjectMapper();
        var worker = new ToolWorker(new QueryTools(mapper));
        var service = service(worker);
        var calendar = mapper.valueToTree(service.calendar(2024, 2));
        assertEquals(29, calendar.path("days").size());
        var qr = new ToolRequest("query.qr", Map.of("text", "有据"), List.of());
        assertTrue(mapper.valueToTree(service.query(qr)).path("image").asText().startsWith("iVBOR"));
        byte[] content = "样例".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        when(storage.put(eq(7L), eq(false), eq("txt"), any(), anyLong())).thenReturn("test.txt");
        service.upload(authorization, new MockMultipartFile("file", content), "txt");
        when(storage.get(argThat(file -> file.getFileKey().equals("test.txt") && !file.getOutput())))
                .thenReturn(new ToolDownload(new ByteArrayInputStream(content), content.length));
        when(storage.put(eq(7L), eq(true), eq("docx"), any(InputStream.class), anyLong())).thenAnswer(call -> {
            InputStream stream = call.getArgument(3);
            assertArrayEquals(new byte[]{80, 75}, stream.readNBytes(2));
            return "test.docx";
        });
        var job = new ToolRequest("pdf.txt", Map.of(), List.of("test.txt"));
        var result = mapper.valueToTree(service.process(authorization, job));
        assertEquals("test.docx", result.path("key").asText());
        assertTrue(files.selectById("test.docx").getOutput());
    }
}
