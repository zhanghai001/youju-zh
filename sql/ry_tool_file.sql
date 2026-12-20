-- 在 ruoyi-file 使用的业务库执行，可重复运行。
CREATE TABLE IF NOT EXISTS sys_tool_file (
  file_key VARCHAR(41) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '临时文件标识',
  member_id BIGINT NOT NULL COMMENT '所属会员',
  is_output TINYINT(1) NOT NULL COMMENT '0 输入文件，1 处理结果',
  file_size BIGINT NOT NULL COMMENT '字节数',
  expire_at BIGINT NOT NULL COMMENT '过期时间，Unix 毫秒',
  PRIMARY KEY (file_key),
  KEY idx_tool_file_expire (expire_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='工具箱临时文件元数据';
