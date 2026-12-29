#!/usr/bin/env python3
"""Which version HXpad for computers tells of (desktop-version.json, in the release "desktop"), and the release's text.

The file is the shape the program reads (PublishedVersion, as the Android app's), with one thing more, the commit it was made
from: the next release's notes are those of the commits since that one (tools/release_notes.py). The file is uploaded last, so a
publication that stopped half way leaves the commit where it was and no note is lost. The first release has no notes: nobody
has an older program to be told.

  desktop_release.py --previous previous.json --code N --intro intro.md --out desktop-version.json --body notes.md

previous.json is the published file, or {} when there is none yet.
"""
import argparse
import json
import pathlib
import re
import subprocess
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import release_notes  # noqa: E402

ROOT = pathlib.Path(__file__).resolve().parent.parent


class NothingToTell(ValueError):
    """What came since is of no interest to the people who use it."""


def git(*args, root=ROOT):
    return subprocess.run(['git', '-C', str(root), *args], check=True, capture_output=True, text=True).stdout


def notes_since(commit, root=ROOT):
    """release_notes.notes_in, over the commits of [root] since [commit]."""
    before = release_notes.git
    release_notes.git = lambda *args: git(*args, root=root)
    try:
        return release_notes.notes_in(f'{commit}..HEAD')
    finally:
        release_notes.git = before


def following(previous, code, root=ROOT):
    """(the file's content, the notes of this version). Raises ValueError when there is nothing that may be published."""
    head = git('rev-parse', 'HEAD', root=root).strip()
    name = f'0.1.{code}'
    if not previous:
        return {'versionCode': code, 'versionName': name, 'notes': [], 'commit': head}, []
    since, published = previous.get('commit', ''), previous.get('versionCode')
    if not isinstance(published, int) or not re.fullmatch(r'[0-9a-f]{40}', since):
        raise ValueError('the published file names no version or no commit')
    if code <= published:
        raise ValueError(f'0.1.{published} is published: {name} is not newer')
    if subprocess.run(['git', '-C', str(root), 'merge-base', '--is-ancestor', since, head], capture_output=True).returncode != 0:
        raise ValueError(f'the published commit {since[:7]} is not behind this one')
    notes = notes_since(since, root)
    if not notes:
        raise NothingToTell(f'no release notes since 0.1.{published}: nothing to tell people. {release_notes.HOW}')
    return {**release_notes.with_history(code, name, notes, previous), 'commit': head}, notes


def body(intro, content, notes):
    """The release's description: what's new, when something is, over the text that always stands."""
    text = intro.replace('@VERSION@', content['versionName']).replace('@COMMIT@', content['commit'])
    return (release_notes.body(notes) + '\n' if notes else '') + text


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument('--previous', required=True)
    p.add_argument('--code', type=int, required=True)
    p.add_argument('--intro', required=True)
    p.add_argument('--out', required=True)
    p.add_argument('--body', required=True)
    a = p.parse_args()
    try:
        content, notes = following(json.loads(pathlib.Path(a.previous).read_text(encoding='utf-8')), a.code)
    except ValueError as e:
        sys.exit(f'Not published: {e}')
    pathlib.Path(a.out).write_text(json.dumps(content, ensure_ascii=False), encoding='utf-8')
    pathlib.Path(a.body).write_text(body(pathlib.Path(a.intro).read_text(encoding='utf-8'), content, notes), encoding='utf-8')
    print(f"{content['versionName']}: {len(notes)} release notes")


if __name__ == '__main__':
    main()
