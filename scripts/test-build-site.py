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
            pages = [(out / f).read_text(encoding="utf-8") for f in ("index.html", "releases/index.html", "beta/index.html")]
            for page in pages:
                self.assertEqual(page.lower().count("<script"), 1)
                self.assertIn('<script defer src="https://umami.smke.gg/script.js" ', page)
                self.assertNotIn("<script", page.split("</head>")[1].lower())
                self.assertNotIn("<!-- download --><!-- /download -->", page)
            return pages

    def test_release_body_links_stay_plain_text(self):
        item = release("4.0")
        item["body"] = '[guide](https://example.org) [unsafe](javascript:demo) <a href="x">raw</a>'
        body = site["notes"](item).split('<div class="notes">')[1].split("</div>")[0]
        self.assertIn("[guide](https://example.org)", body)
        self.assertIn("&lt;a href=&quot;x&quot;&gt;", body)
        self.assertNotIn("<a", body)

    def test_channels(self):
        stable, archive, beta = self.render([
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
        self.assertIn("&lt;script&gt;", archive)
        self.assertIn("/download/3.6.3/", archive)
        self.assertNotIn("-beta.", archive)
        self.assertNotIn("unsigned.apk", beta)
        self.assertNotIn("debug.apk", archive)

    def test_missing_stable(self):
        stable, archive, beta = self.render([release("4.0.0-beta.1", True)])
        self.assertNotIn(".apk", stable)
        self.assertIn("Check GitHub for release builds", stable)
        self.assertIn("Download beta APK", beta)

    def test_full_archives_and_legacy_beta_tags(self):
        items = [release(f"3.{n}") for n in range(12)]
        items += [release(f"2.{n}", True) for n in range(10)]
        home, archive, beta = self.render(items)
        self.assertIn('href="releases/index.html"', home)
        self.assertIn('href="../beta/index.html"', archive)
        self.assertEqual(archive.count("Download APK"), 12)
        self.assertEqual(beta.count("Download APK"), 10)
        self.assertIn("Download beta APK", beta)

    def test_checked_in_pages(self):
        docs = site["DOCS"]
        home = (docs / "index.html").read_text(encoding="utf-8")
        self.assertIn("/latest/download/app-release.apk", home)
        for path in ("releases/index.html", "beta/index.html"):
            self.assertIn("Download APK", (docs / path).read_text(encoding="utf-8"))

    def test_empty(self):
        for page in self.render([]):
            self.assertTrue("Check GitHub" in page or "No releases yet." in page)
            self.assertNotIn(".apk", page)


if __name__ == "__main__":
    unittest.main()
