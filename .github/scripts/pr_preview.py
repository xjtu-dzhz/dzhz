#!/usr/bin/env python3
"""把 PR Gate 产出的 Debug APK 发布到 R2，并维护 PR 正文里的下载徽标（#1128、#1092）。

由 pr-preview.yml 调用，跑在默认分支的代码上，有写权限和密钥。PR 分支能改 pr-gate.yml，
所以产物里的一切都不可信：
- PR 编号、提交、运行序号只取自 GitHub API 与事件；产物名里的编号只用来在「该分支的 PR」中选一个；
- 产物只当数据处理：限定单个 APK、限定大小、不解压到产物指定的路径，也不执行；
- 对象键只由整数和十六进制提交号拼成。

子命令：plan（决定发布 / 只补正文 / 清理 / 跳过）、fetch（取 APK）、publish、body、cleanup、sweep。
"""
from __future__ import annotations

import argparse
import json
import os
import re
import sys
import urllib.error
import urllib.parse
import urllib.request
import zipfile
from pathlib import Path

import r2_publish as r2

WORKFLOW_FILE = "pr-gate.yml"
ROOT = "apk/pr/"
KEEP_BUILDS = 2  # 留上一个构建：刚读到旧清单、正在下载的人不会中途断掉
MAX_APK_BYTES = 300 * 1024 * 1024
ARTIFACT_NAME = re.compile(r"^pr-([1-9]\d{0,8})-debug-apk$")
SHA = re.compile(r"^[0-9a-f]{40}$")

START = "<!-- dzhz-pr-build:start -->"
END = "<!-- dzhz-pr-build:end -->"
# 标记须独占一行；中间不许再出现起始标记，免得落单的起始标记把作者写的内容一并圈进来
SECTION = re.compile(
    rf"^{re.escape(START)}[ \t]*\r?\n(?:(?!{re.escape(START)}).)*?^{re.escape(END)}[ \t]*(?=\r?$|\Z)",
    re.MULTILINE | re.DOTALL,
)


# ── 纯逻辑 ────────────────────────────────────────────────

def find_section(body: str):
    """最后一个完整的标记区段；徽标总是追加在末尾。"""
    found = None
    for found in SECTION.finditer(body):
        pass
    return found


def upsert_section(body: str, content: str) -> str:
    nl = "\r\n" if "\r\n" in body else "\n"
    section = f"{START}\n{content}\n{END}".replace("\n", nl)
    match = find_section(body)
    if match:
        return body[:match.start()] + section + body[match.end():]
    return f"{body}{nl}{nl}{section}" if body else section


def remove_section(body: str) -> str:
    match = find_section(body)
    if not match:
        return body
    before, after = body[:match.start()], body[match.end():]
    # 连同追加时补的那个空行一起去掉
    return re.sub(r"(?:\r?\n){1,2}\Z", "", before, count=1) + after


def badge(manifest: dict) -> str:
    number, sha7 = manifest["prNumber"], manifest["headSha"][:7]
    image = f"https://img.shields.io/badge/PR%20%23{number}-{sha7}-DBEAFE?logo=android"
    return f"[![下载 PR #{number} 的 Android 测试包（{sha7}）]({image})]({manifest['apkUrl']})"


def pr_prefix(number: int) -> str:
    return f"{ROOT}{int(number)}/"  # 末尾的斜杠不能省，否则 11 会匹配到 112


def manifest_key(number: int) -> str:
    return f"{pr_prefix(number)}latest.json"


def apk_key(number: int, run_number: int, sha: str) -> str:
    if not SHA.match(sha):
        raise ValueError(f"提交号不合法：{sha!r}")
    return f"{pr_prefix(number)}{int(run_number)}-{sha[:7]}/dzhz-pr-{int(number)}-{sha[:7]}.apk"


def stale_keys(keys: list[str], number: int, keep: int = KEEP_BUILDS) -> list[str]:
    shape = re.compile(rf"^{re.escape(pr_prefix(number))}(\d+)-[0-9a-f]{{7}}/")
    builds: dict[int, list[str]] = {}
    for key in keys:
        match = shape.match(key)
        if match:
            builds.setdefault(int(match.group(1)), []).append(key)
    return [k for run in sorted(builds, reverse=True)[keep:] for k in builds[run]]


def artifact_for(artifacts: list[dict], number: int) -> dict | None:
    for item in artifacts:
        match = ARTIFACT_NAME.match(item["name"])
        if match and int(match.group(1)) == number and not item["expired"]:
            return item
    return None


def pick_pr(run: dict, pulls: list[dict], artifacts: list[dict]) -> dict | None:
    """触发的那次构建属于哪个 PR：先按 API 给出的来源仓库 + 分支圈定，再用产物名在其中选。"""
    repo_id = (run.get("head_repository") or {}).get("id")
    if repo_id is None:
        return None
    mine = [
        p for p in pulls
        if (p["head"].get("repo") or {}).get("id") == repo_id and p["head"]["ref"] == run["head_branch"]
    ]
    return next((p for p in mine if artifact_for(artifacts, p["number"])), None)


def pick_build(pr: dict, runs: list[dict], artifacts_of) -> tuple[dict, dict] | None:
    """该 PR 最新一次成功且带 APK 的构建。看全部构建而不只看触发的那次，这样发布任务排队被顶掉也不会漏。"""
    repo_id = (pr["head"].get("repo") or {}).get("id")
    mine = [
        r for r in runs
        if repo_id is not None
        and (r.get("head_repository") or {}).get("id") == repo_id
        and r["head_branch"] == pr["head"]["ref"]
        and r["event"] == "pull_request"
        and r["conclusion"] == "success"
    ]
    for run in sorted(mine, key=lambda r: r["run_number"], reverse=True):
        artifact = artifact_for(artifacts_of(run["id"]), pr["number"])
        if artifact:
            return run, artifact
    return None


def should_publish(published: dict | None, run_number: int) -> bool:
    return published is None or published["runNumber"] < run_number


def extract_apk(archive: Path, target: Path, limit: int = MAX_APK_BYTES) -> None:
    with zipfile.ZipFile(archive) as z:
        files = [i for i in z.infolist() if not i.is_dir()]
        if len(files) != 1 or not files[0].filename.lower().endswith(".apk"):
            raise ValueError("产物里应当只有一个 APK")
        written = 0
        with z.open(files[0]) as src, open(target, "wb") as dst:
            while chunk := src.read(1024 * 1024):
                written += len(chunk)  # 按实际解出的字节数限制，不信压缩包声明的大小
                if written > limit:
                    raise ValueError("APK 超出大小上限")
                dst.write(chunk)


# ── GitHub 与 R2 ──────────────────────────────────────────

class GitHub:
    def __init__(self):
        self.repo = os.environ["GITHUB_REPOSITORY"]
        self.token = os.environ["GH_TOKEN"]

    def request(self, path: str, method: str = "GET", data: dict | None = None):
        req = urllib.request.Request(
            f"https://api.github.com/repos/{self.repo}/{path}",
            method=method,
            data=None if data is None else json.dumps(data).encode(),
            headers={"Accept": "application/vnd.github+json", "X-GitHub-Api-Version": "2022-11-28"},
        )
        # 下载产物会重定向到存储服务，令牌不能跟着发过去
        req.add_unredirected_header("Authorization", f"Bearer {self.token}")
        return urllib.request.urlopen(req, timeout=120)

    def json(self, path: str, **kwargs):
        with self.request(path, **kwargs) as response:
            return json.load(response)

    def pull(self, number: int) -> dict:
        return self.json(f"pulls/{int(number)}")

    def pulls_of(self, run: dict) -> list[dict]:
        owner = ((run.get("head_repository") or {}).get("owner") or {}).get("login")
        if not owner:
            return []
        query = urllib.parse.urlencode({"state": "all", "head": f"{owner}:{run['head_branch']}", "per_page": 100})
        return self.json(f"pulls?{query}")

    def runs_of(self, pr: dict) -> list[dict]:
        query = urllib.parse.urlencode({
            "branch": pr["head"]["ref"], "event": "pull_request", "status": "success", "per_page": 30,
        })
        return self.json(f"actions/workflows/{WORKFLOW_FILE}/runs?{query}")["workflow_runs"]

    def artifacts(self, run_id: int) -> list[dict]:
        return self.json(f"actions/runs/{int(run_id)}/artifacts?per_page=100")["artifacts"]

    def edit_body(self, number: int, change) -> None:
        """改之前现取正文，只在有变化时写回。"""
        body = self.pull(number)["body"] or ""
        updated = change(body)
        if updated == body:
            print(f"PR #{number} 正文无需改动")
            return
        self.json(f"pulls/{int(number)}", method="PATCH", data={"body": updated})
        print(f"PR #{number} 正文已更新")


class Store:
    def __init__(self):
        cfg = r2.require_r2_config()
        if cfg is None:
            raise SystemExit("::error::没配 R2_* secrets，无法发布 PR 测试包")
        self.bucket, self.base = cfg["R2_BUCKET"], cfg["R2_PUBLIC_BASE"]
        self.client = r2.build_client(cfg)

    def keys(self, prefix: str) -> list[str]:
        pages = self.client.get_paginator("list_objects_v2").paginate(Bucket=self.bucket, Prefix=prefix)
        return [obj["Key"] for page in pages for obj in page.get("Contents", [])]

    def manifest(self, number: int) -> dict | None:
        try:
            return json.loads(self.client.get_object(Bucket=self.bucket, Key=manifest_key(number))["Body"].read())
        except self.client.exceptions.NoSuchKey:
            return None

    def delete(self, keys: list[str]) -> None:
        for start in range(0, len(keys), 1000):
            result = self.client.delete_objects(
                Bucket=self.bucket, Delete={"Objects": [{"Key": k} for k in keys[start:start + 1000]]},
            )
            if result.get("Errors"):
                raise RuntimeError(f"R2 删除失败：{result['Errors']}")
        print(f"R2 删除 {len(keys)} 个对象")


def cleanup(gh: GitHub, store: Store, number: int) -> None:
    gh.edit_body(number, remove_section)
    # 清单先删，客户端不会读到指向已删安装包的清单
    keys = store.keys(pr_prefix(number))
    store.delete(sorted(keys, key=lambda k: k != manifest_key(number)))


def closed_number(event: dict) -> int | None:
    """pull_request_target（closed）事件里的 PR 编号。"""
    pr = event.get("pull_request")
    return int(pr["number"]) if pr else None


def make_plan(event: dict, gh: GitHub, store: Store) -> dict:
    number = closed_number(event)
    if number is None:
        run = event["workflow_run"]
        found = pick_pr(run, gh.pulls_of(run), gh.artifacts(run["id"]))
        if found is None:
            return {"action": "skip", "reason": "这次构建没有 APK，或找不到对应的 PR"}
        number = found["number"]
    pr = gh.pull(number)
    if pr["state"] != "open":
        return {"action": "cleanup", "pr": number, "reason": "PR 已关闭"}
    if "workflow_run" not in event:
        return {"action": "skip", "pr": number, "reason": "PR 已重新打开"}
    build = pick_build(pr, gh.runs_of(pr), gh.artifacts)
    if build is None:
        return {"action": "skip", "pr": number, "reason": "没有可发布的构建"}
    run, artifact = build
    if not should_publish(store.manifest(number), run["run_number"]):
        return {"action": "body", "pr": number, "reason": "已发布过同一次或更新的构建，只核对正文"}
    return {
        "action": "publish", "pr": number, "sha": run["head_sha"], "run_number": run["run_number"],
        "artifact": artifact["id"], "reason": f"发布第 {run['run_number']} 次构建",
    }


def publish(gh: GitHub, store: Store, number: int, sha: str, run_number: int, apk: str) -> None:
    key = apk_key(number, run_number, sha)
    sha256, size = r2.apk_digest_and_size(apk)
    r2.upload_file(store.client, store.bucket, apk, key, r2.CACHE_IMMUTABLE, "application/vnd.android.package-archive")
    manifest = {
        "schema": 1,
        "channel": "pr",
        "prNumber": number,
        "headSha": sha,
        "runNumber": run_number,
        "apkUrl": f"{store.base}/{key}",
        "sha256": sha256,
        "size": size,
        "publishedAt": r2.now_utc_iso(),
    }
    r2.upload_json(store.client, store.bucket, manifest, manifest_key(number), r2.CACHE_NO_CACHE)
    store.delete(stale_keys(store.keys(pr_prefix(number)), number))
    gh.edit_body(number, lambda body: upsert_section(body, badge(manifest)))


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = parser.add_subparsers(dest="cmd", required=True)
    sub.add_parser("plan")
    p_fetch = sub.add_parser("fetch")
    p_fetch.add_argument("--artifact", type=int, required=True)
    p_fetch.add_argument("--out", required=True)
    p_pub = sub.add_parser("publish")
    p_pub.add_argument("--pr", type=int, required=True)
    p_pub.add_argument("--sha", required=True)
    p_pub.add_argument("--run-number", type=int, required=True)
    p_pub.add_argument("--apk", required=True)
    for name in ("body", "cleanup"):
        sub.add_parser(name).add_argument("--pr", type=int, required=True)
    sub.add_parser("sweep")
    args = parser.parse_args()

    gh = GitHub()
    if args.cmd == "fetch":
        archive = Path(args.out).with_suffix(".zip")
        with gh.request(f"actions/artifacts/{args.artifact}/zip") as src, open(archive, "wb") as dst:
            while chunk := src.read(1024 * 1024):
                dst.write(chunk)
                if dst.tell() > MAX_APK_BYTES:
                    raise SystemExit("::error::产物超出大小上限")
        extract_apk(archive, Path(args.out))
        return 0

    store = Store()
    if args.cmd == "plan":
        event = json.loads(Path(os.environ["GITHUB_EVENT_PATH"]).read_text(encoding="utf-8"))
        plan = make_plan(event, gh, store)
        print(json.dumps(plan, ensure_ascii=False))
        with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as out:
            for key in ("action", "pr", "sha", "run_number", "artifact"):
                out.write(f"{key}={plan.get(key, '')}\n")
    elif args.cmd == "publish":
        publish(gh, store, args.pr, args.sha, args.run_number, args.apk)
    elif args.cmd == "body":
        manifest = store.manifest(args.pr)
        if manifest:
            gh.edit_body(args.pr, lambda body: upsert_section(body, badge(manifest)))
    elif args.cmd == "cleanup":
        cleanup(gh, store, args.pr)
    else:
        numbers = {m.group(1) for k in store.keys(ROOT) if (m := re.match(rf"^{ROOT}(\d+)/", k))}
        for number in sorted(map(int, numbers)):
            if gh.pull(number)["state"] != "open":
                cleanup(gh, store, number)
    return 0


if __name__ == "__main__":
    sys.exit(main())
