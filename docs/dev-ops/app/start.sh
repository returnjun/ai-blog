#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
# 仅检查和启动当前 Compose 项目，失败时保留容器日志用于排查。
docker compose -f docker-compose-app.yml config --quiet
docker compose -f docker-compose-app.yml up --build -d --wait --wait-timeout 240
docker compose -f docker-compose-app.yml ps
