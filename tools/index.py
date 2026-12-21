"""Build a compact backup from public upstream data. No credentials in output."""
import base64, hashlib, json, os, re, time, urllib.request, urllib.error

def get(repo, suffix=''):
    req = urllib.request.Request('https://api.github.com/repos/'+repo+suffix,
        headers={'Authorization':'Bearer '+os.environ['GH_TOKEN']})
    with urllib.request.urlopen(req, timeout=12) as r:
        return json.load(r)

def compact(repo, rel):
    tag = rel['tag_name']
    assets = [{k:a.get(k) for k in ('name','browser_download_url','digest','size')}
              for a in rel['assets'] if a['name'].lower().endswith('.apk')
              and a['browser_download_url'].startswith('https://github.com/'+repo+'/releases/download/')]
    return dict(tag_name=tag, published_at=rel['published_at'], assets=assets)

def add_readme(repo,item):
    doc = get(repo,'/readme')
    if doc['encoding']=='base64' and doc.get('download_url'):
        item['doc'] = dict(url=doc['download_url'],path=doc['path'],
                    hash=hashlib.sha256(base64.b64decode(doc['content'])).hexdigest())

def build():
    items = {}
    for app in json.load(open('catalog/apps.json')):
        if app.get('delistedReason'): continue
        if app.get('downloadMode') == 'external':
            if app.get('packageName') == 'org.fdroid.fdroid':
                try:
                    with urllib.request.urlopen('https://gitlab.com/api/v4/projects/fdroid%2Ffdroidclient',timeout=12) as response:
                        stars=json.load(response)['star_count']
                    items['gitlab:fdroid/fdroidclient']={'meta':{'stargazers_count':int(stars)}}
                except Exception as e: print('GitLab metadata',type(e).__name__)
                continue
            repo = app.get('repository') or re.sub(r'^https://(?:github[.]com/|api[.]github[.]com/repos/)', '', app['homepage'])
            if not re.fullmatch(r'[a-zA-Z0-9_.-]+/[a-zA-Z0-9_.-]+',repo) or set(repo.split('/')) & {'.','..'}: continue
            try:
                meta=get(repo)
                if meta['full_name'].lower() != repo.lower():
                    print('Repository moved:',repo)
                    continue
                items[repo]={'meta':{k:meta.get(k) for k in ('default_branch','license','stargazers_count')}}
                add_readme(repo,items[repo])
            except Exception as e: print(repo,'metadata',type(e).__name__)
            continue
        repo = app.get('repository','')
        if app.get('delistedReason') or not re.fullmatch(r'[\w.-]+/[\w.-]+',repo) or repo in items:
            continue
        item = items[repo] = {}
        try:
            release = compact(repo,get(repo,'/releases/latest'))
            item['stable'] = [release]
            if repo == 'ppy/osu' or app.get('preferredApkRegex') or not release['assets']:
                for r in get(repo,'/releases?per_page=30'):
                    if r['draft']: continue
                    if r['prerelease']:
                        if repo == 'ppy/osu' and r['tag_name'].endswith('-tachyon'):
                            item.setdefault('preview',[compact(repo,r)])
                    elif r['tag_name'] != release['tag_name'] and len(item['stable']) < 8:
                        data = compact(repo,r)
                        if data['assets']: item['stable'].append(data)
        except Exception as e: print(repo,'release',type(e).__name__)
        try:
            meta = get(repo)
            item['meta'] = {k:meta.get(k) for k in ('default_branch','license','stargazers_count')}
            add_readme(repo,item)
        except Exception as e: print(repo,'metadata',type(e).__name__)
    assert items['U0Axuan/android-china-setup']['stable'][0]['assets']
    assert sum(bool(v.get('stable')) for v in items.values()) >= len(items)//2
    print('Indexed',len(items),'repositories')
    raw=json.dumps(dict(time=int(time.time()),items=items),separators=(',',':')).encode()
    assert len(raw)<1500000, len(raw)
    open('index.json','wb').write(raw)

if __name__ == '__main__': build()
