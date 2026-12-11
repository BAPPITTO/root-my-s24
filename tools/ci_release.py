#!/usr/bin/env python3
"""RootMyS24 release helper — drives the GitHub Actions workflow (.github/workflows/release.yml)

Usage:
    python3 tools/ci_release.py            # Interactive menu
    python3 tools/ci_release.py --status   # Show only recent run status
    python3 tools/ci_release.py --build --channel beta --flavors s24 [--publish --tag v3.5.5]
    python3 tools/ci_release.py --tag v3.5.5            # Create and push a tag (automatically triggers an official release)
    python3 tools/ci_release.py --download [run_id]     # Download artifacts to dist/

Dependencies: Python standard library only; reads the token from ~/.config/dsh/github.token (never printed or logged).
"""
import argparse, json, os, subprocess, sys, time, urllib.request, urllib.error, zipfile, io

REPO = 'NanoTurtle1145/root-my-s24'
TOKEN_PATH = os.path.expanduser('~/.config/dsh/github.token')
WORKFLOW = 'release.yml'
FLAVORS = ['all', 's24', 'fold', 'exp', 's25', 's23', 's26', 'w', 'gamma']
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def token():
    try:
        return open(TOKEN_PATH, encoding='utf-8').read().strip()
    except OSError:
        sys.exit('Token file not found: %s (see docs/ci-release.md)' % TOKEN_PATH)


def api(method, url, data=None, raw=False):
    req = urllib.request.Request(
        url,
        data=json.dumps(data).encode() if data is not None else None,
        method=method,
        headers={
            'Authorization': 'Bearer ' + token(),
            'Accept': 'application/vnd.github+json',
            'User-Agent': 'rootmys24-ci-release',
            'Content-Type': 'application/json',
        },
    )
    try:
        with urllib.request.urlopen(req, timeout=120) as r:
            body = r.read()
            return body if raw else json.loads(body.decode() or '{}')
    except urllib.error.HTTPError as e:
        detail = e.read().decode('utf-8', 'replace')[:400]
        sys.exit('GitHub API %s %s -> %s: %s' % (method, url, e.code, detail))


def git(*args):
    r = subprocess.run(['git'] + list(args), cwd=ROOT, capture_output=True, text=True)
    return r.returncode, (r.stdout or '') + (r.stderr or '')


# ---------- Run status ----------

def latest_runs(limit=5):
    return api('GET', 'https://api.github.com/repos/%s/actions/workflows/%s/runs?per_page=%d'
               % (REPO, WORKFLOW, limit))['workflow_runs']


def run_steps(run_id):
    jobs = api('GET', 'https://api.github.com/repos/%s/actions/runs/%s/jobs' % (REPO, run_id))['jobs']
    out = []
    for job in jobs:
        for s in job.get('steps', []):
            out.append((s['number'], s['name'], s['status'], s['conclusion']))
    return out


def print_run(run, verbose=False):
    print('  run %s  %-10s %-10s %s' % (run['id'], run['status'], run['conclusion'], run['created_at']))
    print('    %s' % run['html_url'])
    if verbose:
        for num, name, st, con in run_steps(run['id']):
            print('     %2d. %-46s %-10s %s' % (num, name, st, con))


def wait_run(run_id, timeout=120 * 60):
    start = time.time()
    last = ''
    while True:
        run = api('GET', 'https://api.github.com/repos/%s/actions/runs/%s' % (REPO, run_id))
        cur = ''
        for num, name, st, con in run_steps(run_id):
            if st == 'in_progress':
                cur = name
                break
        if cur != last and cur:
            print('    [%4ds] %s' % (int(time.time() - start), cur))
            last = cur
        if run['status'] == 'completed':
            return run
        if time.time() - start > timeout:
            sys.exit('Timed out waiting (%ds); check the Actions page: %s' % (timeout, run['html_url']))
        time.sleep(15)


# ---------- Actions ----------

def dispatch_build(channel, flavors, publish, tag):
    body = {'ref': 'main', 'inputs': {
        'channel': channel, 'flavors': ','.join(flavors),
        'publish': 'true' if publish else 'false', 'tag': tag,
    }}
    api('POST', 'https://api.github.com/repos/%s/actions/workflows/%s/dispatches' % (REPO, WORKFLOW), body)
    time.sleep(5)
    return latest_runs(1)[0]


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None  # Let the caller handle it manually.


def get_artifact_zip(url):
    """Download an artifact ZIP.

    GitHub redirects with HTTP 302 to blob storage using a signed query string. That URL
    **must not include Authorization**, or Azure returns InvalidAuthenticationInfo. Intercept
    the redirect first, then fetch the signed URL anonymously.
    """
    req = urllib.request.Request(url, headers={
        'Authorization': 'Bearer ' + token(),
        'Accept': 'application/vnd.github+json',
        'User-Agent': 'rootmys24-ci-release',
    })
    opener = urllib.request.build_opener(_NoRedirect)
    try:
        with opener.open(req, timeout=120) as r:
            return r.read()
    except urllib.error.HTTPError as e:
        if e.code not in (301, 302, 303, 307, 308):
            sys.exit('Artifact download failed: %s %s' % (e.code, e.read().decode('utf-8', 'replace')[:300]))
        loc = e.headers.get('Location')
        if not loc:
            sys.exit('Artifact download failed: 302 response has no Location header')
        with urllib.request.urlopen(loc, timeout=300) as r2:
            return r2.read()


def download_artifacts(run_id, dest=None):
    dest = dest or os.path.join(ROOT, 'dist')
    os.makedirs(dest, exist_ok=True)
    arts = api('GET', 'https://api.github.com/repos/%s/actions/runs/%s/artifacts' % (REPO, run_id))['artifacts']
    if not arts:
        print('  This run has no artifacts')
        return
    for a in arts:
        print('  Downloading %s (%.1f MB)…' % (a['name'], a['size_in_bytes'] / 1048576))
        data = get_artifact_zip(a['archive_download_url'])
        z = zipfile.ZipFile(io.BytesIO(data))
        z.extractall(dest)
        print('    -> %s' % dest)
    # GitHub artifact ZIPs contain an extra directory level; extract the APKs from it.
    for root, _dirs, files in os.walk(dest):
        for f in files:
            if f.endswith('.apk') and root != dest:
                src = os.path.join(root, f)
                dst = os.path.join(dest, f)
                if src != dst and not os.path.exists(dst):
                    os.replace(src, dst)
    print('  Done: %s' % ', '.join(sorted(os.path.basename(p) for p in
                                     [os.path.join(dest, x) for x in os.listdir(dest)] if p.endswith('.apk'))))


def push_tag(tag):
    if not tag.startswith('v'):
        tag = 'v' + tag
    rc, out = git('tag', '--list', tag)
    if out.strip():
        sys.exit('Tag already exists: %s' % tag)
    rc, out = git('tag', tag)
    if rc != 0:
        sys.exit('Failed to create tag: %s' % out.strip())
    rc, out = git('push', 'origin', tag)
    if rc != 0:
        sys.exit('Failed to push tag: %s' % out.strip())
    print('  Pushed tag %s; waiting for Actions…' % tag)
    time.sleep(10)
    for r in latest_runs(3):
        if r.get('event') == 'push' and r.get('head_branch') == tag:
            return r
    return latest_runs(1)[0]


# ---------- Interactive menu ----------

def ask(prompt, default=''):
    v = input(prompt + (' [%s] ' % default if default else ' ')).strip()
    return v or default


def menu():
    while True:
        print('\n=== RootMyS24 Actions release ===')
        runs = latest_runs(3)
        for r in runs:
            print_run(r)
        print('''
  1) Build (no release; for validation)
  2) Build + create GitHub Release
  3) Create and push a tag (official release)
  4) Refresh status
  5) Download artifacts from the latest run
  0) Exit''')
        choice = ask('Select:')
        try:
            if choice == '0':
                return 0
            if choice == '4':
                continue
            if choice == '1' or choice == '2':
                channel = ask('Channel beta/stable/nightly:', 'beta')
                if channel not in ('beta', 'stable', 'nightly'):
                    print('  Invalid channel'); continue
                default_flavors = 'all,s24,fold,exp'
                flavors = [x.strip() for x in ask('Flavors (comma-separated):', default_flavors).split(',') if x.strip()]
                bad = [f for f in flavors if f not in FLAVORS]
                if bad:
                    print('  Unknown flavor: %s' % bad); continue
                publish = choice == '2'
                tag = ''
                if publish:
                    tag = ask('Release tag (for example v3.5.5):')
                    if not tag:
                        print('  A tag is required for a release'); continue
                print('  Triggering: channel=%s flavors=%s publish=%s tag=%s'
                      % (channel, flavors, publish, tag or '-'))
                run = dispatch_build(channel, flavors, publish, tag)
                print('  Run %s started' % run['id'])
                run = wait_run(run['id'])
                print_run(run, verbose=True)
                if run['conclusion'] != 'success':
                    print('  ✗ Build failed; logs: %s' % run['html_url'])
                    continue
                if publish:
                    print('  ✓ Release published: https://github.com/%s/releases/tag/%s' % (REPO, tag))
                if ask('Download artifacts? (y/N):', 'N').lower() == 'y':
                    download_artifacts(run['id'])
            elif choice == '3':
                tag = ask('New tag (for example v3.5.5):')
                if not tag:
                    continue
                if ask('Confirm pushing tag %s and triggering an official release? (y/N):' % tag, 'N').lower() != 'y':
                    continue
                run = push_tag(tag)
                run = wait_run(run['id'])
                print_run(run, verbose=True)
                if run['conclusion'] == 'success':
                    print('  ✓ Release: https://github.com/%s/releases/tag/%s' % (REPO, tag))
                else:
                    print('  ✗ Failed; logs: %s' % run['html_url'])
            elif choice == '5':
                run_id = runs[0]['id'] if runs else None
                if not run_id:
                    print('  No run available to download'); continue
                print('  Downloading artifacts from run %s…' % run_id)
                download_artifacts(run_id)
            else:
                print('  Unknown option')
        except KeyboardInterrupt:
            print('\n  Operation cancelled')
        except Exception as e:
            print('  Operation failed: %s' % e)


def main():
    ap = argparse.ArgumentParser(description='RootMyS24 GitHub Actions release helper')
    ap.add_argument('--status', action='store_true', help='Print recent run status')
    ap.add_argument('--build', action='store_true', help='Build directly')
    ap.add_argument('--channel', default='beta', choices=['beta', 'stable', 'nightly'])
    ap.add_argument('--flavors', default='all,s24,fold,exp')
    ap.add_argument('--publish', action='store_true')
    ap.add_argument('--tag', default='')
    ap.add_argument('--download', nargs='?', const='latest', default=None)
    args = ap.parse_args()

    if args.status:
        for r in latest_runs(5):
            print_run(r, verbose=True)
        return 0
    if args.download:
        rid = latest_runs(1)[0]['id'] if args.download == 'latest' else int(args.download)
        download_artifacts(rid)
        return 0
    if args.build:
        flavors = [x.strip() for x in args.flavors.split(',') if x.strip()]
        run = dispatch_build(args.channel, flavors, args.publish, args.tag)
        run = wait_run(run['id'])
        print_run(run, verbose=True)
        return 0 if run['conclusion'] == 'success' else 1
    return menu()


if __name__ == '__main__':
    sys.exit(main())
