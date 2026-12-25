# 前后端发版操作手册

> 适用环境：2026-12-18 首次部署完成的腾讯云 CVM。所有命令在 **Windows Git Bash** 下执行；服务器为 Ubuntu 22.04。
> 访问地址：http://43.138.213.221/ ，默认账号 `admin / admin123`。

---

## 0. 固定信息（照抄即可，不要改）

| 项 | 值 |
|---|---|
| 服务器 | `43.138.213.221`，用户 `ubuntu`（sudo 免密） |
| 本地后端 | `D:\idea\ideaProject\youju-zh` |
| 本地前端 | `D:\webStorm\projects\youjupc-zh` |
| 服务器部署根 | `/data/youju-zh/` |
| 后端编排目录 | `/data/youju-zh/docker/`（`docker-compose.yml` + 各 `dockerfile` + `ruoyi/*/jar/` + `logs/`） |
| 前端静态目录 | `/data/youju-zh/frontend/`（dist 内容） |
| 规范软链 | `/home/ruoyi/projects/ruoyi-ui` → `/data/youju-zh/frontend` |
| nginx 配置 | `/etc/nginx/conf.d/youju-zh.conf`，root 指向前端目录，`/prod-api/` → `127.0.0.1:8081` |
| 编排文件 | `docker-compose.yml` = 服务器适配版（6 个业务服务）；`docker-compose.project.yml` = 项目原始全量版（**仅供留档，不要执行**） |
| 镜像 | `youju-zh/<服务名>:3.6.8`，基础镜像 `openjdk:17` |
| 端口 | 网关 `8081→8080`、auth 9200、system 9201、job 9203、file 9300、monitor 9100 |

**复用的现有基础环境**（不要重建、不要动）：容器 `nacos`（3.x）、`mysql`(8.0)、`redis`(7)、`minio` 已在运行；
nacos 控制台 http://43.138.213.221:8080/ （`nacos / 123456`），命名空间 `57395809-b511-4685-9282-7835e50c17c3`，
其中 `*-release.yml` 已指向 `43.138.213.221`、mysql 库 `dev`、redis 密码 `123456`、minio bucket `dev`。
mysql 登录：`root / 123456`。

### 本地 → 服务器 jar 映射

| 本地 jar（相对后端根目录） | 服务器目标目录（相对 `/data/youju-zh/docker/`） |
|---|---|
| `ruoyi-gateway/target/ruoyi-gateway.jar` | `ruoyi/gateway/jar/` |
| `ruoyi-auth/target/ruoyi-auth.jar` | `ruoyi/auth/jar/` |
| `ruoyi-modules/ruoyi-system/target/ruoyi-modules-system.jar` | `ruoyi/modules/system/jar/` |
| `ruoyi-modules/ruoyi-job/target/ruoyi-modules-job.jar` | `ruoyi/modules/job/jar/` |
| `ruoyi-modules/ruoyi-file/target/ruoyi-modules-file.jar` | `ruoyi/modules/file/jar/` |
| `ruoyi-visual/ruoyi-monitor/target/ruoyi-visual-monitor.jar` | `ruoyi/visual/monitor/jar/` |

> 项目里还有 `ruoyi-modules-member` 模块，但当前编排未部署它；如需上线见 §3.5。

---

## 1. 一次性准备（推荐先做，以后免输密码）

```bash
# 1) 生成密钥（已有可跳过）
ssh-keygen -t ed25519 -f ~/.ssh/id_ed25519 -N ""

# 2) 第一次仍需密码：用 askpass 免交互
cd /d/idea/ideaProject/youju-zh
cat > .askpass.tmp <<'EOF'
#!/bin/sh
echo '<ubuntu密码>'
EOF
chmod +x .askpass.tmp
export SSH_ASKPASS="$(pwd)/.askpass.tmp" SSH_ASKPASS_REQUIRE=force DISPLAY=:0
SSH_OPTS="-o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null"
cat ~/.ssh/id_ed25519.pub | ssh $SSH_OPTS ubuntu@43.138.213.221 \
  'mkdir -p ~/.ssh && cat >> ~/.ssh/authorized_keys && chmod 600 ~/.ssh/authorized_keys'
rm -f .askpass.tmp

# 3) 验证免密
ssh ubuntu@43.138.213.221 'echo SSH_OK'
```

后面所有命令里的 `ssh/scp` 都可直接用，不再需要密码。若不想配免密，把每次命令中的
`ssh`/`scp` 换成带 `SSH_ASKPASS` 环境变量的形式（同 §5 脚本顶部注释）。

---

## 2. 标准发版流程（前后端一起发）

### 2.1 本地构建

```bash
# 后端（target 17；本机无独立 JDK，用 IDEA 自带 JBR 25 编译）
cd /d/idea/ideaProject/youju-zh
export JAVA_HOME="/d/idea/idea2026/IntelliJ IDEA 2026.2.3/jbr"
export PATH="$JAVA_HOME/bin:$PATH"
"/d/idea/idea2026/IntelliJ IDEA 2026.2.3/plugins/maven-plugin/lib/maven3/bin/mvn" \
  clean package -Dmaven.test.skip=true
# 看到 BUILD SUCCESS 即可；产物在各模块 target/*.jar

# 前端（依赖没变时不用 npm install）
cd /d/webStorm/projects/youjupc-zh
npm run build:prod
```

### 2.2 上传前端

```bash
cd /d/webStorm/projects/youjupc-zh
tar -czf /tmp/youjupc-zh-dist.tar.gz -C . dist
scp /tmp/youjupc-zh-dist.tar.gz ubuntu@43.138.213.221:/tmp/
ssh ubuntu@43.138.213.221 '
  set -e
  cd /data/youju-zh
  cp -a frontend frontend.bak.$(date +%Y%m%d%H%M%S)     # 备份，便于回滚
  find frontend -mindepth 1 -delete
  tar -xzf /tmp/youjupc-zh-dist.tar.gz --strip-components=1 -C frontend
  sudo nginx -t && sudo systemctl reload nginx
  rm -f /tmp/youjupc-zh-dist.tar.gz
'
```

### 2.3 上传后端 jar（6 个，约 570MB / 2~3 分钟）

```bash
cd /d/idea/ideaProject/youju-zh
D=/data/youju-zh/docker
scp ruoyi-gateway/target/ruoyi-gateway.jar                 ubuntu@43.138.213.221:$D/ruoyi/gateway/jar/
scp ruoyi-auth/target/ruoyi-auth.jar                     ubuntu@43.138.213.221:$D/ruoyi/auth/jar/
scp ruoyi-modules/ruoyi-system/target/ruoyi-modules-system.jar ubuntu@43.138.213.221:$D/ruoyi/modules/system/jar/
scp ruoyi-modules/ruoyi-job/target/ruoyi-modules-job.jar       ubuntu@43.138.213.221:$D/ruoyi/modules/job/jar/
scp ruoyi-modules/ruoyi-file/target/ruoyi-modules-file.jar      ubuntu@43.138.213.221:$D/ruoyi/modules/file/jar/
scp ruoyi-visual/ruoyi-monitor/target/ruoyi-visual-monitor.jar  ubuntu@43.138.213.221:$D/ruoyi/visual/monitor/jar/
```

> 想加速：把 6 个 jar 打成一个 tar 传到 `/tmp/`，再在服务器上分发到各 `jar/` 目录。

### 2.4 重建镜像并重启（一条命令）

```bash
ssh ubuntu@43.138.213.221 '
  cd /data/youju-zh/docker
  sudo docker compose up -d --build
'
```

`--build` 会按新 jar 重建 6 个镜像并滚动替换容器；配置没变时也可用
`sudo docker compose up -d` 让 compose 自动检测镜像变化。

### 2.5 验证（必做）

```bash
ssh ubuntu@43.138.213.221 '
  cd /data/youju-zh/docker
  echo "--- 容器状态"; sudo docker compose ps --format "table {{.Name}}\t{{.Status}}"
  echo "--- 启动横幅"; for c in ruoyi-gateway ruoyi-auth ruoyi-modules-system ruoyi-modules-job ruoyi-modules-file ruoyi-visual-monitor; do
    printf "%-24s " $c; sudo docker logs $c 2>&1 | grep -o "启动成功" | tail -1 || echo MISSING; done
  echo "--- 重启次数"; for c in ruoyi-gateway ruoyi-auth ruoyi-modules-system ruoyi-modules-job ruoyi-modules-file ruoyi-visual-monitor; do
    printf "%-24s %s\n" $c "$(sudo docker inspect -f "{{.RestartCount}}" $c)"; done
  echo "--- 内存"; free -m | head -3
  echo "--- 前端"; curl -s -o /dev/null -w "%{http_code} %{size_download}\n" http://127.0.0.1/
  echo "--- 验证码接口"; curl -s -o /dev/null -w "%{http_code}\n" http://127.0.0.1/prod-api/code
'

# 登录全链路（从 redis 取验证码答案，避免人工识别）
ssh ubuntu@43.138.213.221 '
  J=$(curl -s http://127.0.0.1/prod-api/code)
  UUID=$(echo "$J" | python3 -c "import sys,json;print(json.load(sys.stdin)[\"uuid\"])")
  A=$(sudo docker exec redis redis-cli -a 123456 --no-auth-warning get "captcha_codes:$UUID" | tr -d "\"\r\n")
  curl -s -X POST -H "Content-Type: application/json" \
    -d "{\"username\":\"admin\",\"password\":\"admin123\",\"code\":\"$A\",\"uuid\":\"$UUID\"}" \
    http://127.0.0.1/prod-api/auth/login | head -c 300
'
# 期望返回 {"code":200,...,"data":{"access_token":...}}
```

---

## 3. 常见变体

### 3.1 只发前端
只做 §2.1 前端 + §2.2，**不需要动容器和 nginx 重启**（静态文件即时生效，`reload` 只是保险）。

### 3.2 只发一个后端服务
只上传对应 jar，然后：
```bash
ssh ubuntu@43.138.213.221 'cd /data/youju-zh/docker && sudo docker compose up -d --build ruoyi-modules-system'
```
服务名取自 `sudo docker compose config --services`。

### 3.3 改 Nacos 配置（不用重新打包）
打开 http://43.138.213.221:8080/ （`nacos / 123456`）→ 命名空间 `57395809-b511-4685-9282-7835e50c17c3` → 编辑对应 `xxx-release.yml` 并发布。
普通业务配置支持动态刷新；涉及数据源、端口、开关类的改动需重启对应服务：
```bash
ssh ubuntu@43.138.213.221 'cd /data/youju-zh/docker && sudo docker compose restart ruoyi-modules-system'
```

### 3.4 数据库结构变更
```bash
scp sql/xxx.sql ubuntu@43.138.213.221:/tmp/
ssh ubuntu@43.138.213.221 'sudo docker exec -i mysql mysql -uroot -p123456 dev < /tmp/xxx.sql; rm -f /tmp/xxx.sql'
```
执行前先备份：`sudo docker exec mysql mysqldump -uroot -p123456 dev > /tmp/dev.bak.$(date +%F).sql`（在服务器上执行）。

### 3.5 新增一个微服务模块
1. 在 `/data/youju-zh/docker/ruoyi/modules/<name>/` 放 `dockerfile` 与 `jar/<新jar>.jar`（照抄现有 dockerfile，改 jar 名）；
2. 在 `docker-compose.yml` 增加服务块，复制现有一份，改 `container_name` / `image` / `build.context` / `ports`，保留 `x-common` 与 JVM 参数；
3. 若需经网关访问，在 nacos 的 `ruoyi-gateway-release.yml` 增加路由；
4. `sudo docker compose up -d --build <新服务>`，并确认新端口未被占用（宿主机 8080 已被 nacos 控制台占用）。

---

## 4. 回滚

发版前脚本已自动备份：
- 前端：`/data/youju-zh/frontend.bak.<时间戳>/`
- 后端：建议上传 jar 前先备份 `cp -a /data/youju-zh/docker/ruoyi /data/youju-zh/docker/ruoyi.bak.<时间戳>`，或给旧镜像打 tag：
  `sudo docker tag youju-zh/ruoyi-auth:3.6.8 youju-zh/ruoyi-auth:rollback`

```bash
# 回滚前端
ssh ubuntu@43.138.213.221 '
  cd /data/youju-zh
  mv frontend frontend.failed.$(date +%Y%m%d%H%M%S)
  cp -a frontend.bak.<时间戳> frontend
  sudo nginx -t && sudo systemctl reload nginx
'
# 回滚后端：把备份 jar 覆盖回对应 jar/ 目录后
ssh ubuntu@43.138.213.221 'cd /data/youju-zh/docker && sudo docker compose up -d --build'
```

---

## 5. 一键发版脚本（可选）

把下面内容保存为 `deploy.sh`，用法 `bash deploy.sh [all|frontend|backend|ruoyi-modules-system]`。
首次使用请按 §1 配置免密；否则取消脚本顶部 `ASKPASS` 三行的注释并填密码。

```bash
#!/usr/bin/env bash
set -euo pipefail
BACKEND=/d/idea/ideaProject/youju-zh
FRONTEND=/d/webStorm/projects/youjupc-zh
HOST=43.138.213.221
R=/data/youju-zh
MVN="/d/idea/idea2026/IntelliJ IDEA 2026.2.3/plugins/maven-plugin/lib/maven3/bin/mvn"
export JAVA_HOME="/d/idea/idea2026/IntelliJ IDEA 2026.2.3/jbr"
export PATH="$JAVA_HOME/bin:$PATH"

# 未配免密时启用（把 <ubuntu密码> 换成实际密码）：
# printf '#!/bin/sh\necho <ubuntu密码>\n' > /tmp/askpass.sh && chmod +x /tmp/askpass.sh
# export SSH_ASKPASS=/tmp/askpass.sh SSH_ASKPASS_REQUIRE=force DISPLAY=:0
SSH=(ssh -o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null "$HOST")
SCP=(scp -o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null)

JARS=(
  "ruoyi-gateway/target/ruoyi-gateway.jar|ruoyi/gateway/jar/"
  "ruoyi-auth/target/ruoyi-auth.jar|ruoyi/auth/jar/"
  "ruoyi-modules/ruoyi-system/target/ruoyi-modules-system.jar|ruoyi/modules/system/jar/"
  "ruoyi-modules/ruoyi-job/target/ruoyi-modules-job.jar|ruoyi/modules/job/jar/"
  "ruoyi-modules/ruoyi-file/target/ruoyi-modules-file.jar|ruoyi/modules/file/jar/"
  "ruoyi-visual/ruoyi-monitor/target/ruoyi-visual-monitor.jar|ruoyi/visual/monitor/jar/"
)
build_backend() { cd "$BACKEND"; "$MVN" clean package -Dmaven.test.skip=true | tail -5; }
build_frontend() { cd "$FRONTEND"; npm run build:prod | tail -5; }
upload_frontend() {
  cd "$FRONTEND"; tar -czf /tmp/dist.tar.gz -C . dist
  "${SCP[@]}" /tmp/dist.tar.gz "ubuntu@$HOST:/tmp/"
  "${SSH[@]}" "set -e; cd $R; cp -a frontend frontend.bak.\$(date +%Y%m%d%H%M%S); find frontend -mindepth 1 -delete; tar -xzf /tmp/dist.tar.gz --strip-components=1 -C frontend; sudo nginx -t && sudo systemctl reload nginx; rm -f /tmp/dist.tar.gz"
  rm -f /tmp/dist.tar.gz
}
upload_backend() {
  cd "$BACKEND"
  "${SSH[@]}" "cd $R/docker && cp -a ruoyi ruoyi.bak.\$(date +%Y%m%d%H%M%S)"
  for item in "${JARS[@]}"; do
    src=${item%%|*}; dst=${item##*|}
    echo "upload $src"
    "${SCP[@]}" "$src" "ubuntu@$HOST:$R/docker/$dst"
  done
}
restart() {
  local svc=${1:-}
  "${SSH[@]}" "cd $R/docker && sudo docker compose up -d --build $svc"
}
verify() {
  "${SSH[@]}" "cd $R/docker; sudo docker compose ps --format 'table {{.Name}}\t{{.Status}}'; for c in ruoyi-gateway ruoyi-auth ruoyi-modules-system ruoyi-modules-job ruoyi-modules-file ruoyi-visual-monitor; do printf '%-24s ' \$c; sudo docker logs \$c 2>&1 | grep -o '启动成功' | tail -1 || echo MISSING; done; curl -s -o /dev/null -w 'frontend %{http_code}\n' http://127.0.0.1/; curl -s -o /dev/null -w 'prod-api/code %{http_code}\n' http://127.0.0.1/prod-api/code; free -m | head -3"
}
case "${1:-all}" in
  frontend) build_frontend; upload_frontend ;;
  backend)  build_backend; upload_backend; restart; verify ;;
  all)      build_backend; build_frontend; upload_frontend; upload_backend; restart; verify ;;
  ruoyi-*)  build_backend; upload_backend; restart "$1"; verify ;;
  *) echo "usage: bash deploy.sh [all|frontend|backend|<服务名>]"; exit 1 ;;
esac
```

---

## 6. 坑清单（都是本次实际踩过的）

1. **不要执行 `docker-compose.project.yml`**（全量版）：它包含 mysql/redis/nacos/nginx 服务，会与已运行 6~10 天的基础环境**端口全部冲突**，且 3.6G 内存扛不住。
2. **网关是 8081 不是 8080**：宿主机 8080 是 nacos 3 控制台；nginx 已反代 `127.0.0.1:8081`，前端 `.env.production` 的 `VITE_APP_BASE_API=/prod-api` 不能改。
3. **system 服务的 JVM 参数别调小**：它因 `MaxMetaspaceSize=96m` 触发 `OutOfMemoryError: Metaspace` 反复重启 5 次，现为 `Xmx320m / MaxMetaspaceSize=256m`；其余服务为 `Xmx224m / 96m`。
4. **内存紧张**：物理 3.6G + 4G swap（本次创建），6 个 Java 容器约 1.8G、现有基础容器约 1.1G。发版后必看 `free -m` 与 `RestartCount`；不要一次加太多服务。
5. **日志位置**：`/data/youju-zh/docker/logs/<服务名>/info.log`、`error.log`（容器 WORKDIR `/home/ruoyi`，挂载出来的目录属主为 root）。
6. **前端 dist 含 `.gz` 文件**：nginx 未启用 `gzip_static`，直接返回未压缩资源，属正常，不影响功能。
7. **发版窗口**：6 个服务重建期间会有短暂 502，建议低峰期执行；`--build` 全部约 30 秒，单服务更快。
8. **安全欠账**：mysql 存在勒索库 `RECOVER_YOUR_DATA`，且 `root/123456`、redis `123456`、minio 弱密码均暴露公网。建议尽快改强密码并在安全组限制 3306/6379/9000/8848/8080 的来源。
9. **新增模块必须先算内存账（2026-12-25 事故）**：`docker-compose.biz-release.yml` 最初用裸 `java -jar` 且无 `mem_limit`，默认堆约 900MB，把本就只剩 254MB 可用内存的 3.6G 机器压穿，整机 swap thrashing，表现为 ping 通、全端口 TCP 握手成功、静态页 200 但慢至 1.5~3.3s、所有动态接口与 SSH banner 超时。现已加 `JAVA_TOOL_OPTIONS` 限堆/元空间、`mem_limit: 512m`、`restart: on-failure:3`。**上线任何新服务前**：先 `free -m` 看 available，确认 > 500MB 再上，否则先停非核心服务或升配到 8G；不要靠 swap 硬扛。
