"""Run with python3 .github/scripts/test_validate_version_code.py."""
import os
import shutil
import stat
import subprocess
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).with_name("validate_version_code.sh").resolve()
BASH = shutil.which("bash") or "bash"
MAIN = "refs/heads/main"
DEV = "refs/heads/dev"


class ValidateVersionCodeTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory(ignore_cleanup_errors=True)
        self.addCleanup(temp.cleanup)
        self.repo = Path(temp.name) / "repo"
        self.repo.mkdir()
        # 不联网：假 curl 总是写出一份核心版本对不上的预览清单
        self.bin = Path(temp.name) / "bin"
        self.bin.mkdir()
        curl = self.bin / "curl"
        curl.write_text(
            "#!/usr/bin/env bash\n"
            'while [ $# -gt 0 ]; do [ "$1" = "-o" ] && out="$2"; shift; done\n'
            """echo '{"versionName": "0.0.1-beta.1", "versionCode": 1}' > "$out"\n""",
            encoding="utf-8",
            newline="\n",
        )
        curl.chmod(curl.stat().st_mode | stat.S_IXUSR)
        self.git("init", "-q")
        self.released = self.commit("6.6.7", 110)
        self.git("tag", "v6.6.7")

    def git(self, *args):
        config = ("-c", "user.name=t", "-c", "user.email=t@example.com", "-c", "commit.gpgsign=false")
        done = subprocess.run(["git", *config, *args], cwd=self.repo, check=True, capture_output=True, text=True)
        return done.stdout.strip()

    def commit(self, version, code):
        gradle = self.repo / "app" / "build.gradle.kts"
        gradle.parent.mkdir(exist_ok=True)
        gradle.write_text(f'versionCode = {code}\nversionName = "{version}"\n', encoding="utf-8")
        self.git("add", "-A")
        self.git("commit", "-q", "--allow-empty", "-m", f"{version} {code}")
        return self.git("rev-parse", "HEAD")

    def validate(self, version, code, sha, ref):
        env = os.environ | {
            "VERSION": version,
            "VERSION_CODE": str(code),
            "GITHUB_SHA": sha,
            "GITHUB_REF": ref,
            "R2_PUBLIC_BASE": "",
            "PATH": f"{self.bin}{os.pathsep}{os.environ['PATH']}",
        }
        return subprocess.run(
            [BASH, str(SCRIPT)], cwd=self.repo, env=env, capture_output=True, text=True, encoding="utf-8"
        )

    def test_main_rejects_released_version_from_another_commit(self):
        for code in (110, 111):
            with self.subTest(code=code):
                result = self.validate("6.6.7", code, self.commit("6.6.7", code), MAIN)
                self.assertEqual(1, result.returncode, result.stdout + result.stderr)
                self.assertIn(f"6.6.7 已从提交 {self.released[:9]} 发布", result.stdout)

    def test_main_allows_rerun_of_the_released_commit(self):
        result = self.validate("6.6.7", 110, self.released, MAIN)
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)

    def test_main_allows_rerun_with_annotated_tag(self):
        self.git("tag", "-f", "-a", "v6.6.7", "-m", "v6.6.7", self.released)
        result = self.validate("6.6.7", 110, self.released, MAIN)
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)

    def test_main_allows_new_version(self):
        result = self.validate("6.7.0", 120, self.commit("6.7.0", 120), MAIN)
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)

    def test_dev_is_left_to_the_core_version_check(self):
        """dev 忘了升号由 prerelease_version.sh 拦，这里不重复报错。"""
        result = self.validate("6.6.7", 110, self.commit("6.6.7", 110), DEV)
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)


if __name__ == "__main__":
    unittest.main()
