package com.ruoyi.file.service;

import com.ruoyi.system.api.domain.dto.FileQuery;
import com.ruoyi.file.controller.SysFileController;
import com.ruoyi.common.security.annotation.RequiresLogin;
import java.io.InputStream;
import java.util.List;
import java.util.Set;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.core.annotation.AnnotatedElementUtils;

import static org.junit.jupiter.api.Assertions.*;

class FileMapperContractTest
{
    @Test
    void allMappersParseAndEmptyIdListCannotSelectAll() throws Exception
    {
        Configuration config = new Configuration();
        for (String name : List.of("SysFileMapper", "FileUploadSessionMapper", "FileUploadPartMapper"))
        {
            String resource = "mapper/file/" + name + ".xml";
            try (InputStream input = getClass().getClassLoader().getResourceAsStream(resource))
            {
                assertNotNull(input);
                new XMLMapperBuilder(input, config, resource, config.getSqlFragments()).parse();
            }
        }
        FileQuery query = new FileQuery();
        query.setFileIds(List.of());
        String sql = config.getMappedStatement("com.ruoyi.file.mapper.SysFileMapper.selectFileList").getBoundSql(query).getSql();
        assertTrue(sql.contains("1 = 0"));
        assertTrue(config.hasStatement("com.ruoyi.file.mapper.FileUploadSessionMapper.lockSessionById"));
    }

    @Test
    void onlyExplicitPublicReadEndpointsMaySkipLogin()
    {
        Set<String> publicMethods = Set.of("publicPreview", "publicDownload");
        for (var method : SysFileController.class.getDeclaredMethods())
        {
            if (AnnotatedElementUtils.hasAnnotation(method, RequestMapping.class))
            {
                if (publicMethods.contains(method.getName()))
                    assertNull(method.getAnnotation(RequiresLogin.class), method.getName());
                else assertNotNull(method.getAnnotation(RequiresLogin.class), method.getName());
            }
        }
    }
}
