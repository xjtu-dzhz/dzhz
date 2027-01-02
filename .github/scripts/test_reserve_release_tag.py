"""Run with python3 .github/scripts/test_reserve_release_tag.py."""
import os
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).with_name("reserve_release_tag.sh").resolve()
BASH = shutil.which("bash") or "bash"
TAG = "v6.7.0"


class ReserveReleaseTagTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory(ignore_cleanup_errors=True)
        self.addCleanup(temp.cleanup)
        self.repo = Path(temp.name) / "repo"
        self.repo.mkdir()
        self.remote = Path(temp.name) / "remote.git"
        self.git("init", "-q", "--bare", str(self.remote))
        self.git("init", "-q")
        self.git("remote", "add", "origin", str(self.remote))
        self.first = self.commit("first")
        self.second = self.commit("second")

    def git(self, *args):
        config = ("-c", "user.name=t", "-c", "user.email=t@example.com", "-c", "commit.gpgsign=false", "-c", "tag.gpgsign=false")
        done = subprocess.run(["git", *config, *args], cwd=self.repo, check=True, capture_output=True, text=True)
        return done.stdout.strip()

    def commit(self, message):
        self.git("commit", "-q", "--allow-empty", "-m", message)
        return self.git("rev-parse", "HEAD")

    def reserve(self, sha):
        env = os.environ | {"TAG": TAG, "GITHUB_SHA": sha}
        return subprocess.run([BASH, str(SCRIPT)], cwd=self.repo, env=env, capture_output=True, text=True, encoding="utf-8")

    def tagged(self):
        return self.git("ls-remote", "origin", f"refs/tags/{TAG}", f"refs/tags/{TAG}^{{}}").splitlines()[-1].split("\t")[0]

    def assertReserved(self, sha):
        result = self.reserve(sha)
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        self.assertEqual(sha, self.tagged())

    def test_same_commit_can_rerun(self):
        self.assertReserved(self.first)
        self.assertReserved(self.first)

    def test_another_commit_cannot_take_the_tag(self):
        """本地没有这个标签：占住它的那次运行在当前检出之后才推送。"""
        self.assertReserved(self.first)
        result = self.reserve(self.second)
        self.assertEqual(1, result.returncode, result.stdout + result.stderr)
        self.assertIn(f"{TAG} 已被提交 {self.first[:9]} 占用", result.stdout)
        self.assertEqual(self.first, self.tagged())

    def test_annotated_tag_is_resolved_to_its_commit(self):
        self.git("tag", "-a", TAG, "-m", TAG, self.first)
        self.git("push", "-q", "origin", TAG)
        self.assertReserved(self.first)
        self.assertEqual(1, self.reserve(self.second).returncode)

    def test_unreachable_remote_stops_the_release(self):
        self.git("remote", "set-url", "origin", str(self.remote) + "-missing")
        self.assertNotEqual(0, self.reserve(self.first).returncode)


if __name__ == "__main__":
    unittest.main()
