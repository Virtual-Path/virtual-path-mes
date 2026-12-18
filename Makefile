.PHONY: all up infra backend ai gateway frontend simulator dotnet-gateway \
        docker docker-down build auth workorder process quality dashboard \
        clean stop status migrate help \
        dev dev-init dev-doctor dev-status dev-logs dev-stop dev-down dev-restart dev-build dev-db

# ============================================================
# 说明
# ------------------------------------------------------------
# 推荐使用跨平台的一键开发启动器（Windows / macOS / Linux 通用，零依赖）：
#   npm run dev          # 等价于 make dev：启动基础设施 + 全部应用服务
#   npm run dev:status   # 查看状态与健康检查
#   npm run dev:logs -- gateway -f
#   npm run dev:stop     # 停止应用（保留基础设施）
#   npm run dev:down     # 停止应用并关闭基础设施
# 详细用法：node scripts/dev.mjs --help
#
# 下面保留的 granular targets（infra/backend/ai/...）为类 Unix 备选，
# 长驻服务在后台启动，日志写入 logs/<name>.log 后立即返回。
# 若系统未安装 make，可直接使用 npm run dev:*（Windows 用户推荐）。
# ============================================================

LOG_DIR := logs
PID_DIR := var/pids

help:
	@echo "make dev         - 推荐：一键启动全部服务（等价 npm run dev，跨平台）"
	@echo "make dev-init    - 生成/补齐 .env（自动生成本地随机密钥）"
	@echo "make dev-doctor  - 检查本机环境与端口占用"
	@echo "make dev-status  - 查看服务状态与健康检查"
	@echo "make dev-logs    - 查看日志（用法：make dev-logs SERVICE=gateway）"
	@echo "make dev-stop    - 停止应用进程（保留 Docker 基础设施）"
	@echo "make dev-down    - 停止应用并关闭基础设施"
	@echo "make dev-restart - 重启应用（保留基础设施）"
	@echo "make dev-build   - 编译 Java 后端 + .NET 设备网关"
	@echo "make dev-db ACTION=init|migrate - 初始化/迁移数据库"
	@echo "--- 类 Unix 备选 granular targets ---"
	@echo "make infra   - 启动基础设施（MySQL/Redis/InfluxDB/Kafka/Zookeeper/EMQX）"
	@echo "make backend - 编译并后台启动 6 个 Java 服务"
	@echo "make ai      - 后台启动 AI 服务 (:8087)"
	@echo "make frontend- 安装依赖并后台启动前端 (:3000)"
	@echo "make gateway - 后台启动 .NET 设备网关 (:5000)"
	@echo "make all     - 等价 make dev"
	@echo "make migrate - 按版本顺序执行 SQL 迁移（sort -V）"
	@echo "make stop    - 停止后台 Java 进程"
	@echo "make status  - 查看端口占用"
	@echo "make clean   - 清理构建产物"

all: dev

# ---------- 跨平台一键开发启动器（scripts/dev.mjs）----------
dev:
	node scripts/dev.mjs up

dev-init:
	node scripts/dev.mjs init

dev-doctor:
	node scripts/dev.mjs doctor

dev-status:
	node scripts/dev.mjs status

dev-logs:
	node scripts/dev.mjs logs $(SERVICE)

dev-stop:
	node scripts/dev.mjs stop

dev-down:
	node scripts/dev.mjs down $(if $(VOLUMES),--volumes,)

dev-restart:
	node scripts/dev.mjs restart $(if $(BUILD),--build,)

dev-build:
	node scripts/dev.mjs build

dev-db:
	node scripts/dev.mjs db $(or $(ACTION),migrate)

# ---------- Infrastructure ----------
infra: docker
docker:
	docker compose up -d

docker-down:
	docker compose down

# ---------- SQL 迁移（版本号排序，不是字典序）----------
migrate:
	@for f in $$(ls sql/V*.sql | sort -V); do \
		echo "==> $$f"; \
		mysql -uroot -p$$MYSQL_ROOT_PASSWORD --default-character-set=utf8mb4 mes_db < "$$f" || break; \
	done

# ---------- Java Backend ----------
build:
	mvn clean package -DskipTests

# 每个服务独立后台启动，日志落到 logs/<module>.log
auth: ; @$(MAKE) --no-print-directory _run_java mes-auth
workorder: ; @$(MAKE) --no-print-directory _run_java mes-workorder
process: ; @$(MAKE) --no-print-directory _run_java mes-process
quality: ; @$(MAKE) --no-print-directory _run_java mes-quality
dashboard: ; @$(MAKE) --no-print-directory _run_java mes-dashboard
gateway: ; @$(MAKE) --no-print-directory _run_java mes-gateway

_run_java:
	@mkdir -p $(LOG_DIR) $(PID_DIR)
	@jar=$$(ls mes-$*/target/mes-$*.jar 2>/dev/null | grep -v original | head -1); \
	if [ -z "$$jar" ]; then \
		if [ ! -d mes-$*/target ]; then $(MAKE) --no-print-directory build; fi; \
		jar=$$(ls mes-$*/target/mes-$*.jar 2>/dev/null | grep -v original | head -1); \
	fi; \
	if [ -z "$$jar" ]; then echo "FAIL: 找不到 mes-$* 的 jar（先执行 make build）"; exit 1; fi; \
	echo "starting mes-$* ($$jar) -> $(LOG_DIR)/$*.log"; \
	nohup java -jar "$$jar" > $(LOG_DIR)/$*.log 2>&1 & \
	echo $$! > $(PID_DIR)/$*.pid

backend: build
	@mkdir -p $(LOG_DIR) $(PID_DIR)
	@for m in mes-auth mes-gateway mes-workorder mes-process mes-quality mes-dashboard; do \
		jar=$$(ls $$m/target/$$m-*.jar 2>/dev/null | grep -v original | head -1); \
		if [ -z "$$jar" ]; then echo "FAIL: 找不到 $$m 的 jar"; exit 1; fi; \
		echo "starting $$m -> $(LOG_DIR)/$$m.log"; \
		nohup java -jar "$$jar" > $(LOG_DIR)/$$m.log 2>&1 & \
		echo $$! > $(PID_DIR)/$$m.pid; \
	done

# ---------- AI Service ----------
ai:
	@mkdir -p $(LOG_DIR) $(PID_DIR)
	@echo "starting AI service -> $(LOG_DIR)/ai.log"
	@cd mes-ai-service && nohup python -m src.main > ../$(LOG_DIR)/ai.log 2>&1 & echo $$! > $(PID_DIR)/ai.pid
	@true

# ---------- .NET Device Gateway ----------
dotnet-gateway:
	@mkdir -p $(LOG_DIR) $(PID_DIR)
	@echo "starting device gateway -> $(LOG_DIR)/gateway.log"
	@cd mes-device-gateway/src/MesDeviceGateway && nohup dotnet run > ../../../$(LOG_DIR)/gateway.log 2>&1 & echo $$! > $(PID_DIR)/gateway.pid
	@true

# ---------- Frontend ----------
frontend:
	@mkdir -p $(LOG_DIR) $(PID_DIR)
	@cd mes-frontend && [ -d node_modules ] || npm install
	@echo "starting frontend -> $(LOG_DIR)/frontend.log"
	@cd mes-frontend && nohup npm run dev > ../$(LOG_DIR)/frontend.log 2>&1 & echo $$! > $(PID_DIR)/frontend.pid
	@true

# ---------- Simulator ----------
simulator:
	@mkdir -p $(LOG_DIR) $(PID_DIR)
	@echo "starting simulator -> $(LOG_DIR)/simulator.log"
	@cd mes-device-simulator-wpf && nohup dotnet run > ../$(LOG_DIR)/simulator.log 2>&1 & echo $$! > $(PID_DIR)/simulator.pid
	@true

# ---------- Utils ----------
clean:
	rm -rf mes-ai-service/.venv
	rm -rf mes-ai-service/src/__pycache__ mes-ai-service/src/*/__pycache__
	rm -rf mes-device-gateway/src/MesDeviceGateway/bin mes-device-gateway/src/MesDeviceGateway/obj
	rm -rf mes-device-simulator-wpf/bin mes-device-simulator-wpf/obj
	rm -rf .openchamber

stop:
	@mkdir -p $(PID_DIR)
	@for f in $(PID_DIR)/*.pid; do \
		[ -f "$$f" ] || continue; \
		pid=$$(cat "$$f"); \
		if kill -0 "$$pid" 2>/dev/null; then kill "$$pid" 2>/dev/null && echo "stopped $$pid ($$f)"; fi; \
		rm -f "$$f"; \
	done

status:
	@echo "=== Service Status ==="
	@for port in 8081 8082 8083 8084 8085 9090 3000 5173 8087 5000 3306 6379 9092 2181 1883 18083 8086; do \
		if command -v netstat >/dev/null 2>&1; then \
			netstat -ano 2>/dev/null | grep -E ":$$port .*LISTENING" >/dev/null && echo "  [$$port] RUNNING" || echo "  [$$port] STOPPED"; \
		else \
			(echo > /dev/tcp/127.0.0.1/$$port) >/dev/null 2>&1 && echo "  [$$port] RUNNING" || echo "  [$$port] STOPPED"; \
		fi; \
	done
