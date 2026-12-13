"""Build the two download pages using only public GitHub release metadata."""
import html
import json
import os
from pathlib import Path
import re
import shutil
import sys
from urllib.request import Request, urlopen

REPO = "SmokeSlate/MBF-Tools"
RELEASES = f"https://github.com/{REPO}/releases"
DOCS = Path(__file__).resolve().parents[1] / "docs"


def releases():
    headers = {}
    if token := os.getenv("GITHUB_TOKEN"):
        headers["Authorization"] = f"Bearer {token}"
    page = 1
    while True:
        url = f"https://api.github.com/repos/{REPO}/releases?per_page=100&page={page}"
        with urlopen(Request(url, headers=headers), timeout=30) as response:
            batch = json.load(response)
        yield from (item for item in batch if not item["draft"])
        if len(batch) < 100:
            return
        page += 1


def apk(release):
    candidates = [
        asset for asset in release["assets"]
        if asset["state"] == "uploaded" and asset["size"] > 0
        and asset["name"].lower().endswith(".apk")
        and not re.search("debug|unsigned", asset["name"], re.I)
        and asset["browser_download_url"].startswith(RELEASES + "/download/")
    ]
    return max(candidates, key=lambda a: "mbf" in a["name"].lower(), default=None)


def download(item, label):
    if not item:
        return f'<a class="button" href="{RELEASES}">Check GitHub for {label} builds</a>'
    asset = apk(item)
    url = html.escape(asset["browser_download_url"])
    tag = html.escape(item["tag_name"])
    size = asset["size"] / 1048576
    return (f'<a class="button" href="{url}">Download {label} APK</a>'
            f'<span class="version">{tag} · {size:.1f} MB</span>')


def notes(item):
    tag = html.escape(item["tag_name"])
    date = html.escape(item["published_at"][:10])
    body = html.escape(item["body"] or "See GitHub for release details.")
    body = re.sub(r"^#{1,6} (.+)$", r"<b>\1</b>", body, flags=re.M)
    body = re.sub(r"\*\*([^*\n]+)\*\*", r"<b>\1</b>", body)
    body = re.sub(r"`([^`\n]+)`", r"<code>\1</code>", body)
    url = html.escape(item["html_url"])
    return (f'<details><summary>{tag} <time>{date}</time></summary>'
            f'<div class="notes">{body}</div><a href="{url}">Full notes and downloads</a></details>')


def build(out, items):
    stable = [r for r in items if not r["prerelease"]]
    betas = []
    for r in items:
        match = re.fullmatch(r"v?(\d+)\.(\d+)\.(\d+)-beta\.(\d+)", r["tag_name"])
        if r["prerelease"] and match and apk(r):
            betas.append((tuple(map(int, match.groups())), r))
    betas.sort(key=lambda entry: entry[0], reverse=True)
    (out / "beta").mkdir(parents=True, exist_ok=True)
    shutil.copytree(DOCS / "assets", out / "assets", dirs_exist_ok=True)
    for file in (".nojekyll", "site.css", "quest-one-click.md", "remote-support.md"):
        shutil.copyfile(DOCS / file, out / file)
    for path, channel, current, history in [
        ("index.html", "stable", next((r for r in stable if apk(r)), None), stable[:6]),
        ("beta/index.html", "beta", betas[0][1] if betas else None, [r for _, r in betas[:8]]),
    ]:
        page = (DOCS / path).read_text(encoding="utf-8")
        page = page.replace("<!-- download -->", download(current, channel))
        page = page.replace("<!-- releases -->", "\n".join(map(notes, history)))
        (out / path).write_text(page, encoding="utf-8")


if __name__ == "__main__":
    build(Path(sys.argv[1]), list(releases()))
