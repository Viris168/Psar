#!/bin/sh
# Run against a scratch build from run.build(). Never uses a provider.
set -eu
here=$(dirname "$0")
cp="$1/classes:$(cat "$1/cp")"
tmp=$(mktemp -d)
trap 'rm -f "$tmp"/com/psar/ai/service/rag/WriterChecks.class; rmdir -p "$tmp/com/psar/ai/service/rag" 2>/dev/null || true' EXIT
javac -proc:none -cp "$cp" -d "$tmp" "$here/WriterChecks.java"
PSAR_TRACE=/dev/null java -XX:+EnableDynamicAgentLoading -cp "$tmp:$cp" com.psar.ai.service.rag.WriterChecks
