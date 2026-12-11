#!/usr/bin/env sh
# One command: database, Ollama (with models), backend and UI, all in Docker.
#   ./start.sh      then open http://localhost:4200 and load the demo data:
#   curl -X POST localhost:8080/api/admin/seed
# The first start downloads the models (a few GB) and builds both images, so it takes a while.
set -e
cd "$(dirname "$0")"
OLLAMA_URL=http://ollama:11434 docker compose --profile full up --build "$@"
