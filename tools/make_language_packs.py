#!/usr/bin/env python3
"""Builds one file for each language, with the models from and to English.

The app has no internet access: the browser downloads a pack and the app imports it. The
catalog written here pins the SHA-256 of every pack, and the app refuses anything else.

Only the standard library is used. Usage:

    python3 tools/make_language_packs.py --repository owner/name --tag languages-1 \
        --output packs [--languages it,es,fr]
"""
import argparse
import hashlib
import json
import pathlib
import re
import shutil
import sys
import time
import urllib.error
import urllib.request
import zipfile

HUB = "https://huggingface.co"
AGENT = "ZeroCircle-language-packs"

# The Hub does not have every model: a language without both directions is skipped.
LANGUAGES = {
    code: (f"en-{code}", f"{code}-en")
    for code in (
        "af ar bg ca cs da de el es et fi fr he hi hu id it lt lv nl pl ro ru sk sv th tl "
        "tr uk ur vi zh"
    ).split()
}
LANGUAGES["ja"] = ("en-jap", "ja-en")
LANGUAGES["mul"] = ("en-mul", "mul-en")

FILES = (
    "vocab.json",
    "source.spm",
    "onnx/encoder_model_quantized.onnx",
    "onnx/decoder_model_quantized.onnx",
)
# The model cards and the project of the authors name one of these each. Both allow
# redistribution with credit, and the notice in each pack satisfies both.
ALLOWED_LICENSES = {"apache-2.0", "cc-by-4.0"}

NOTICE = """Opus-MT translation models for ZeroCircle

By Jorg Tiedemann and the Language Technology Research Group at the University of
Helsinki, https://github.com/Helsinki-NLP/Opus-MT
Converted to the ONNX format and quantized by Xenova, https://huggingface.co/Xenova

The project of the authors publishes the models under the Creative Commons Attribution 4.0
International license, https://creativecommons.org/licenses/by/4.0/
Their model cards on Hugging Face name the license written next to each model below. The
Apache License, Version 2.0 is in LICENSE-APACHE.txt.

ZeroCircle only collected the files in this archive: their content was not changed.

Models:
"""


class Missing(Exception):
    """The Hub does not have it."""


def request(url, attempts=6):
    """Opens a page, waiting as long as the Hub asks when there are too many requests."""
    for attempt in range(attempts):
        try:
            return urllib.request.urlopen(
                urllib.request.Request(url, headers={"User-Agent": AGENT}), timeout=60)
        except urllib.error.HTTPError as error:
            # The Hub answers 401 for models that do not exist, to hide the private ones.
            if error.code in (401, 403, 404):
                raise Missing(url) from error
            if error.code != 429 and error.code < 500:
                raise
            wait = re.search(r"t=(\d+)", error.headers.get("RateLimit", ""))
            delay = int(wait.group(1)) + 1 if wait else 10 * 2 ** attempt
        except urllib.error.URLError:
            delay = 10 * 2 ** attempt
        if attempt + 1 < attempts:
            print(f"  waiting {delay} s", flush=True)
            time.sleep(min(delay, 600))
    raise RuntimeError(f"No answer: {url}")


def read_json(url):
    with request(url) as answer:
        return json.load(answer)


def license_of(name):
    card = read_json(f"{HUB}/api/models/Helsinki-NLP/{name}").get("cardData") or {}
    value = card.get("license")
    if value not in ALLOWED_LICENSES:
        raise Missing(f"{name}: license {value!r} is not accepted")
    return value


def describe(pair):
    """Finds the exact version of a model, with the expected size and hash of its files."""
    name = f"opus-mt-{pair}"
    repo = f"Xenova/{name}"
    revision = read_json(f"{HUB}/api/models/{repo}")["sha"]
    if not re.fullmatch(r"[0-9a-f]{40}", revision):
        raise RuntimeError(f"{repo}: strange revision")
    tree = {
        entry["path"]: entry
        for entry in read_json(f"{HUB}/api/models/{repo}/tree/{revision}?recursive=true")
    }
    if any(path not in tree for path in FILES):
        raise Missing(f"{repo}: some files are missing")
    return {
        "repo": repo, "revision": revision, "license": license_of(name),
        "files": {path: tree[path] for path in FILES},
    }


def download(model, path, target):
    """Downloads one file and checks that it is the one that the Hub describes."""
    entry = model["files"][path]
    digest = hashlib.sha256()
    with request(f"{HUB}/{model['repo']}/resolve/{model['revision']}/{path}") as answer:
        with target.open("wb") as output:
            while chunk := answer.read(1 << 20):
                digest.update(chunk)
                output.write(chunk)
    if target.stat().st_size != entry["size"]:
        raise RuntimeError(f"{model['repo']}/{path}: wrong size")
    expected = (entry.get("lfs") or {}).get("oid")
    if expected and expected.removeprefix("sha256:") != digest.hexdigest():
        raise RuntimeError(f"{model['repo']}/{path}: wrong hash")


def add(archive, name, source):
    """Same content, same archive: no dates and no permissions of this computer."""
    info = zipfile.ZipInfo(name, date_time=(2020, 1, 1, 0, 0, 0))
    info.compress_type = zipfile.ZIP_DEFLATED
    info.external_attr = 0o644 << 16
    if isinstance(source, str):
        archive.writestr(info, source)
        return
    info.file_size = source.stat().st_size
    with source.open("rb") as content, archive.open(info, "w") as output:
        shutil.copyfileobj(content, output, 1 << 20)


def build(code, models, output, apache):
    work = output / "work"
    pack = output / f"zerocircle-{code}.zip"
    notice = NOTICE + "".join(
        f"- {m['repo']}, version {m['revision']}, {m['license']}\n" for m in models)
    try:
        with zipfile.ZipFile(pack, "w") as archive:
            add(archive, "NOTICE.txt", notice)
            add(archive, "LICENSE-APACHE.txt", apache)
            for model in models:
                for path in FILES:
                    work.mkdir(exist_ok=True)
                    file = work / "file"
                    download(model, path, file)
                    folder = model["repo"].replace("/", "_")
                    add(archive, f"{folder}/{pathlib.PurePosixPath(path).name}", file)
    finally:
        shutil.rmtree(work, ignore_errors=True)
    with pack.open("rb") as content:
        return pack, hashlib.file_digest(content, "sha256").hexdigest()


def apache_text():
    """The license that the app already includes, so there is only one copy to maintain."""
    root = pathlib.Path(__file__).resolve().parent.parent
    text = (root / "app/src/main/assets/third_party_licenses.txt").read_text("utf-8")
    start = re.search(r"^ +Apache License$", text, re.MULTILINE).start()
    end = text.index("limitations under the License.", start)
    return text[start:end] + "limitations under the License.\n"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--repository", required=True)
    parser.add_argument("--tag", required=True)
    parser.add_argument("--output", type=pathlib.Path, required=True)
    parser.add_argument("--languages", default="")
    options = parser.parse_args()
    if not re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+", options.repository):
        parser.error("bad repository")
    if not re.fullmatch(r"[a-z0-9][a-z0-9.-]*", options.tag):
        parser.error("bad tag")
    codes = [code.strip() for code in options.languages.split(",") if code.strip()]
    unknown = set(codes) - set(LANGUAGES)
    if unknown:
        parser.error(f"unknown languages: {', '.join(sorted(unknown))}")

    options.output.mkdir(parents=True, exist_ok=True)
    apache = apache_text()
    packs = []
    for code in codes or LANGUAGES:
        try:
            models = [describe(pair) for pair in LANGUAGES[code]]
        except Missing as error:
            print(f"{code}: skipped, {error}", flush=True)
            continue
        file, digest = build(code, models, options.output, apache)
        size = file.stat().st_size
        print(f"{code}: {size / 1e6:.0f} MB", flush=True)
        packs.append({
            "language": code,
            "url": f"https://github.com/{options.repository}/releases/download/"
                   f"{options.tag}/{file.name}",
            "bytes": size,
            "sha256": digest,
        })
    if not packs:
        sys.exit("No pack was made")
    catalog = options.output / "translation_packs.json"
    catalog.write_text(json.dumps({"packs": packs}, indent=2) + "\n", "ascii")


if __name__ == "__main__":
    main()
