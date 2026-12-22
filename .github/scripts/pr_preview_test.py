"""pr_preview.py 的行为测试：python3 .github/scripts/pr_preview_test.py"""
import hashlib
import json
import tempfile
import unittest
import zipfile
from pathlib import Path

import pr_preview as p

REPO = {"id": 1, "owner": {"login": "xjtu-dzhz"}}
FORK = {"id": 2, "owner": {"login": "someone"}}
SHA_A, SHA_B = "a" * 40, "b" * 40


def pull(number, repo=REPO, ref="feat/x", state="open"):
    return {"number": number, "state": state, "head": {"repo": repo, "ref": ref}, "body": ""}


def run(number, repo=REPO, ref="feat/x", sha=SHA_A, conclusion="success", event="pull_request"):
    return {
        "id": number * 10, "run_number": number, "head_repository": repo, "head_branch": ref,
        "head_sha": sha, "conclusion": conclusion, "event": event,
    }


def artifact(pr, expired=False):
    return {"id": 7, "name": f"pr-{pr}-debug-apk", "expired": expired}


class FakeGitHub:
    def __init__(self, pulls, runs, artifacts):
        self._pulls, self._runs, self._artifacts = {x["number"]: x for x in pulls}, runs, artifacts

    def pull(self, number):
        return self._pulls[number]

    def pulls_of(self, _run):
        return list(self._pulls.values())

    def runs_of(self, _pr):
        return self._runs

    def artifacts(self, run_id):
        return self._artifacts.get(run_id, [])

    def edit_body(self, number, change):
        self._pulls[number]["body"] = change(self._pulls[number]["body"])


class FakeStore:
    def __init__(self, manifests=None, keys=()):
        self.manifests, self.all_keys, self.deleted = manifests or {}, list(keys), []

    def manifest(self, number):
        return self.manifests.get(number)

    def keys(self, prefix):
        return [k for k in self.all_keys if k.startswith(prefix)]

    def delete(self, keys):
        self.deleted += keys


class BodySection(unittest.TestCase):
    def test_append_update_remove_keep_author_text(self):
        for author in ("关联 issue：Closes #1\r\n\r\n- 改动\r\n", "单行", "a\n\nb", ""):
            with self.subTest(author=author):
                first = p.upsert_section(author, "旧")
                self.assertTrue(first.startswith(author))
                self.assertEqual(first, p.upsert_section(first, "旧"))
                second = p.upsert_section(first, "新")
                self.assertNotIn("旧", second)
                self.assertEqual(1, second.count(p.START))
                self.assertEqual(author, p.remove_section(second))

    def test_text_after_section_is_kept(self):
        body = p.upsert_section("前文", "旧") + "\n\n后文"
        self.assertEqual(body.replace("旧", "新"), p.upsert_section(body, "新"))
        self.assertEqual("前文\n\n后文", p.remove_section(body))

    def test_orphan_start_marker_does_not_swallow_author_text(self):
        body = f"{p.START}\n作者的内容"
        once = p.upsert_section(body, "一")
        twice = p.upsert_section(once, "二")
        self.assertTrue(twice.startswith(body))
        self.assertNotIn("一", twice)
        self.assertEqual(body, p.remove_section(twice))

    def test_marker_mentioned_inline_is_author_text(self):
        body = f"正文里提到 `{p.START}` 和 `{p.END}`"
        self.assertEqual(body, p.remove_section(body))
        self.assertTrue(p.upsert_section(body, "x").startswith(body))


class Resolve(unittest.TestCase):
    def plan(self, trigger, pulls, runs, artifacts, manifests=None):
        return p.make_plan({"workflow_run": trigger}, FakeGitHub(pulls, runs, artifacts), FakeStore(manifests))

    def test_publishes_with_metadata_from_api(self):
        r = run(5, FORK, sha=SHA_B)
        plan = self.plan(r, [pull(8, FORK)], [r], {50: [artifact(8)]})
        self.assertEqual(("publish", 8, SHA_B, 5), (plan["action"], plan["pr"], plan["sha"], plan["run_number"]))

    def test_artifact_claiming_another_pr_is_rejected(self):
        r = run(5, FORK)
        plan = self.plan(r, [pull(8, FORK), pull(9, REPO)], [r], {50: [artifact(9)]})
        self.assertEqual("skip", plan["action"])

    def test_same_branch_name_in_other_repo_does_not_match(self):
        r = run(5, FORK)
        self.assertEqual("skip", self.plan(r, [pull(8, REPO)], [r], {50: [artifact(8)]})["action"])

    def test_deleted_fork_is_skipped(self):
        r = run(5, None)
        self.assertEqual("skip", self.plan(r, [pull(8, None)], [r], {50: [artifact(8)]})["action"])

    def test_two_prs_from_one_branch_use_their_own_builds(self):
        old, new = run(5), run(6)
        plan = self.plan(old, [pull(8), pull(9)], [old, new], {50: [artifact(8)], 60: [artifact(9)]})
        self.assertEqual((8, 5), (plan["pr"], plan["run_number"]))

    def test_late_old_build_publishes_newest(self):
        old, new = run(5), run(6, sha=SHA_B)
        plan = self.plan(old, [pull(8)], [old, new], {50: [artifact(8)], 60: [artifact(8)]})
        self.assertEqual((6, SHA_B), (plan["run_number"], plan["sha"]))

    def test_never_replaces_same_or_newer_build(self):
        r = run(5)
        for published in (5, 6):
            plan = self.plan(r, [pull(8)], [r], {50: [artifact(8)]}, {8: {"runNumber": published}})
            self.assertEqual("body", plan["action"])
        self.assertEqual("publish", self.plan(r, [pull(8)], [r], {50: [artifact(8)]}, {8: {"runNumber": 4}})["action"])

    def test_failed_or_expired_builds_are_not_candidates(self):
        good, failed, expired = run(5), run(6, conclusion="failure"), run(7)
        plan = self.plan(good, [pull(8)], [good, failed, expired],
                         {50: [artifact(8)], 60: [artifact(8)], 70: [artifact(8, expired=True)]})
        self.assertEqual(5, plan["run_number"])

    def test_build_without_apk_is_skipped(self):
        r = run(5)
        self.assertEqual("skip", self.plan(r, [pull(8)], [r], {})["action"])

    def test_build_finishing_after_close_cleans_up(self):
        r = run(5)
        self.assertEqual("cleanup", self.plan(r, [pull(8, state="closed")], [r], {50: [artifact(8)]})["action"])

    def test_close_event_checks_current_state(self):
        event = {"pull_request": {"number": 8}}
        for state, expected in (("closed", "cleanup"), ("open", "skip")):
            plan = p.make_plan(event, FakeGitHub([pull(8, state=state)], [], {}), FakeStore())
            self.assertEqual(expected, plan["action"])


class Storage(unittest.TestCase):
    def test_keys_reject_malformed_sha(self):
        with self.assertRaises(ValueError):
            p.apk_key(8, 5, "../../stable")

    def test_prune_keeps_latest_two_by_run_number(self):
        keys = [p.apk_key(8, n, SHA_A) for n in (9, 10, 100)] + [p.manifest_key(8)]
        self.assertEqual([p.apk_key(8, 9, SHA_A)], p.stale_keys(keys, 8))

    def test_cleanup_only_touches_this_pr_and_drops_manifest_first(self):
        store = FakeStore(keys=[p.apk_key(11, 5, SHA_A), p.manifest_key(11), p.apk_key(112, 5, SHA_A), "stable.json"])
        target = pull(11, state="closed")
        target["body"] = p.upsert_section("正文", "徽标")
        p.cleanup(FakeGitHub([target], [], {}), store, 11)
        self.assertEqual([p.manifest_key(11), p.apk_key(11, 5, SHA_A)], store.deleted)
        self.assertEqual("正文", target["body"])


class Publish(unittest.TestCase):
    def test_uploads_apk_before_manifest_then_links_it(self):
        writes = []

        class Client:
            def upload_file(self, _src, _bucket, key, ExtraArgs):
                writes.append((key, None))

            def put_object(self, Bucket, Key, Body, **_):
                writes.append((Key, json.loads(Body)))

        old = [p.apk_key(8, n, SHA_A) for n in (3, 4)]
        store = FakeStore(keys=[*old, p.apk_key(8, 5, SHA_B), p.manifest_key(8)])
        store.client, store.bucket, store.base = Client(), "bucket", "https://dl.example"
        target = pull(8)
        target["body"] = "正文"
        with tempfile.TemporaryDirectory() as d:
            apk = Path(d) / "a.apk"
            apk.write_bytes(b"PK")
            p.publish(FakeGitHub([target], [], {}), store, 8, SHA_B, 5, str(apk))

        self.assertEqual([p.apk_key(8, 5, SHA_B), p.manifest_key(8)], [key for key, _ in writes])
        manifest = writes[1][1]
        self.assertEqual((8, SHA_B, 5), (manifest["prNumber"], manifest["headSha"], manifest["runNumber"]))
        self.assertEqual(hashlib.sha256(b"PK").hexdigest(), manifest["sha256"])
        self.assertTrue(target["body"].startswith("正文"))
        self.assertIn(f"]({manifest['apkUrl']})", target["body"])
        self.assertEqual([old[0]], store.deleted)


class Extract(unittest.TestCase):
    def extract(self, files, limit=1000):
        with tempfile.TemporaryDirectory() as d:
            archive, target = Path(d) / "a.zip", Path(d) / "out.apk"
            with zipfile.ZipFile(archive, "w", zipfile.ZIP_DEFLATED) as z:
                for name, data in files:
                    z.writestr(name, data)
            p.extract_apk(archive, target, limit)
            self.assertEqual({"a.zip", "out.apk"}, {f.name for f in Path(d).iterdir()})
            return target.read_bytes()

    def test_ignores_path_inside_archive(self):
        self.assertEqual(b"PK", self.extract([("../../evil.apk", b"PK")]))

    def test_rejects_unexpected_content(self):
        for files in ([], [("a.sh", b"x")], [("a.apk", b"x"), ("b.apk", b"y")]):
            with self.subTest(files=files), self.assertRaises(ValueError):
                self.extract(files)

    def test_limits_decompressed_size(self):
        with self.assertRaises(ValueError):
            self.extract([("a.apk", b"0" * 5000)])


if __name__ == "__main__":
    unittest.main()
