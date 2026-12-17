#!/usr/bin/env bash
set -euo pipefail

# Retry resolution only. Repeating deploy could publish a partial release twice.
for delay in 0 10 30; do
    if (( delay > 0 )); then
        echo "Retrying Maven plugin resolution in ${delay}s."
        sleep "$delay"
    fi

    if mvn -B -ntp -U -N org.apache.maven.plugins:maven-install-plugin:help \
            org.apache.maven.plugins:maven-deploy-plugin:help; then
        exit 0
    fi
done

exit 1
