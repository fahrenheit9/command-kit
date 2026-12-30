#!/usr/bin/env bash
set -euo pipefail

# Run from the repository root after packaging the demo and installing the Angular dependencies.
readonly port=18081
readonly origin="http://127.0.0.1:$port"
readonly shop_context=/shop
readonly commands_path=/commands
readonly custom_path=/actions

check_route() (
    local context=$1 route=$2
    local expected="${context}${route}"
    java -jar examples/spring-demo/target/spring-demo-*-exec.jar \
        --server.address=127.0.0.1 --server.port="$port" \
        --server.servlet.context-path="$context" --commandkit.web.path="$route" \
        --commandkit.web.openapi.enabled=true &
    local server=$!
    trap 'kill "$server" 2>/dev/null || true; wait "$server" || true' EXIT
    local document="$origin$expected/openapi.json"
    curl -fsS --retry 30 --retry-connrefused --retry-delay 1 "$document" -o /dev/null
    npm --prefix examples/angular run generate -- "$document"
    npm --prefix examples/angular run test:live -- "$origin" "$expected"
)

for context in '' "$shop_context"; do
    check_route "$context" "$commands_path"
    check_route "$context" "$custom_path"
done
