#!/usr/bin/env bash
# 校验变更文件不包含凭据、真实配置、备份、日志与本机忽略目录。
#
# 用法：
#   bash .github/scripts/check-forbidden-files.sh                  # 检查最近一条提交
#   COMMIT_RANGE=origin/main..HEAD bash .github/scripts/check-forbidden-files.sh
set -euo pipefail

rev_list() {
    local base="${1:-}"

    if [ -n "$base" ] && git cat-file -e "${base}^{commit}" 2>/dev/null \
        && git merge-base --is-ancestor "$base" HEAD 2>/dev/null; then
        git rev-list --no-merges "${base}..HEAD"
        return
    fi

    git rev-list --no-merges -n 1 HEAD
}

resolve_base() {
    if [ -n "${PR_BASE_SHA:-}" ]; then
        printf '%s' "$PR_BASE_SHA"
        return
    fi
    if [ -n "${PUSH_BEFORE:-}" ] \
        && [ "$PUSH_BEFORE" != "0000000000000000000000000000000000000000" ]; then
        printf '%s' "$PUSH_BEFORE"
    fi
}

forbidden_regex='(^|/)config/config\.json$|(^|/)data/|(^|/)\.tools/|(^|/)mint-soda-ui/node/|(^|/)mint-soda-ui/\.tools/|(^|/)target/|(^|/)dist/|(^|/)node_modules/|(^|/)(upload|uploads|backups?)/|\.(log|bak|old|tmp|temp|sqlite|sqlite3|db|p12|jks|keystore|pem|key)$|^backup.*\.zip$'
secret_regex='-----BEGIN [A-Z ]*PRIVATE KEY-----|(ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9]{30,}|github_pat_[A-Za-z0-9_]{40,}|bot[0-9]{6,}:[A-Za-z0-9_-]{30,}'

if [ -n "${COMMIT_RANGE:-}" ]; then
    commits=$(git rev-list --no-merges "$COMMIT_RANGE")
else
    commits=$(rev_list "$(resolve_base)")
fi

failed=0

while IFS= read -r sha; do
    [ -n "$sha" ] || continue
    short="${sha:0:8}"
    while IFS= read -r -d '' path; do
        if [[ "$path" =~ $forbidden_regex ]]; then
            printf '提交 %s 包含禁止提交的文件：%q\n' "$short" "$path" >&2
            failed=$((failed + 1))
        fi
    done < <(git diff-tree --root -z --no-commit-id --name-only --diff-filter=ACMR -r "$sha")

    # 读完整个 diff，避免 grep -q 提前退出造成上游 SIGPIPE，使 pipefail 把命中误判为通过。
    if git show --no-ext-diff --format= --unified=0 "$sha" | LC_ALL=C grep '^+' | LC_ALL=C grep -v '^+++ ' \
        | LC_ALL=C grep -E -- "$secret_regex" >/dev/null; then
        printf '提交 %s 的新增内容疑似包含凭据，请移除后重做提交\n' "$short" >&2
        failed=$((failed + 1))
    fi
done <<< "$commits"

if [ "$failed" -gt 0 ]; then
    printf '禁止文件与凭据检查未通过（%d 项）。\n' "$failed" >&2
    exit 1
fi
printf '禁止文件与凭据检查通过。\n'
