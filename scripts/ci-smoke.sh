#!/usr/bin/env bash
# CI 冒烟测试：MySQL/Redis 由 GitHub Actions services 提供。
# 真实启动 auth/workorder/process/quality/gateway 五个服务，
# 逐个等待 /actuator/health 就绪，再经网关验证"登录 -> 带 token 访问 -> 无 token 被 401 拦截"完整链路。
# 注：mes-dashboard 依赖 InfluxDB/Kafka，未纳入本次冒烟。
set -euo pipefail

# 服务启动必需：JWT 密钥（>= 32 字符）
# 无默认兜底：CI 必须显式提供，避免把公开已知的签名密钥写进仓库。
# 由 CI workflow 通过 secrets/env 注入（本地可 export JWT_SECRET=... 后运行）。
: "${JWT_SECRET:?JWT_SECRET 未设置，请先 export JWT_SECRET=<至少 32 字符的随机串>}"
if [ "${#JWT_SECRET}" -lt 32 ]; then
  echo "FAIL: JWT_SECRET 长度必须 >= 32（当前 ${#JWT_SECRET}）"
  exit 1
fi

SERVICES=("mes-auth:8081" "mes-workorder:8082" "mes-process:8083" "mes-quality:8084" "mes-gateway:9090")
PIDS=()

cleanup() {
  for p in "${PIDS[@]:-}"; do
    [ -n "$p" ] && kill "$p" 2>/dev/null || true
  done
}
trap cleanup EXIT

wait_for_health() {
  local name=$1 port=$2 i code
  for i in $(seq 1 60); do
    code=$(curl -s -o /dev/null -w '%{http_code}' "http://localhost:$port/actuator/health" 2>/dev/null || true)
    # 必须精确 200：半初始化的服务常返回 401/404/500，此前会被误判为就绪
    if [ "$code" = "200" ]; then
      echo "OK: $name 已就绪 (port $port)"
      return 0
    fi
    sleep 2
  done
  echo "FAIL: $name 启动超时，最近日志:"
  tail -n 40 "/tmp/$name.log" 2>/dev/null || true
  return 1
}

echo "==> 初始化数据库 schema"
: "${MYSQL_ROOT_PASSWORD:?MYSQL_ROOT_PASSWORD 未设置}"
mysql -h 127.0.0.1 -P 3306 -uroot -p"${MYSQL_ROOT_PASSWORD}" --default-character-set=utf8mb4 mes_db < sql/init.sql

for svc in "${SERVICES[@]}"; do
  name=${svc%%:*}
  port=${svc##*:}
  jar=$(ls "$name"/target/*.jar 2>/dev/null | grep -v original | head -1)
  if [ -z "$jar" ]; then
    echo "FAIL: 找不到 $name 的可执行 jar"
    exit 1
  fi
  echo "==> 启动 $name ($jar)"
  nohup java -jar "$jar" > "/tmp/$name.log" 2>&1 &
  PIDS+=("$!")
  wait_for_health "$name" "$port"
done

echo "==> 校验认证/权限链路（经网关全链路）"
LOGIN=$(curl -s -X POST http://localhost:9090/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"admin123"}')
TOKEN=$(echo "$LOGIN" | python3 -c 'import sys,json;print(json.load(sys.stdin)["data"]["token"])' 2>/dev/null || true)
if [ -z "$TOKEN" ]; then
  echo "FAIL: 登录失败: $LOGIN"
  exit 1
fi
echo "OK: 登录成功（admin/admin123）"

CODE=$(curl -s -o /dev/null -w '%{http_code}' http://localhost:9090/api/workorder/planning/board \
  -H "Authorization: Bearer $TOKEN")
if [ "$CODE" != "200" ]; then
  echo "FAIL: 带 token 访问工作台应返回 200，实际 $CODE"
  exit 1
fi
echo "OK: 带 token 访问工作台: 200"

CODE=$(curl -s -o /dev/null -w '%{http_code}' http://localhost:9090/api/workorder/planning/board)
if [ "$CODE" != "401" ]; then
  echo "FAIL: 无 token 访问应返回 401，实际 $CODE"
  exit 1
fi
echo "OK: 无 token 访问被拦截: 401"

echo "SMOKE PASS"