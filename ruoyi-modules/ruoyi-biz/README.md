# ruoyi-biz 独立业务服务

服务名为 `ruoyi-biz`，默认端口为 `9302`。启动类为 `com.ruoyi.biz.RuoYiBizApplication`，后续业务代码放在 `com.ruoyi.biz` 下。

## 本地启动

使用 Java 17，在仓库根目录执行以下命令。默认使用 `local` 环境，只需要 Java，Nacos 配置和注册均已关闭。

```sh
mvn -pl ruoyi-modules/ruoyi-biz -am package
java -jar ruoyi-modules/ruoyi-biz/target/ruoyi-modules-biz.jar
```

访问 `http://localhost:9302/actuator/health`，返回 `{"status":"UP"}` 表示服务已启动。

## Docker 单独启动

打包后在仓库根目录执行以下命令。Compose 只启动 `ruoyi-modules-biz`，默认发布宿主机的 `9302` 端口。

```sh
cp ruoyi-modules/ruoyi-biz/target/ruoyi-modules-biz.jar docker/ruoyi/modules/biz/jar/
docker compose -f docker/docker-compose.yml up -d --build ruoyi-modules-biz
```

Linux 部署也可以在 `docker` 目录沿用 `sh copy.sh` 复制产物，然后用 `sh deploy.sh biz` 单独启动业务服务。

## Release 部署

在现有 release 的 Nacos 命名空间和 `DEFAULT_GROUP` 下，服务读取公共配置 `application-release.yml` 和 [ruoyi-biz-release.yml](../../docker/ruoyi/modules/biz/ruoyi-biz-release.yml)。业务配置只开放 Actuator 健康检查。

将 `docker-compose.biz-release.yml`、`ruoyi/modules/biz/dockerfile` 和 `ruoyi/modules/biz/jar/ruoyi-modules-biz.jar` 按相同相对路径放入 release 服务器的编排目录。在该目录用服务器专用的 `.env.biz-release` 设置 `NACOS_SERVER_ADDR`、`NACOS_NAMESPACE`、`NACOS_USERNAME` 和 `NACOS_PASSWORD`，沿用其他 release 服务的地址、命名空间 ID 和凭据。将 `BIZ_RELEASE_NETWORK` 设为现有业务容器所在的 Docker 网络，例如用 `docker inspect ruoyi-modules-file` 查看。

```sh
sudo docker compose --env-file .env.biz-release -f docker-compose.biz-release.yml up -d --build ruoyi-modules-biz
curl -fsS http://127.0.0.1:9302/actuator/health
```

该编排在现有业务网络中启动容器，宿主机只在回环地址发布 `9302`。在 Nacos 的 release 服务列表确认 `DEFAULT_GROUP` 下的 `ruoyi-biz` 实例端口为 `9302` 且状态健康。

直接使用 JAR 接入 Nacos 时，设置同一组 Nacos 环境变量并追加 `--spring.profiles.active=release`。使用 `dev` 环境时，改用 `dev` profile，并在对应命名空间发布两个以 `-dev.yml` 结尾的 Data ID。

### Release 数据源

`ruoyi-biz` 使用与 `ruoyi-system` 一致的动态数据源和 Druid 主库连接池，Mapper XML 放在 `src/main/resources/mapper` 下。Release 的 JDBC 地址和凭据由服务器 `.env.biz-release` 中的 `BIZ_DB_URL`、`BIZ_DB_USERNAME` 和 `BIZ_DB_PASSWORD` 提供。直接启动 Release JAR 时也需要设置这三个环境变量。

在部署服务器运行 `curl -fsS http://127.0.0.1:9302/actuator/health/database`，返回 `{"status":"UP"}` 表示数据库连接和 JDBC 健康检查正常。`local` 环境无需 MySQL 即可启动。

## Release 网关

将 [业务路由](../../docker/ruoyi/gateway/ruoyi-biz-route.yml) 加到 Nacos 的 `ruoyi-gateway-release.yml` 中，位置为 `spring.cloud.gateway.server.webflux.routes`。路由匹配 `/biz` 和 `/biz/**`，去掉第一段路径后，通过 Nacos 转发到 `ruoyi-biz`。

请求沿用现有网关的后台登录鉴权。带上登录返回的 `Authorization: Bearer <access_token>` 请求网关的 `/biz`，会返回 `{"service":"ruoyi-biz","status":"UP"}`。通过前端站点的 Nginx 入口访问时，路径为 `/prod-api/biz`。
