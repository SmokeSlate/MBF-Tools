"""Offline checks for the Pages download links and release notes."""
from pathlib import Path
import runpy
from tempfile import TemporaryDirectory
import unittest

site = runpy.run_path(str(Path(__file__).with_name("build-site.py")))


def release(tag, beta=False, filename="app-release.apk"):
    url = site["RELEASES"]
    return {
        "tag_name": tag,
        "published_at": "2026-12-13T00:00:00Z",
        "prerelease": beta,
        "html_url": f"{url}/tag/{tag}",
        "body": "## Changes\n<script>alert(1)</script>",
        "assets": [{
            "state": "uploaded",
            "size": 12345,
            "name": filename,
            "browser_download_url": f"{url}/download/{tag}/{filename}",
        }],
    }


class DownloadPages(unittest.TestCase):
    def render(self, items):
        with TemporaryDirectory() as temp:
            out = Path(temp)
            site["build"](out, items)
            pages = [(out / f).read_text(encoding="utf-8") for f in ("index.html", "beta/index.html")]
            for page in pages:
                self.assertNotIn("<script", page)
                self.assertNotIn("<!-- download -->", page)
            return pages

    def test_channels(self):
        stable, beta = self.render([
            release("4.0.1-beta.2", True),
            release("4.0.1-beta.11", True, "unsigned.apk"),
            release("4.0.1-beta.10", True),
            release("4.0", False, "debug.apk"),
            release("3.6.3"),
        ])
        self.assertIn("/download/3.6.3/", stable)
        self.assertNotIn("/download/4.0", stable)
        self.assertIn("/download/4.0.1-beta.10/", beta)
        self.assertNotIn("/download/3.6.3/", beta)
        self.assertIn("&lt;script&gt;", stable)

    def test_missing_stable(self):
        stable, beta = self.render([release("4.0.0-beta.1", True)])
        self.assertNotIn(".apk", stable)
        self.assertIn("Check GitHub for stable builds", stable)
        self.assertIn("Download beta APK", beta)

    def test_empty(self):
        for page in self.render([]):
            self.assertIn("Check GitHub", page)
            self.assertNotIn(".apk", page)


if __name__ == "__main__":
    unittest.main()
