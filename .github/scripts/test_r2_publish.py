import io
import json
import unittest
from unittest.mock import Mock, patch

import r2_publish as r2


def release(number, code=120):
    version = f"6.7.0-dev.{number}"
    return {
        "draft": False, "prerelease": True, "name": f"Dev-{version}",
        "tag_name": f"v{version}", "body": f"<!-- versionCode: {code} -->",
        "published_at": "2026-12-27T12:00:00Z",
        "assets": [{
            "state": "uploaded", "digest": "sha256:" + "a" * 64, "size": 1234,
            "browser_download_url": (
                f"https://github.com/xjtu-dzhz/dzhz/releases/download/v{version}/xjtu-toolbox-dev-{version}.apk"
            ),
        }],
    }


class DevManifestTest(unittest.TestCase):
    def test_rerun_does_not_roll_back_manifest(self):
        releases = [release(9), release(10), release(11, code=119)]
        latest = r2.dev_manifest(releases, releases[0]["tag_name"])
        self.assertEqual(latest["versionName"], "6.7.0-dev.10")
        self.assertEqual(latest["versionCode"], 120)
        self.assertEqual(latest["apkUrl"], releases[1]["assets"][0]["browser_download_url"])

    def test_rejects_wrong_package_and_incomplete_releases(self):
        for change in ({"digest": None}, {"state": "new"}, {"browser_download_url": "https://example.org/app.apk"}):
            current = release(10)
            current["assets"][0].update(change)
            with self.subTest(change=change), self.assertRaises(ValueError):
                r2.dev_manifest([current, release(9)], current["tag_name"])

    def test_publishes_only_dev_json_and_checks_readback(self):
        current = release(10)
        client = Mock()
        client.get_object.side_effect = lambda **kw: {"Body": io.BytesIO(client.put_object.call_args.kwargs["Body"])}
        with patch.object(r2, "require_r2_config", return_value={"R2_BUCKET": "test"}), \
                patch.object(r2, "build_client", return_value=client), \
                patch("sys.argv", ["r2_publish.py", "dev", "--tag", current["tag_name"]]), \
                patch("sys.stdin", io.StringIO(json.dumps([current]))):
            self.assertEqual(r2.main(), 0)
        client.upload_file.assert_not_called()
        client.put_object.assert_called_once()
        client.get_object.assert_called_once_with(Bucket="test", Key="dev.json")
        sent = client.put_object.call_args.kwargs
        self.assertEqual(sent["Key"], "dev.json")
        self.assertEqual(sent["CacheControl"], "no-cache")
        manifest = json.loads(sent["Body"])
        self.assertEqual(manifest["channel"], "dev")
        self.assertEqual(manifest["sha256"], "a" * 64)


if __name__ == "__main__":
    unittest.main()
