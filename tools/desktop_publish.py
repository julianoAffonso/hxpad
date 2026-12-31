#!/usr/bin/env python3
"""Publishes HXpad for computers one system at a time, each as soon as its own package has passed, in the release "desktop".

A run of desktop-packages.yml builds five packages, and GitHub may have no Mac for one of them for hours. This runs beside them:
whichever job ends well has its files put in the release then, and one that did not is left for "Re-run failed jobs", which
publishes only what is missing.

Two kinds of file tell the programs of a new version, both uploaded after the packages they speak of:
  desktop-version-SYSTEM.json   what is published for that system. A program reads its own
  desktop-version.json          what every system has: programs up to 0.1.538 know only this one, and it moves on when the last
                                system has caught up, so that none is offered a version its system does not have yet

  desktop_publish.py --repo OWNER/NAME --run ID --code N --intro release.md --out DIR
"""
import argparse
import hashlib
import json
import pathlib
import re
import shutil
import subprocess
import sys
import time

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import desktop_release  # noqa: E402

# each system: its job in the workflow, its files, and how the release's text calls it
SYSTEMS = {
    'mac-arm64': ('macOS arm64', ('tar.gz', 'zip'), 'Mac, Apple silicon'),
    'mac-x64': ('macOS x64', ('tar.gz', 'zip'), 'Mac, Intel'),
    'windows-x64': ('Windows x64', ('zip',), 'Windows'),
    'linux-x64': ('Linux x64', ('tar.gz', 'deb'), 'Linux, PC'),
    'linux-arm64': ('Linux arm64', ('tar.gz', 'deb'), 'Linux, ARM'),
}
ALL = 'desktop-version.json'
SUMS = 'SHA256SUMS.txt'
TITLE = 'HXpad for computers '
LATE = 'Not this version yet, it is on its way · Ainda não nesta versão, está a caminho:'


def own(system):
    return f'desktop-version-{system}.json'


def files(system):
    return [f'hxpad-desktop-{system}.{kind}' for kind in SYSTEMS[system][1]]


def merged(text, new):
    """The published sums with those of [new] (name to sum) in the place of the old ones."""
    lines = dict(line.split(maxsplit=1)[::-1] for line in text.splitlines() if line.strip())
    lines = {name.lstrip('*'): value for name, value in lines.items()}
    return ''.join(f'{value}  {name}\n' for name, value in sorted({**lines, **new}.items()))


def sha256(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


class Release:
    """The release as it stands, through gh."""

    def __init__(self, repo, folder):
        self.repo, self.folder = repo, pathlib.Path(folder)
        self.folder.mkdir(parents=True, exist_ok=True)

    def gh(self, *args):
        return subprocess.run(['gh', *args], check=True, capture_output=True, text=True).stdout

    def names(self):
        return self.gh('release', 'view', 'desktop', '-R', self.repo, '--json', 'assets', '--jq', '.assets[].name').split('\n')

    def read(self, name):
        """A published file's text, or None when there is none; a download that fails stops this."""
        if name not in self.names():
            return None
        return self.gh('release', 'download', 'desktop', '-R', self.repo, '--pattern', name, '--output', '-')

    def described(self):
        """The release's title and text."""
        said = json.loads(self.gh('release', 'view', 'desktop', '-R', self.repo, '--json', 'name,body'))
        return said['name'], said['body']

    def package(self, name):
        """A published package, with GitHub's proof of where it was made."""
        to = self.folder / 'published'
        to.mkdir(exist_ok=True)
        self.gh('release', 'download', 'desktop', '-R', self.repo, '--pattern', name, '--dir', str(to), '--clobber')
        self.gh('attestation', 'verify', str(to / name), '-R', self.repo)
        return to / name

    def write(self, name, text):
        path = self.folder / name
        path.write_text(text, encoding='utf-8')
        self.upload(path)

    def upload(self, *paths):
        self.gh('release', 'upload', 'desktop', *map(str, paths), '-R', self.repo, '--clobber')

    def describe(self, title, text, commit):
        notes = self.folder / 'notes.md'
        notes.write_text(text, encoding='utf-8')
        self.gh('api', '-X', 'PATCH', f'repos/{self.repo}/git/refs/tags/desktop', '-f', f'sha={commit}', '-F', 'force=true')
        self.gh('release', 'edit', 'desktop', '-R', self.repo, '--title', title, '--notes-file', str(notes), '--prerelease', '--latest=false')

    def jobs(self, run):
        """Each job's name and how it ended, None while it has not."""
        out = self.gh('api', '--paginate', f'repos/{self.repo}/actions/runs/{run}/jobs', '--jq', '.jobs[] | [.name, .conclusion // ""] | @tsv')
        return {name: end or None for name, end in (line.split('\t') for line in out.splitlines() if line)}

    def fetch(self, run, system):
        """The files of a system that passed, in a folder of their own, each with GitHub's proof of where it was made."""
        to = self.folder / system
        shutil.rmtree(to, ignore_errors=True)
        self.gh('run', 'download', str(run), '-R', self.repo, '-n', f'hxpad-desktop-{system}', '-D', str(to))
        paths = [to / name for name in files(system)]
        for path in paths:
            self.gh('attestation', 'verify', str(path), '-R', self.repo)
        return paths


def told(release):
    """The version the release's text says each system has: nothing for a release that was never described."""
    title, text = release.described()
    newest = re.fullmatch(re.escape(TITLE) + r'0\.1\.(\d+)', title.strip())
    if not newest:
        return {}
    first = text.replace('\r', '').split('\n\n')[0].split('\n')
    late = dict(re.findall(r'^- (.+): 0\.1\.(\d+)$', '\n'.join(first[1:]), re.M)) if first[0] == LATE else {}
    return {s: int(late.get(SYSTEMS[s][2], newest[1])) for s in SYSTEMS}


def published(release):
    """
    What each system has now, and those whose own file was lost. One with no file of its own has what all have, unless the release
    says that it had a newer one: then only its version is known, and the rest is that of all.
    """
    everyone = json.loads(release.read(ALL) or '{}')
    said, have, lost = told(release), {}, set()
    for s in SYSTEMS:
        have[s] = json.loads(release.read(own(s)) or 'null') or everyone
        if have[s] is everyone and said.get(s, 0) > everyone.get('versionCode', 0):
            if not everyone:
                raise ValueError(f'{own(s)} and {ALL} are missing from the release, which had 0.1.{said[s]} for this system: put one of them back')
            lost.add(s)
            have[s] = {**everyone, 'versionCode': said[s], 'versionName': f'0.1.{said[s]}'}
    return have, lost


def sums(release):
    """The published sums. Lost ones are made again from the packages in the release, and put there."""
    text = release.read(SUMS)
    if text is None:
        there = release.names()
        text = merged('', {name: sha256(release.package(name)) for s in SYSTEMS for name in files(s) if name in there})
        if text:
            release.write(SUMS, text)
    return text


def put(release, run, system, code, root=desktop_release.ROOT):
    """A system's packages and then its version. False when it had this one, or a newer, already."""
    have, lost = published(release)
    before = have[system]
    if system in lost:
        if code < before['versionCode']:
            raise ValueError(f"{own(system)} is missing from the release, which had {before['versionName']} for this system: 0.1.{code} is older. Run the newest one again")
        # its notes go from the last version that is known whole
        before = json.loads(release.read(ALL))
    kept = sums(release)
    if own(system) in release.names() and before.get('versionCode', 0) >= code:
        return False
    content, _ = desktop_release.following(before, code, root)      # before anything of it is uploaded
    paths = release.fetch(run, system)
    release.upload(*paths)
    release.write(SUMS, merged(kept, {p.name: sha256(p) for p in paths}))
    release.write(own(system), json.dumps(content, ensure_ascii=False))
    return True


def settle(release, intro):
    """What is said of all of them together: the version every system has, and the release's title and text. Says nothing twice."""
    have, lost = published(release)
    if not all(v.get('versionCode') for v in have.values()):
        return
    # of two with the same version, the one whose file is there
    slowest = min(SYSTEMS, key=lambda s: (have[s]['versionCode'], s in lost))
    top = max(SYSTEMS, key=lambda s: (have[s]['versionCode'], s not in lost))
    everyone = json.loads(release.read(ALL) or '{}')
    if slowest not in lost and have[slowest]['versionCode'] > everyone.get('versionCode', 0):
        release.write(ALL, json.dumps(have[slowest], ensure_ascii=False))
    if top in lost:
        return      # the release says it already, and only it knows
    newest = have[top]
    late = [s for s in SYSTEMS if have[s]['versionCode'] < newest['versionCode']]
    latest = newest['notes'][0] if newest['notes'] else {'en': [], 'pt': []}
    text = desktop_release.body(intro, newest, list(zip(latest['en'], latest['pt'])))
    if late:
        lines = [f"- {SYSTEMS[s][2]}: {have[s]['versionName']}" for s in late]
        text = LATE + '\n' + '\n'.join(lines) + '\n\n' + text
    release.describe(TITLE + newest['versionName'], text, newest['commit'])


def follow(release, run, code, intro, wait=time.sleep, limit=300, root=desktop_release.ROOT, say=print):
    """Until every job has ended: each that passed is published at once. Gives the systems that are not."""
    left = dict.fromkeys(SYSTEMS)
    quiet = []
    for _ in range(limit):
        ends = release.jobs(run)
        for system in [s for s, end in left.items() if end is None]:
            end = ends.get(SYSTEMS[system][0])
            if end == 'success':
                del left[system]
                # one that has all there is to tell already holds back none of the others
                try:
                    new = put(release, run, system, code, root)
                except desktop_release.NothingToTell as e:
                    quiet.append(e)
                    say(f"{SYSTEMS[system][2]}: nothing new to tell, left as it is", flush=True)
                    continue
                settle(release, intro)
                say(f"{SYSTEMS[system][2]}: 0.1.{code} {'published' if new else 'was there, or a newer one'}", flush=True)
            elif end:
                left[system] = end
        if all(left.values()):
            break
        wait(30)
    if len(quiet) == len(SYSTEMS):
        raise quiet[0]
    return {s: end or 'not ended' for s, end in left.items()}


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument('--repo', required=True)
    p.add_argument('--run', required=True)
    p.add_argument('--code', type=int, required=True)
    p.add_argument('--intro', required=True)
    p.add_argument('--out', required=True)
    a = p.parse_args()
    try:
        left = follow(Release(a.repo, a.out), a.run, a.code, pathlib.Path(a.intro).read_text(encoding='utf-8'))
    except ValueError as e:
        sys.exit(f'Not published: {e}')
    except subprocess.CalledProcessError as e:
        sys.exit(f"{' '.join(e.cmd[:4])}: {e.stderr.strip()}")
    if left:
        sys.exit('Not published: ' + ', '.join(f'{SYSTEMS[s][2]} ({end})' for s, end in left.items()) + '. "Re-run failed jobs" publishes only these.')


if __name__ == '__main__':
    main()
