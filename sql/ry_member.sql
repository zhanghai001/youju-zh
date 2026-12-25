-- 在 ruoyi-member 使用的会员库执行，可重复运行。
CREATE TABLE IF NOT EXISTS member_user (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '会员主键',
  app_id VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '微信小程序 AppID',
  open_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL COMMENT '用户在当前小程序下的 OpenID，注销后清空',
  union_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL COMMENT '用户在微信开放平台下的 UnionID，未返回时为空',
  nickname VARCHAR(32) NOT NULL DEFAULT '微信用户' COMMENT '会员昵称',
  avatar_file_id BIGINT DEFAULT NULL COMMENT '头像在文件服务中的文件 ID',
  phone VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL COMMENT '已绑定的手机号，含加号和国际区号',
  status TINYINT NOT NULL DEFAULT 0 COMMENT '会员状态，0 正常，1 停用，2 已注销',
  privacy_version VARCHAR(32) NOT NULL COMMENT '会员已同意的隐私协议版本',
  agreed_at DATETIME NOT NULL COMMENT '同意当前记录的隐私协议版本的时间',
  last_login_at DATETIME NOT NULL COMMENT '最近一次成功登录时间',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '会员记录创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '会员记录最近更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_member_app_open (app_id, open_id),
  UNIQUE KEY uk_member_phone (phone)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='微信小程序会员表';
