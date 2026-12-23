#!/usr/bin/env bash

set -euo pipefail

RED='\033[0;31m'
GREEN='\033[0;32m'
NC='\033[0m'

MVN="${MVN:-mvn}"

if ! "$MVN" -B -ntp -T 1C package \
    -DskipTests \
    -P windows \
    --file pom.xml; then
  echo -e "${RED}jar 与 exe 编译失败${NC}"
  exit 1
fi

echo -e "${GREEN}jar 与 exe 编译完成${NC}"
