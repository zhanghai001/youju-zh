# 文件模块重构

## 当前状态

- 代码重构已实现；原有 `/upload` 的 `name`、`url` 返回字段保留。
- 2026-12-06 已在虚拟机 192.168.241.128 的 `ry-cloud` 中新增三张表，未修改其他业务表。
- 2026-12-06 已从官方最后发布 tag 的源码交叉编译 Linux/amd64，并在虚拟机构建与启动 `local/minio:RELEASE.2025-10-15T17-29-55Z`；未使用第三方预构建 MinIO 镜像。
- Docker 已启用开机自启，容器 `minio` 使用 `restart: unless-stopped`，数据持久化到 `/opt/minio/data`。已验证仅重启 MinIO 容器后数据仍可读，没有重启虚拟机。
- API 为 `http://192.168.241.128:9000`，控制台为 `http://192.168.241.128:9001`；健康与就绪接口返回 200。已创建私有桶 `youju-files`，真实上传/下载的 SHA-256 一致、匿名下载返回 403、删除返回 204。
- VM 上 Compose 与凭据文件位于 `/opt/minio/runtime/`；`.env` 权限为 600，管理员账号 `youju_minio`，密码为独立随机值，未提交到仓库。应用后续应使用限定到业务桶的账号，不应长期使用根凭据。
- 当前为开发 VM 单节点部署，CentOS 7 的旧内核触发 MinIO 性能警告；不要据此视为生产级高可用部署。
- Nacos 的线上配置尚未修改，文件服务尚未启动联调。请勿把编译/单元测试通过当作联调完成。

## 模块边界

| 模块 | 职责 |
| --- | --- |
| ruoyi-api-system | 共享 `SysFile`、`FileQuery`、业务枚举、Feign 文件接口和降级实现 |
| ruoyi-file | 上传、元数据存储、业务校验、MinIO 读写、分片会话、下载/预览和清理 |
| ruoyi-common-security | 沿用已有登录校验和用户上下文 |
| ruoyi-system | 头像以 `user/images` 上传并绑定当前用户 ID，返回可匿名展示的 URL |

新文件统一写 MinIO，不再提供本地上传实现。旧本地文件不会自动搬迁或补录；有历史数据时，需要单独迁移。旧静态目录映射仅在 `file.legacy-local-enabled=true` 时启用，且要求保留原 `file.path` 和 `file.prefix`。

## 数据模型

- `sys_file`：文件 ID、一级/二级业务、`biz_id`、原名、对象名、桶、大小、后缀、MIME、ETag、客户端 hash、预览/下载地址、上传类型、创建人、时间、软删除状态。
- `sys_file_upload`：分片会话、文件预期信息、分片大小/总数、进度、完成后的文件 ID、过期时间。
- `sys_file_upload_part`：每个分片的顺序、临时对象 key、大小、ETag；`upload_id + part_number` 唯一。

`biz_id` 使用 `VARCHAR(128)`，兼容数值主键、UUID 和业务单号。目前允许为空，便于先上传后创建业务记录；是否必须绑定以及补绑接口待确认。

业务枚举位于共享 API 的 `FilePrimaryBusiness` 和 `FileSecondaryBusiness`。二级枚举绑定一级，上传强校验父子关系。输入不区分大小写，落库使用以下规范代码：

| 一级代码 | 二级代码 | 用途 | 匿名读取 |
| --- | --- | --- | --- |
| `user` | `images` | 用户头像，`biz_id` 为当前用户 ID | 允许 |
| `Import` | `excel` | Excel 导入内嵌图片 | 允许 |
| `COMMON` | `GENERAL` | 兼容未提供分类的旧上传接口 | 不允许 |

Excel 通用图片处理器只能取得图片字节和扩展名，无法取得导入记录 ID，所以暂不伪造 `biz_id`。若需要绑定具体导入记录，应扩展导入上下文或提供后续绑定入口。新增业务由开发者维护枚举，二级枚举默认不开放匿名读取，必须显式启用。

## HTTP 接口

以下路径是文件服务内部路径；通过网关时前加 `/file`。除表中明确标注的公开读取接口，其他接口均要求有效登录信息。

| 方法 | 路径 | 用途 |
| --- | --- | --- |
| POST | `/upload` | multipart `file`，可传 `primaryBiz`、`secondaryBiz`、`bizId` |
| DELETE | `/delete?fileUrl=...` | 兼容旧调用，仅删除表内可识别的文件 |
| GET | `/info/{fileId}` | 按 ID 查询单个元数据 |
| POST | `/list` | JSON 条件查询，支持 `fileIds`、`primaryBiz`、`secondaryBiz`、`bizId` 组合 |
| POST | `/list/by-ids` | JSON `{ "fileIds": [1, 2] }`，最多 200 个 ID |
| GET | `/list/by-business` | 按业务 ID、一级业务或二级业务查询，可组合 |
| GET | `/preview/{fileId}` | 流式预览，浏览器能否展示取决于文件格式 |
| GET | `/download/{fileId}` | 单文件流式下载 |
| GET | `/public/preview/{fileId}` | 匿名预览，仅限注册为公开的业务；私有文件和已删除文件返回 404 |
| GET | `/public/download/{fileId}` | 匿名下载，使用相同业务公开策略 |
| POST | `/download/zip` | JSON `{ "fileIds": [1, 2] }`，流式 ZIP；用 ID 前缀避免同名冲突 |
| DELETE | `/{fileId}` | 按 ID 删除：元数据软删除，随后清理对象 |
| POST | `/chunk/init` | 创建分片会话 |
| POST | `/chunk/{uploadId}/{partNumber}` | multipart `file` 上传一个分片，序号从 1 开始 |
| GET | `/chunk/{uploadId}` | 已上传分片、总数、进度、状态和完成文件 ID |
| POST | `/chunk/{uploadId}/complete` | 校验并合并，生成 `sys_file` 记录 |
| DELETE | `/chunk/{uploadId}` | 取消未完成上传，删除临时分片 |

分片初始化示例：

```json
{
  "fileName": "archive.zip",
  "fileSize": 15728640,
  "chunkSize": 10485760,
  "contentType": "application/zip",
  "primaryBiz": "COMMON",
  "secondaryBiz": "GENERAL",
  "bizId": "record-123"
}
```

默认分片 10 MiB，可设 5-100 MiB；非末片必须等于 `chunkSize`，末片必须等于剩余长度；文件总上限默认 10 GiB，可配置。普通请求上限由 Spring multipart 配置决定，示例为 100 MB。

公开业务的普通上传与分片合并均返回 `/public/preview/{fileId}` 与 `/public/download/{fileId}`。网关仅为对应的 GET 路径跳过登录验证并清除客户端身份头，不需要在 Nacos 额外添加宽泛白名单。文件服务每次读取均重新核对数据库中的业务组合和删除状态；MinIO 桶保持私有。公开不代表允许匿名列举、修改或删除，删除仍要求上传人或管理员权限。已有未分类记录不会自动改成公开。

## 续传与一致性

客户端持久保存 `uploadId`，重新连接或服务重启后，查询已上传片号，仅补传缺失分片。重传同一片会替换该片，已完成的合并请求在会话保留期内返回相同文件记录。

会话默认保留 24 小时；后台每小时清理至多 100 个过期会话，包括其临时对象。已完成会话保留期间用于幂等，过期后删除会话，不删除正式文件。分片、完成、取消通过数据库行锁串行化，同会话的并行请求会等待。

普通上传/合并事务失败时补偿删除目标对象；分片先写独立新对象，数据库提交后再删旧片。正式文件先软删除，提交后删对象；删除失败由后台扫描 `del_flag=2 AND status=1` 重试。文件记录状态 0=有效，1=待物理删除，2=对象已删。

数据库与 MinIO 没有跨系统原子事务。进程被强制终止或补偿请求失败仍可能留下未被表记录引用的对象；日志记录对象 key，正式生产建议再加孤立对象巡检。`fileHash` 目前是客户端声明值，不作为可信校验或秒传依据；ETag 也不等同完整文件 MD5。

## 配置与部署

1. 文件表脚本：`sql/ry_file_20261206.sql`。使用 `CREATE TABLE IF NOT EXISTS`，不会清空已有数据；已有同名表的结构升级需另写增量脚本。
2. MinIO 部署定义：`docker/minio/compose.yml`。`.env.example` 已设置本地源码构建镜像 tag，必须先完成镜像构建；真实凭据不应提交仓库。
3. Nacos 配置参考 `docker/minio/ruoyi-file-dev.yml.example`，合并进现有 `ruoyi-file-dev.yml`，不要覆盖共享 Redis 等现有配置。
4. `file.domain` 必须是浏览器可达的文件服务基础地址，使用网关时包含 `/file`。表里保存稳定业务接口地址，不保存会过期的 MinIO 签名 URL。
5. 启动后验证普通上传、分片续传、合并后内容一致、ZIP、重启恢复、删除重试和权限隔离。虚拟机不会因本次操作被重启。

## 待业务确认

1. 已按业务方确认注册 `user/images` 和 `Import/excel`；一级/二级只是业务分类，后续新增由业务方维护枚举。`COMMON/GENERAL` 仅保留旧调用兼容。
2. 已确认需要附件随业务记录共享权限。当前两类业务通过公开读取地址共享；未来新增私有业务需要明确记录访问校验入口后接入，不能直接移除上传人限制而暴露给所有登录用户。
3. 已确认头像和 Excel 导入内嵌图片允许匿名查看；已实现专用公开预览/下载接口，直接 `<img src>` 无需请求头 token。其他业务不自动公开。
4. `biz_id` 是否必填，是否支持文件重复绑定多个业务记录。当前一条文件记录绑定至多一条业务记录。
5. 已确认使用官方最后发布 tag `RELEASE.2025-10-15T17-29-55Z` 的源码构建镜像，不使用第三方预构建 MinIO 镜像。源码 commit 为 `9e49d5e7a648f00e26f2246f4dc28e6b07f8c84a`，Go toolchain 为 1.24.8。`docker/minio/build-source.ps1` 校验源码包并交叉编译 Linux/amd64；`Dockerfile.runtime` 使用静态二进制、CA 证书和原始 LICENSE 创建运行镜像。运行镜像需要在构建目录补充可信系统的 `ca-certificates.crt`，再执行 Docker build。

## 验证

2026-12-06 执行根项目 `mvn test`，22 个模块构建成功，25 个测试通过（文件模块 22、网关 2、系统头像 1）。这不代表外部服务的完整链路联调已经完成。

```text
mvn -pl ruoyi-modules/ruoyi-file,ruoyi-modules/ruoyi-system,ruoyi-gateway -am test
```

测试覆盖普通上传元数据、生成 ID 后构建 URL、事务回滚补偿、业务枚举校验、分片尺寸、缺片校验、合并幂等、用户隔离、空 ID 列表、Mapper XML 解析、非公开接口的登录注解、匿名流式读取/下载、拒绝私有文件、网关只读放行及身份头清理、Excel 图片分类和头像用户 ID 绑定。MinIO 端已完成 S3 签名请求上传、下载、内容校验、匿名拒绝、容器重启持久化和删除的冒烟测试；文件服务与 Nacos、MySQL、MinIO 的完整链路联调尚未完成。
