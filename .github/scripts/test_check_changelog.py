"""Run with python3 .github/scripts/test_check_changelog.py."""
import json
import unittest
from pathlib import Path

from check_changelog import DEFAULT_CHANGELOG, GROUPS, MAX_HIGHLIGHTS, find_error
from release_notes import render_release_notes

ROOT = Path(__file__).resolve().parents[2]
ITEM = ["🔧", "一条改动"]


def entry(items=(ITEM,), version="9.0.0", **extra):
    return {"version": version, "items": list(items), **extra}


def group(title=GROUPS[0], items=(ITEM,)):
    return {"title": title, "items": list(items)}


class CheckChangelogTests(unittest.TestCase):
    def test_repository_changelog(self):
        self.assertIsNone(find_error(json.loads((ROOT / DEFAULT_CHANGELOG).read_text(encoding="utf-8"))))

    def test_valid_entries(self):
        full = [["🪶", "引言"]] + [ITEM] * MAX_HIGHLIGHTS
        self.assertIsNone(find_error([entry(full, groups=[group(GROUPS[0]), group(GROUPS[2])], issues=["问题"])], "9.0.0"))
        # 没有分组的旧版本不限条数；重点还没挑时只有分组也可以出包
        self.assertIsNone(find_error([entry([ITEM] * 40)], "9.0.0"))
        self.assertIsNone(find_error([entry([], groups=[group()])], "9.0.0"))

    def test_rejected_entries(self):
        cases = {
            "根节点": {},
            "version": [entry(version=" ")],
            "重复: '9.0.0'": [entry(), entry()],
            "items[0]": [entry([["🔧"]])],
            "issues": [entry(issues=[1])],
            "名单里": [entry(groups=[group("杂项")])],
            "groups[0].items[0]": [entry(groups=[group(items=[["🔧", ""]])])],
            "没有条目": [entry(groups=[group(items=[])])],
            "顺序": [entry(groups=[group(GROUPS[1]), group(GROUPS[0])])],
            "重复的组": [entry(groups=[group(), group()])],
            "最多": [entry([ITEM] * (MAX_HIGHLIGHTS + 1), groups=[group()])],
        }
        for message, entries in cases.items():
            with self.subTest(message):
                self.assertIn(message, find_error(entries) or "")

    def test_base_version_must_have_content(self):
        for entries in ([entry(version="8.0.0")], [entry([])]):
            self.assertIn("缺少", find_error(entries, "9.0.0"))

    def test_release_requires_highlights(self):
        for items in ([], [["🪶", "引言"]]):
            entries = [entry(items, groups=[group()])]
            self.assertIsNone(find_error(entries, "9.0.0"))
            self.assertIn("重点", find_error(entries, "9.0.0", release=True) or "")
        self.assertIsNone(find_error([entry(groups=[group()])], "9.0.0", release=True))
        # 热修复可以不分组
        self.assertIsNone(find_error([entry()], "9.0.0", release=True))


class ReleaseNotesTests(unittest.TestCase):
    def render(self, value):
        import tempfile
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / "changelog.json"
            path.write_text(json.dumps([value], ensure_ascii=False), encoding="utf-8")
            return render_release_notes("9.0.0", str(path))

    def test_groups_are_folded_after_highlights(self):
        notes = self.render(entry([["🎨", "重点"]], groups=[group(items=[["🔧", "细节"], ["🔧", "a < b"]])], issues=["问题"]))
        self.assertIn("### 主要更新\n\n- 🎨 重点\n", notes)
        # 6.3.0 起的安卓客户端只认行首的 <details>，正文前后要空行才按列表排
        self.assertIn(f"\n<details><summary>{GROUPS[0]}（2 条）</summary>\n\n- 🔧 细节\n- 🔧 a < b\n\n</details>\n", notes)
        self.assertLess(notes.index("重点"), notes.index("<details>"))
        self.assertLess(notes.index("</details>"), notes.index("### 已知问题"))

    def test_ungrouped_version_is_unchanged(self):
        notes = self.render(entry())
        self.assertIn("### 更新内容\n\n- 🔧 一条改动\n", notes)
        self.assertNotIn("<details>", notes)


if __name__ == "__main__":
    unittest.main()
