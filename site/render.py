#!/usr/bin/env python3
"""Text steps of site/build.sh (standard library only). Usage: render.py OUTDIR [TAG]

- privacy.html: renders PRIVACY.md (headings, paragraphs, lists, bold, italics, links)
  and fails on Markdown it does not know, so the policy is never shown half-rendered.
- index.html: checks that the permission table matches the allowlist in
  scripts/check-permissions.sh and the removals in the app manifest, copies the
  manifest's removal block into the page, stamps the release tag, and drops the
  "Coming in x.y.z" notes for versions that are already released.
"""
import html
import pathlib
import re
import sys

out = pathlib.Path(sys.argv[1])
tag = sys.argv[2] if len(sys.argv) > 2 else ""


def fail(msg):
    sys.exit(f"site/render.py: {msg}")


# ---------- PRIVACY.md -> privacy.html ----------
def inline(text):
    text = html.escape(text, quote=False)
    text = re.sub(r"\*\*(.+?)\*\*", r"<strong>\1</strong>", text)
    text = re.sub(r"(?<![\w*])_(.+?)_(?!\w)", r"<em>\1</em>", text)
    text = re.sub(r"\[([^\]]+)\]\((https?://[^)\s]+)\)", r'<a href="\2">\1</a>', text)
    text = re.sub(r'(?<![">])(https?://[^\s<]+[^\s<.,;:)])', r'<a href="\1">\1</a>', text)
    return text


def markdown(src):
    blocks, para, items = [], [], []

    def flush():
        if para:
            blocks.append(f"<p>{inline(' '.join(para))}</p>")
            para.clear()
        if items:
            blocks.append("<ul>\n" + "\n".join(f"<li>{inline(i)}</li>" for i in items) + "\n</ul>")
            items.clear()

    for line in src.splitlines():
        s = line.strip()
        if not s:
            flush()
        elif m := re.match(r"(#{1,2}) (.+)", s):
            flush()
            level = len(m.group(1))
            blocks.append(f"<h{level}>{inline(m.group(2))}</h{level}>")
        elif s.startswith("- "):
            if para:
                flush()
            items.append(s[2:])
        elif re.match(r"(#{3,}|[>|`]|\d+\. |\* |<)", s):
            fail(f"PRIVACY.md uses Markdown this renderer does not support: {s[:40]!r}")
        elif items:
            items[-1] += " " + s
        else:
            para.append(s)
    flush()
    return "\n".join(blocks)


policy = markdown(pathlib.Path("PRIVACY.md").read_text(encoding="utf-8"))
if "<h1>" not in policy:
    fail("PRIVACY.md has no '# ' title")
page = out / "privacy.html"
text, n = re.subn(r"<!--privacy-->.*?<!--/privacy-->", lambda _: policy, page.read_text(encoding="utf-8"), flags=re.S)
if n != 1:
    fail("privacy.html has no <!--privacy--> block")
page.write_text(text, encoding="utf-8")

# ---------- index.html ----------
index = out / "index.html"
text = index.read_text(encoding="utf-8")

# The permission table must say exactly what CI enforces and what the manifest removes.
script = pathlib.Path("scripts/check-permissions.sh").read_text(encoding="utf-8")
m = re.search(r'allowed="([^"]+)"', script)
if not m:
    fail("no allowed=\"...\" list in scripts/check-permissions.sh")
allowed = set(m.group(1).split())
manifest = pathlib.Path("app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
removed = set(re.findall(r'<uses-permission android:name="([^"]+)" tools:node="remove" />', manifest))
on_page = set(re.findall(r'data-perm="([^"]+)"', text))
removed_on_page = set(re.findall(r'data-removed="([^"]+)"', text))
aapt = re.search(r'<pre id="aapt-out"><code>(.*?)</code></pre>', text, re.S)
in_output = set(re.findall(r"name='([^']+)'", aapt.group(1))) if aapt else set()
for label, page_set, truth in (
    ("permission table", on_page, allowed),
    ("aapt2 example output", in_output, allowed),
    ("removed permissions", removed_on_page, removed),
):
    if page_set != truth:
        fail(f"{label} is out of date: missing {sorted(truth - page_set)}, extra {sorted(page_set - truth)}")

# The manifest's removal block, verbatim.
lines = manifest.splitlines()
start = next((i for i, l in enumerate(lines) if "Privacy guarantee" in l), None)
end = max((i for i, l in enumerate(lines) if 'tools:node="remove"' in l), default=None)
if start is None or end is None:
    fail("could not find the removal block in the manifest")
excerpt = html.escape("\n".join(l.strip() for l in lines[start:end + 1] if l.strip()), quote=False)
text, n = re.subn(r"<!--manifest-->.*?<!--/manifest-->", lambda _: excerpt, text, flags=re.S)
if n != 1:
    fail("index.html has no <!--manifest--> block")


def version(s):
    return tuple(int(x) for x in re.findall(r"\d+", s)[:3])


if tag:
    text = re.sub(r"<!--version-->[^<]*<!--/version-->", tag, text)
    released = version(tag)
    text = re.sub(
        r'\s*<span class="next" data-v="([^"]+)">[^<]*</span>',
        lambda mm: "" if version(mm.group(1)) <= released else mm.group(0),
        text,
    )
else:
    text = re.sub(r"<!--/?version-->", "", text)
index.write_text(text, encoding="utf-8")
print(f"rendered privacy.html; index.html checked ({len(allowed)} allowed, {len(removed)} removed), tag {tag or 'none'}")
