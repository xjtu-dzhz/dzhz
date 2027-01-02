#!/usr/bin/env bash
# 上传正式版之前先占住标签。安装包上传后、建 Release 前流程中断时，标签已经指向当前提交，
# 别的提交沿用同一个版本号会停在这里，覆盖不了用户已能下载的安装包。
#
# 不加 --force：标签已存在且指向别的提交时，推送由 GitHub 拒绝。同一个提交重跑可以通过。
#
# 环境：TAG、GITHUB_SHA
set -euo pipefail
REF="refs/tags/${TAG:?}"
if git push origin "${GITHUB_SHA:?}:$REF"; then
  echo "$TAG 指向 ${GITHUB_SHA:0:9}"
  exit 0
fi
# 附注标签的对象号不是提交号，推送同样会被拒，要看它最终指向哪个提交（^{} 那行排在后面）
OWNER=$(git ls-remote origin "$REF" "$REF^{}" | tail -n 1 | cut -f 1)
if [ "$OWNER" = "$GITHUB_SHA" ]; then
  echo "$TAG 已指向当前提交"
  exit 0
fi
if [ -n "$OWNER" ]; then
  echo "::error::$TAG 已被提交 ${OWNER:0:9} 占用，不能用另一个提交覆盖；请提升 app/build.gradle.kts 的 versionName 和 versionCode"
else
  echo "::error::无法创建标签 $TAG，未上传任何安装包；请重跑"
fi
exit 1
