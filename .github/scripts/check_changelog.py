#!/usr/bin/env python3
"""校验 changelog.json。结构不合法或缺当前版本时，构建照样成功，但装上的人一打开就崩。

PR 门禁由 test_check_changelog.py 校验仓库里的文件；发预览包、开发包前由 prerelease_version.sh 带 --base 再核对当前版本。
"""

import argparse
import json
import sys

DEFAULT_CHANGELOG = "shared/model/src/commonMain/resources/content/changelog.json"

# 分组名和显示顺序固定，免得同一类改动散在几个名字相近的组里。没有条目的组不写；增减分组改这里
GROUPS = [
    "首页与通知",
    "小岱",
    "日程与考勤",
    "校车、地图与教室",
    "校园卡与图书馆",
    "学习与体育",
    "札记",
    "账号、隐私与同步",
    "界面与操作",
    "社区、更新与其他",
]
# 重点的条数上限，不含 🪶 引言
MAX_HIGHLIGHTS = 12


def _items_error(items, name: str) -> str | None:
    if not isinstance(items, list):
        return f"{name} 必须是数组"
    for idx, item in enumerate(items):
        if not (isinstance(item, list) and len(item) == 2 and all(isinstance(part, str) and part.strip() for part in item)):
            return f"{name}[{idx}] 必须是 [emoji, text]，两项都是非空字符串"
    return None


def _entry_error(entry, name: str) -> str | None:
    if not isinstance(entry, dict):
        return f"{name} 必须是对象"
    version = entry.get("version")
    if not isinstance(version, str) or not version.strip():
        return f"{name}.version 必须是非空字符串"
    if error := _items_error(entry.get("items"), f"{name}.items"):
        return error
    issues = entry.get("issues", [])
    if not isinstance(issues, list) or not all(isinstance(issue, str) for issue in issues):
        return f"{name}.issues 必须是字符串数组"
    if "groups" not in entry:
        return None

    groups = entry["groups"]
    if not isinstance(groups, list):
        return f"{name}.groups 必须是数组"
    for idx, group in enumerate(groups):
        if not isinstance(group, dict):
            return f"{name}.groups[{idx}] 必须是对象"
        if group.get("title") not in GROUPS:
            return f"{name}.groups[{idx}].title 不在分组名单里: {group.get('title')!r}"
        if error := _items_error(group.get("items"), f"{name}.groups[{idx}].items"):
            return error
        if not group["items"]:
            return f"{name}.groups[{idx}] 没有条目，请删掉这一组"
    order = [GROUPS.index(group["title"]) for group in groups]
    if order != sorted(set(order)):
        return f"{name}.groups 有重复的组，或顺序与分组名单不一致"
    highlights = sum(emoji != "🪶" for emoji, _ in entry["items"])
    if highlights > MAX_HIGHLIGHTS:
        return f"{name}.items 是发版时挑的重点，最多 {MAX_HIGHLIGHTS} 条，现在有 {highlights} 条；普通改动请写进 groups"
    return None


def find_error(entries, base: str | None = None) -> str | None:
    """返回第一处问题，没有问题返回 None。给了 [base] 时，还要求有这一版且不是空的。"""
    if not isinstance(entries, list) or not entries:
        return "根节点必须是非空数组"
    seen = set()
    for idx, entry in enumerate(entries):
        if error := _entry_error(entry, f"changelog[{idx}]"):
            return error
        if entry["version"] in seen:
            return f"changelog[{idx}].version 重复: {entry['version']!r}"
        seen.add(entry["version"])
    if base is not None and not any(e["version"] == base and (e["items"] or e.get("groups")) for e in entries):
        return f'缺少 "{base}" 条目（或没有内容），升版本号时请同时在数组顶部加一个条目（可先占位）'
    return None


def main() -> int:
    parser = argparse.ArgumentParser(description="Validate changelog.json")
    parser.add_argument("--base", help="Version that must be present, e.g. 6.7.0")
    parser.add_argument("--changelog", default=DEFAULT_CHANGELOG, help="Path to changelog.json")
    args = parser.parse_args()
    try:
        with open(args.changelog, encoding="utf-8") as f:
            error = find_error(json.load(f), args.base)
    except (OSError, json.JSONDecodeError) as exc:
        error = f"读取或解析 JSON 失败: {exc}"
    if error:
        print(f"::error::{args.changelog}: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
