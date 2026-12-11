#!/usr/bin/env python3
"""Release multiple flavor builds to one GitHub release and update the server's update manifest.

Usage:
    python3 tools/release_flavors.py --channel beta --dry-run      # Build, validate, and generate the manifest only
    python3 tools/release_flavors.py --channel beta                # Build + publish to GitHub + upload to the server
    python3 tools/release_flavors.py --channel beta --skip-build   # Reuse existing artifacts

Artifact naming:
    all            RootMyS24-v<ver>-build<code>.apk          (preserves the legacy naming)
    s24/s25/...    RootMyS24-v<ver>-build<code>-<flavor>.apk

Manifest (written to server dl/latest.json):
    {"versionName","versionCode","releasedAt","notes","channels":{flavor:{file,sha256,mirror}}}

⚠️ APKs in server dl/ are the **primary download source** (GitHub is often inaccessible from China).
   The script uploads them by default; to publish only on GitHub, use --skip-server and add a "url" field to the manifest.
"""
import argparse
import hashlib
import json
import os
import re
import shutil
import subprocess
import tempfile
import sys
import time
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
REPO = 'NanoTurtle1145/root-my-s24'
SSH_TOOL = os.path.expanduser('~/.config/dsh/rms24_api_ssh.py')
GH_TOKEN = os.path.expanduser('~/.config/dsh/github.token')
REMOTE_DL = '/www/wwwroot/ntblog_cn/rms24_api/dl'
STAGE = '/tmp/rms24-release'

FLAVORS = ['all', 's24', 's25', 's23', 's26', 'fold', 'w', 'exp']
# Default release set: all + series with verified payloads + the test build.
# s25/s23/s26/w currently have no verified payloads (no bundled payloads); add them once verified entries exist.
RELEASE_FLAVORS = ['all', 's24', 'fold', 'exp']
JDK = '/usr/lib/jvm/java-21-openjdk'


def sh(cmd, timeout=1800, env=None):
    e = dict(os.environ)
    e.setdefault('JAVA_HOME', JDK)
    if env:
        e.update(env)
    r = subprocess.run(cmd, shell=isinstance(cmd, str), capture_output=True,
                       text=True, timeout=timeout, cwd=ROOT, env=e)
    return r.returncode, (r.stdout or '') + (r.stderr or '')


def git(*args):
    rc, out = sh(['git'] + list(args), timeout=120)
    return out.strip() if rc == 0 else ''


def apk_path(flavor):
    return os.path.join(ROOT, 'app/build/outputs/apk', flavor, 'release',
                        'app-%s-release.apk' % flavor)


def sha256_of(path):
    h = hashlib.sha256()
    with open(path, 'rb') as fh:
        for b in iter(lambda: fh.read(1 << 20), b''):
            h.update(b)
    return h.hexdigest()


def aapt_badging(apk):
    bt = '/home/nt/\u9879\u76ee/samsung_root_research/06_\u5de5\u5177\u94fe/android-14'
    rc, out = sh([os.path.join(bt, 'aapt'), 'dump', 'badging', apk], timeout=120)
    m = re.search(r"versionCode='(\d+)' versionName='([^']*)'", out)
    return (int(m.group(1)), m.group(2)) if m else (None, None)


def verify_signature(apk):
    bt = '/home/nt/\u9879\u76ee/samsung_root_research/06_\u5de5\u5177\u94fe/android-14'
    rc, out = sh([os.path.join(bt, 'apksigner'), 'verify', '--print-certs', apk],
                 timeout=180, env={'JAVA_HOME': JDK})
    m = re.search(r'certificate SHA-256 digest: ([a-f0-9]+)', out)
    return m.group(1) if m else ''


def build(flavor, channel):
    task = ':app:assemble%sRelease' % (flavor[0].upper() + flavor[1:])
    print('  build %-5s -> %s' % (flavor, task))
    rc, out = sh([os.path.join(ROOT, 'gradlew'), task,
                  '-Prms24Channel=%s' % channel, '--console=plain'], timeout=3600)
    if rc != 0:
        tail = '\n'.join(out.strip().splitlines()[-15:])
        sys.exit('Build failed for %s:\n%s' % (flavor, tail))


def gh_api(method, url, data=None):
    tok = open(GH_TOKEN).read().strip()
    body = json.dumps(data).encode() if data is not None else None
    req = urllib.request.Request(url, data=body, method=method, headers={
        'Authorization': 'Bearer ' + tok,
        'Accept': 'application/vnd.github+json',
        'User-Agent': 'rootmys24-release',
        'Content-Type': 'application/json',
    })
    try:
        with urllib.request.urlopen(req, timeout=180) as r:
            return r.status, json.loads(r.read().decode() or '{}')
    except urllib.error.HTTPError as e:
        return e.code, json.loads(e.read().decode() or '{}')


def upload_asset(upload_url, apk, name):
    """Upload a release asset.

    ⚠️ The token **must not** be passed in curl's -H argument: uploading 48 MB takes several
    minutes, during which it remains visible in `ps` and readable by any local user. Use a curl
    config file with 600 permissions instead and delete it immediately afterward (-K reads the
    header from the file, leaving only its path on the command line).
    """
    tok = open(GH_TOKEN).read().strip()
    fd, cfg_path = tempfile.mkstemp(prefix='.gh-curl-', suffix='.cfg')
    os.chmod(cfg_path, 0o600)
    try:
        with os.fdopen(fd, 'w', encoding='utf-8') as fh:
            fh.write('header = "Authorization: Bearer %s"\n' % tok)
            fh.write('header = "Content-Type: application/vnd.android.package-archive"\n')
            fh.write('header = "Accept: application/vnd.github+json"\n')
        cmd = ['curl', '-s', '-X', 'POST', '-K', cfg_path,
               '--data-binary', '@' + apk,
               '%s?name=%s' % (upload_url, name)]
        rc, out = sh(cmd, timeout=1800)
    finally:
        try:
            os.unlink(cfg_path)
        except OSError:
            pass
    try:
        return json.loads(out)
    except Exception:
        return {'state': 'failed', 'raw': out[:200]}


def remote_put(local, remote):
    rc, out = sh(['python3', SSH_TOOL, 'put', local, remote], timeout=3600)
    return rc == 0, out.strip()[-200:]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--channel', default='beta', choices=['alpha', 'alpha1', 'alpha2',
                                                          'beta', 'beta1', 'beta2', 'stable'])
    ap.add_argument('--flavors', default=','.join(RELEASE_FLAVORS))
    ap.add_argument('--dry-run', action='store_true', help='Only build/validate and generate the local manifest')
    ap.add_argument('--skip-build', action='store_true')
    ap.add_argument('--skip-github', action='store_true')
    ap.add_argument('--skip-server', action='store_true')
    ap.add_argument('--notes', default='')
    ap.add_argument('--notes-file', default='', help='Release notes Markdown file')
    args = ap.parse_args()

    if args.notes_file:
        args.notes = open(args.notes_file, encoding='utf-8').read()
    flavors = [f.strip() for f in args.flavors.split(',') if f.strip()]
    unknown = [f for f in flavors if f not in FLAVORS]
    if unknown:
        sys.exit('Unknown flavor: %s' % ', '.join(unknown))

    version_code = int(git('rev-list', '--count', 'refs/remotes/origin/main') or 0)
    latest_tag = git('describe', '--tags', '--abbrev=0').lstrip('v')
    if not version_code or not latest_tag:
        sys.exit('Unable to derive version from git (versionCode=%s tag=%s)' % (version_code, latest_tag))
    base_version = re.sub(r'-(alpha|beta|beta1|beta2|stable).*$', '', latest_tag)
    version_name = base_version if args.channel == 'stable' else '%s-%s.%d' % (
        base_version, args.channel, version_code)
    tag = 'v' + version_name
    print('Release version: %s (versionCode=%d, tag=%s)' % (version_name, version_code, tag))

    os.makedirs(STAGE, exist_ok=True)
    results = {}
    for f in flavors:
        if not args.skip_build:
            build(f, args.channel)
        apk = apk_path(f)
        if not os.path.isfile(apk):
            sys.exit('Missing artifact: %s' % apk)
        vc, vn = aapt_badging(apk)
        want_vn = version_name if f == 'all' else version_name + '-' + f
        if vc != version_code or vn != want_vn:
            sys.exit('%s version mismatch: got %s/%s, want %d/%s' % (f, vc, vn, version_code, want_vn))
        sig = verify_signature(apk)
        name = ('RootMyS24-v%s-build%d.apk' % (version_name, version_code)
                if f == 'all' else
                'RootMyS24-v%s-build%d-%s.apk' % (version_name, version_code, f))
        staged = os.path.join(STAGE, name)
        shutil.copy2(apk, staged)
        results[f] = {'file': name, 'sha256': sha256_of(staged),
                      'size': os.path.getsize(staged), 'cert': sig}
        print('  %-5s %6.1f MB  %s  cert=%s' % (
            f, results[f]['size'] / 1048576, results[f]['sha256'][:16], sig[:16]))

    manifest = {
        'versionName': version_name,
        'versionCode': version_code,
        'releasedAt': time.strftime('%Y-%m-%d %H:%M:%S'),
        'notes': args.notes,
        'channels': {f: {'file': r['file'], 'sha256': r['sha256']}
                     for f, r in results.items()},
    }
    mpath = os.path.join(STAGE, 'latest.json')
    with open(mpath, 'w', encoding='utf-8') as fh:
        json.dump(manifest, fh, ensure_ascii=False, indent=2)
        fh.write('\n')
    print('\nManifest written: %s' % mpath)

    if args.dry_run:
        print('--dry-run: nothing was published')
        return 0

    url = None
    if not args.skip_github:
        rc, rel = gh_api('POST', 'https://api.github.com/repos/%s/releases' % REPO, {
            'tag_name': tag, 'target_commitish': 'main',
            'name': 'RootMyS24 %s' % version_name,
            'body': args.notes or 'Flavor release: %s' % ', '.join(flavors),
            'prerelease': args.channel != 'stable', 'draft': False,
        })
        print('GitHub release -> HTTP %d' % rc)
        if rc >= 300:
            sys.exit('Failed to create release: %s' % json.dumps(rel, ensure_ascii=False)[:300])
        up = rel['upload_url'].split('{')[0]
        url = rel.get('html_url')
        for f, r in results.items():
            a = upload_asset(up, os.path.join(STAGE, r['file']), r['file'])
            print('  upload %-28s %s' % (r['file'], a.get('state')))
            if a.get('state') != 'uploaded':
                sys.exit('Upload failed: %s' % json.dumps(a, ensure_ascii=False)[:300])
            manifest['channels'][f]['mirror'] = url
        # Rewrite the manifest after adding mirrors, or the server will receive the old file without them.
        with open(mpath, 'w', encoding='utf-8') as fh:
            json.dump(manifest, fh, ensure_ascii=False, indent=2)
            fh.write('\n')

    if not args.skip_server:
        for f, r in results.items():
            ok, msg = remote_put(os.path.join(STAGE, r['file']), REMOTE_DL + '/' + r['file'])
            print('  Server %-30s %s' % (r['file'], 'ok' if ok else 'FAIL ' + msg))
            if not ok:
                sys.exit('Server upload failed: %s' % r['file'])
        ok, msg = remote_put(mpath, REMOTE_DL + '/latest.json')
        print('  Server latest.json %s' % ('ok' if ok else 'FAIL ' + msg))
        if not ok:
            sys.exit('Manifest upload failed')

    print('\nRelease complete: %s' % (url or '(local/server only)'))
    return 0


if __name__ == '__main__':
    sys.exit(main())
