#!/bin/sh
set -eu
cd "$(dirname "$0")"
test -s target/blog-app.jar || { echo '请先在仓库根目录执行 mvn package' >&2; exit 1; }
docker build -t "${BLOG_IMAGE:-system/blog-app:1.0}" -f Dockerfile .
