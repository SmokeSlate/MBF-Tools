"""Build the download page and archives using only public GitHub release metadata."""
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
    body = "\n".join(line.rstrip() for line in body.splitlines()).strip()
    body = re.sub(r"^#{1,6} (.+)$", r"<b>\1</b>", body, flags=re.M)
    body = re.sub(r"\*\*([^*\n]+)\*\*", r"<b>\1</b>", body)
    body = re.sub(r"`([^`\n]+)`", r"<code>\1</code>", body)
    url = html.escape(item["html_url"])
    asset = apk(item)
    link = (f'<a class="button secondary" href="{html.escape(asset["browser_download_url"])}">Download APK</a>'
            if asset else f'<a href="{url}">View release</a>')
    return f"""<article class="release">
  <div class="release-head">
    <div><h3>{tag}</h3><time>{date}</time></div>
    {link}
  </div>
  <details><summary>Release notes</summary>
    <div class="notes">{body}</div>
    <a href="{url}">View on GitHub</a>
  </details>
</article>"""


def replace_section(page, name, content):
    start, end = f"<!-- {name} -->", f"<!-- /{name} -->"
    before, rest = page.split(start, 1)
    _, after = rest.split(end, 1)
    return before + start + content + end + after


def build(out, items):
    stable = [r for r in items if not r["prerelease"]]
    betas = [r for r in items if r["prerelease"]]
    latest = next((r for r in stable if apk(r)), None)
    # Older prereleases used plain numeric tags. Keep them in the archive.
    versions = []
    for item in betas:
        match = re.fullmatch(r"v?(\d+)\.(\d+)\.(\d+)-beta\.(\d+)", item["tag_name"])
        if match and apk(item):
            versions.append((tuple(map(int, match.groups())), item))
    beta = (max(versions, key=lambda entry: entry[0])[1] if versions
            else next((r for r in betas if apk(r)), None))

    snapshot = out.resolve() == DOCS.resolve()
    if not snapshot:
        shutil.copytree(DOCS / "assets", out / "assets", dirs_exist_ok=True)
        for file in (".nojekyll", "site.css", "quest-one-click.md", "remote-support.md"):
            shutil.copyfile(DOCS / file, out / file)
    for path, channel, current, history in [
        ("index.html", "release", latest, None),
        ("releases/index.html", None, None, stable),
        ("beta/index.html", "beta", beta, betas),
    ]:
        page = (DOCS / path).read_text(encoding="utf-8")
        if channel:
            button = download(current, channel)
            if snapshot and channel == "release":
                button = (f'<a class="button" href="{RELEASES}/latest/download/app-release.apk">'
                          'Download release APK</a>')
            page = replace_section(page, "download", button)
        if history is not None:
            entries = "\n".join(map(notes, history)) or "<p>No releases yet.</p>"
            page = replace_section(page, "releases", "\n" + entries + "\n")
        (out / path).parent.mkdir(parents=True, exist_ok=True)
        with (out / path).open("w", encoding="utf-8", newline="\n") as output:
            output.write(page)


if __name__ == "__main__":
    build(Path(sys.argv[1]), list(releases()))
