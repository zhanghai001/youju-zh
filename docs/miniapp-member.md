# 微信小程序会员后端

## 代码分层

- `MemberController` 校验 DTO、调用 `IMemberUserService`、返回 VO。登录凭证字段沿用 `access_token` 和 `expires_in`。
- `MemberUserServiceImpl` 编排微信请求、会话和数据库事务。微信 HTTP 调用在登录事务外完成。
- `MemberUserMapper` 继承 MyBatis-Plus 的 `BaseMapper<MemberUser>`。普通查询与更新使用 Lambda 条件，注册、行锁和登录记录使用 `mapper/member/MemberUserMapper.xml`。
- `MemberFileController` 处理上传下载协议，`MemberFileServiceImpl` 校验会员身份、文件归属和头像格式，底层沿用 `ISysFileService` 与 `SysFileMapper`。

会员模块沿用单数据源 `spring.datasource`。MyBatis-Plus 默认扫描 `classpath*:/mapper/**/*.xml`，若公共配置覆盖了扫描路径，需让它包含上述 XML。

## 启动

1. 在 MySQL 8 会员库执行 [ry_member.sql](../sql/ry_member.sql)。当前只接一个小程序，微信身份与资料同表，以 app_id、open_id 联合唯一。后台 sys_user 不变。
2. 启动会员服务前设置 NACOS_ADDR、NACOS_NAMESPACE、NACOS_USERNAME、NACOS_PASSWORD，与网关及文件服务使用同一个命名空间。默认环境 dev，读取公共 application-dev.yml 和 ruoyi-member-dev.yml。下方配置合并到后者。三个服务使用相同的 Redis 实例和库号。将实际凭证通过运行环境注入。
3. 执行 `mvn -pl ruoyi-gateway,ruoyi-modules/ruoyi-member,ruoyi-modules/ruoyi-file -am package`。启动更新后的网关、ruoyi-file 和 RuoYiMemberApplication（默认 9301）。网关代码已注册 /member/** 并去除一级前缀，沿用已有 /file/** 路由。不要重复配置会员路由或添加整段白名单。
4. 文件服务需要现有文件表、私有 MinIO 桶和可用的存储配置。按需在文件服务配置 spring.servlet.multipart.max-file-size 为 10MB、max-request-size 为 12MB，并核对代理限制。生产只公开 HTTPS 网关，配置微信 request、uploadFile、downloadFile 合法域名。对登录和上传设置限流。

```yaml
spring:
  datasource:
    url: ${MEMBER_DB_URL}
    username: ${MEMBER_DB_USER}
    password: ${MEMBER_DB_PASSWORD}
  data:
    redis:
      host: ${REDIS_HOST}
      port: ${REDIS_PORT:6379}
      password: ${REDIS_PASSWORD:}
      database: ${REDIS_DATABASE:0}
wechat:
  miniapp:
    app-id: ${WX_APP_ID}
    app-secret: ${WX_APP_SECRET}
member:
  privacy-version: "1.0"
```

## 网关接口

除隐私版本和微信登录外，全部携带 `Authorization: Bearer <access_token>`。常规成功响应读取 data，检查业务 code 和 HTTP 状态。401 时重新登录。会员 Token 为 Redis 中的随机会话凭证，有效期 604800 秒，重新登录使旧凭证失效。续期沿用原 Token。

| 方法和路径 | 参数或返回值 |
| --- | --- |
| GET /member/privacy | 获取 privacyVersion。协议正文和微信隐私授权弹窗由小程序提供 |
| POST /member/wx/login | JSON `{"code":"wx.login 的临时码","agreed":true,"privacyVersion":"1.0"}`，返回 access_token、expires_in（秒）、user |
| GET /member/me | 返回 id、nickname、avatarFileId、脱敏 phone |
| PUT /member/me | JSON `{"nickname":"小明"}`，最长 32 字符 |
| POST /member/wx/phone | JSON `{"code":"getPhoneNumber 回调的临时码"}`，每次用新码，与登录码不同。需要微信侧开通对应能力 |
| POST /file/member/upload | wx.uploadFile 使用 name=file，普通附件最大 10 MiB。头像在 formData 传 avatar=true，限 2 MiB、JPEG/PNG、边长最多 4096。返回字符串 fileId、相对 downloadUrl |
| PUT /member/avatar | 上传头像后 30 分钟内提交 `{"fileId":"42"}`，只接受本人上传的头像 |
| GET /file/member/download/{fileId} | 用 wx.downloadFile 携带 Token，头像使用返回的本地临时路径显示。文件仅本人可读 |
| POST /member/refresh | 续期，返回 expires_in |
| DELETE /member/logout | 退出当前会话 |
| DELETE /member/me | JSON `{"confirm":true}`，清除微信标识、手机号、头像关联和昵称，撤销登录。再次登录将创建新账号 |

## 联调检查

- 先展示与版本匹配的协议，用户同意后再提交登录。后端记录当前同意版本和时间，不替代微信端隐私授权。不要将 AppSecret、微信 access_token 或 session_key 发给小程序。
- 同一微信连续登录两次，确认会员 ID 一致、第一次的 Token 失效。用第二个账号尝试下载第一个账号的文件应失败。后台 Token 不能访问会员资料，会员 Token 不能访问后台接口。
- 现阶段手机号明文存库、返回脱敏。上线前根据数据保护需求确定加密方案、协议内容及文件保留期限。注销不自动删除 MinIO 对象。手工冻结账号时同步删除 Redis 的 member:session:<id>，文件服务仅校验会话，不查会员库。
- 本地测试使用 H2、模拟微信响应和模拟 Redis。真机联调需使用真实微信凭证、MySQL、Redis、Nacos 和 MinIO。
