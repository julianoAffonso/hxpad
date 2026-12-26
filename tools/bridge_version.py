#!/usr/bin/env python3
"""Which version of the Bridge people are told of (bridge-version.json, in the release "bridge").

The Bridge and the app are made from one repository and numbered by its commits, so nearly every version of the app gives the
Bridge a new number with nothing new in it. People are asked to update it only when what it is made of changed
(bridge/sources.txt) since the version they were last told of. A commit that touches one of those files and changes nothing for
who uses the Bridge (a comment, a new name) says so with "Bridge-Update: none"; one that matters from elsewhere (a library's new
version), with "Bridge-Update: yes".

  bridge_version.py next --previous previous.json --version 0.1.N    prints the file to publish
  bridge_version.py status --previous previous.json                  says what changed, and whether to publish
"""
import argparse
import json
import pathlib
import re
import subprocess

ROOT = pathlib.Path(__file__).resolve().parent.parent
TRAILER = re.compile(r'^Bridge-Update:\s*(none|yes)\s*$', re.I | re.M)


def git(*args, root=ROOT):
    return subprocess.run(['git', '-C', str(root), *args], check=True, capture_output=True, text=True).stdout


def sources(root=ROOT):
    lines = (root / 'bridge/sources.txt').read_text(encoding='utf-8').splitlines()
    return [l.strip() for l in lines if l.strip() and not l.startswith('#')]


def reasons(since, root=ROOT):
    """The commits since that one which change the Bridge for who uses it: (sha, subject)."""
    def log(*paths):
        out = git('log', '--no-merges', '--format=%H%x1f%s%x1f%B%x1e', f'{since}..HEAD', *(['--', *paths] if paths else []), root=root)
        return [tuple(c.strip('\n').split('\x1f')) for c in out.split('\x1e') if c.strip()]

    def says(body):
        found = TRAILER.findall(body)
        return found[-1].lower() if found else None
    touching = {sha for sha, _, body in log(*sources(root)) if says(body) != 'none'}
    return [(sha, subject) for sha, subject, body in log() if sha in touching or says(body) == 'yes']


def known(previous, root=ROOT):
    """The commit people were last told of, when the file names one this repository has."""
    sha = previous.get('commit', '')
    if not re.fullmatch(r'[0-9a-f]{40}', sha):
        return None
    ok = subprocess.run(['git', '-C', str(root), 'merge-base', '--is-ancestor', sha, 'HEAD'], capture_output=True).returncode == 0
    return sha if ok else None


def following(previous, version, root=ROOT):
    since = known(previous, root)
    if since and not reasons(since, root):
        return previous
    return {'versionCode': int(version.rsplit('.', 1)[1]), 'versionName': version, 'commit': git('rev-parse', 'HEAD', root=root).strip(), 'notes': []}


def main():
    p = argparse.ArgumentParser()
    p.add_argument('what', choices=['next', 'status'])
    p.add_argument('--previous', required=True)
    p.add_argument('--version')
    a = p.parse_args()
    f = pathlib.Path(a.previous)
    previous = json.loads(f.read_text(encoding='utf-8') or '{}') if f.exists() else {}
    if a.what == 'next':
        if not a.version:
            p.error('next needs --version')
        print(json.dumps(following(previous, a.version)))
        return
    since = known(previous)
    if not since:
        print('publish: nobody was told of a version yet')
        return
    why = reasons(since)
    print(f"{'publish' if why else 'nothing to publish'}: people have {previous['versionName']}; {len(why)} commit(s) change the Bridge since")
    for sha, subject in why:
        print(f'  {sha[:7]} {subject}')


if __name__ == '__main__':
    main()
