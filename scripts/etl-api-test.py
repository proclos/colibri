#!/usr/bin/env python3
"""Tests of the ETL REST API (/api/etl, resource/doc/api.md) against a running server. It brings its own project
(FIXTURE: a file, dimension loads into an OLAP database of its own, jobs), creates everything else it needs, all of it named
apitest-<date>..., and removes it at the end. Jobs, projects and components of others are only read.

The server and the login come from the environment or from the file colibriweb/.api (KEY=value lines; OLAP_API_FILE
names another file, empty: none):
  OLAP_API_BASE_URL    e.g. http://localhost:8000
  OLAP_API_USERNAME    a user with the roles etladmin and viewadmin
  OLAP_API_TOKEN       a bearer token of that user, or instead of it, for Keycloak's password grant:
  OLAP_API_TOKEN_URL, OLAP_API_CLIENT_ID, OLAP_API_CLIENT_SECRET, OLAP_API_PASSWORD (never printed)
  OLAP_API_GROUP       optional: the name of a group, for the check of a restored project's viewer groups
The sections that call the server from a job of its own (RemoteJob, SyncJob) need the password grant and are left out
with a token.

Section "adhoc" (T-A*) checks that an ad-hoc read's database session is read-only (PostgreSQL, the fixture's ColibriDrill
connection): a writing function call that the statement check passes is refused by the database.

Usage: python3 -I scripts/etl-api-test.py [status catalog ...]; the exit code is 1 when a check fails.
"""
import sys, os, gzip, json, re, time, urllib.request, urllib.parse, urllib.error

TAG = 'apitest-' + time.strftime('%Y%m%d')
PROJECT = TAG + '-sample*Work'  # with a character that is special in locators' patterns
DATABASE = 'ApiTest_' + time.strftime('%Y%m%d')


def _env():
    env = {}
    # OLAP_API_FILE names another file; empty: none (the application tests, whose server is not the file's)
    file = os.environ.get('OLAP_API_FILE', os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'colibriweb', '.api'))
    if file and os.path.exists(file):
        for line in open(file):
            line = line.strip()
            if line and not line.startswith('#') and '=' in line:
                k, v = line.split('=', 1)
                env[k] = v
    env.update({k: v for k, v in os.environ.items() if k.startswith('OLAP_API_')})
    if 'OLAP_API_BASE_URL' not in env:
        sys.exit('No server: set OLAP_API_BASE_URL (see the top of this script)')
    return env


ENV = _env()
BASE = ENV['OLAP_API_BASE_URL'].rstrip('/') + '/api/etl'
_token = None


def token():
    global _token
    if _token is None and ENV.get('OLAP_API_TOKEN'):
        _token = ENV['OLAP_API_TOKEN']
    if _token is None:
        data = urllib.parse.urlencode({'grant_type': 'password', 'client_id': ENV['OLAP_API_CLIENT_ID'], 'client_secret': ENV['OLAP_API_CLIENT_SECRET'],
                                       'username': ENV['OLAP_API_USERNAME'], 'password': ENV['OLAP_API_PASSWORD']}).encode()
        _token = json.load(urllib.request.urlopen(ENV['OLAP_API_TOKEN_URL'], data))['access_token']
    return _token


def call(method, path, body=None, raw=None, ctype=None, auth=True, accept='application/json', api='etl', extra=None):
    """(status, parsed json or bytes); api: etl, olap or pad; extra: more request headers"""
    headers = {'Accept': accept}
    headers.update(extra or {})
    data = None
    if auth:
        headers['Authorization'] = 'Bearer ' + token()
    if body is not None:
        data = json.dumps(body).encode()
        headers['Content-Type'] = 'application/json'
    if raw is not None:
        data = raw
        headers['Content-Type'] = ctype or 'application/octet-stream'
    base = BASE if api == 'etl' else BASE[:-len('etl')] + api
    req = urllib.request.Request(base + path, data=data, method=method, headers=headers)
    try:
        with urllib.request.urlopen(req, timeout=900) as r:
            content, status, ct = r.read(), r.status, r.headers.get('Content-Type', '')
    except urllib.error.HTTPError as e:
        content, status, ct = e.read(), e.code, e.headers.get('Content-Type', '')
    if 'json' in ct and content:
        return status, json.loads(content)
    return status, content


results = []


def check(name, ok, detail=''):
    results.append((name, bool(ok), detail))
    print(('PASS ' if ok else 'FAIL ') + name + ('' if ok else '  -> ' + str(detail)[:600]), flush=True)
    return ok


def q(s):
    return urllib.parse.quote(s, safe='')


# ---------------------------------------------------------------- the test project
PRODUCTS = 'ProductID,Product,Group\n' + ''.join('%d,Product %d,%s\n' % (i, i, 'AB'[i % 2]) for i in range(1, 9))


def _rows(name, *rows):
    """An extract of constant rows, the first one the header."""
    cells = lambda row: ''.join('<value>%s</value>' % v for v in row)
    return '<extract name="%s" type="ConstantTable"><data><header>%s</header>%s</data></extract>' % (
        name, cells(rows[0]), ''.join('<row>%s</row>' % cells(row) for row in rows[1:]))


def _tree(name, source):
    return ('<transform name="%s" type="TreePC"><sources><source nameref="%s" /></sources><target><parent><input nameref="parent" /></parent>'
            '<child><input nameref="child" /></child></target></transform>' % (name, source))


def _dimension(name, source):
    return '<load name="%s" type="Dimension"><connection nameref="biker" /><source nameref="%s" /><dimension name="%s" /></load>' % (name, source, name)


def _job(name, *steps):
    return '<job name="%s" type="Standard"><executions>%s</executions></job>' % (
        name, ''.join('<execution type="%s" nameref="%s" />' % step for step in steps))


FIXTURE = '<project name="%s" active="true" tags="apitest" contactPerson="API test" contactOnError="nobody@example.com">' % PROJECT + (
    '<connections>'
    + ''.join('<connection name="%s" type="File"><location>FileSystem</location><database>%s/products.csv</database><header>true</header>'
              '<delimiter>,</delimiter><quote>"</quote><encoding>UTF-8</encoding></connection>' % (c, TAG) for c in ('Products_file', 'TestFile'))
    + '<connection name="biker" type="Olap"><database>%s</database></connection><connection name="drill" type="ColibriDrill" /></connections><extracts>' % DATABASE
    + '<extract name="Products" type="File"><connection nameref="Products_file" /><comment /></extract>'
    + _rows('Dates', ('parent', 'child'), ('', 'Year'), ('Year', 'Jan'), ('Year', 'Feb'))
    + _rows('MeasureNames', ('parent', 'child'), ('', 'Orders'))
    + _rows('CustomerRegions', ('parent', 'child', 'ProductID'), ('', 'World', '1'), ('World', 'Europe', '2'))
    + _rows('Orders', ('Customer', 'Amount'), ('Europe', '3'), ('Europe', '4'))
    + _rows('OrdersOld', ('Customer', 'Amount'), ('Europe', '5'))
    + '</extracts><transforms>'
    + _tree('DateTree', 'Dates') + _tree('MeasureTree', 'MeasureNames') + _tree('CustomerTree', 'CustomerRegions')
    + '<transform name="OrdersData" type="TableView"><sources><source nameref="Orders" /></sources><sorter><input nameref="Amount" /></sorter></transform>'
    + '</transforms><loads>'
    + _dimension('Date', 'DateTree') + _dimension('Measures', 'MeasureTree') + _dimension('Customers', 'CustomerTree')
    + '<load name="Test" type="File"><connection nameref="TestFile" /><source nameref="CustomerRegions" /></load>'
    + '</loads><jobs>'
    + '<job name="Pause" type="Groovy"><jobscript>Thread.sleep(3000)</jobscript></job>'
    + _job('Initdata', ('load', 'Date'), ('load', 'Measures')) + _job('Masterdata', ('job', 'Pause'), ('load', 'Customers'))
    + _job('default', ('job', 'Initdata'), ('job', 'Masterdata')) + '</jobs></project>')


def create_fixture():
    s, p = call('PUT', '/files/%s/products.csv' % TAG, raw=PRODUCTS.encode())
    ok = check('T-0 the test file', s in (200, 201), (s, p))
    s, p = call('PUT', '/projects/%s/backup' % q(PROJECT), raw=gzip.compress(FIXTURE.encode()), ctype='application/gzip')
    ok = check('T-0 the test project', s in (200, 201), (s, p)) and ok
    if ok:
        s, p = call('POST', '/executions', {'locator': PROJECT + '.jobs.default', 'wait': True, 'timeout': 120})
        ok = check('T-0 its default job runs', s == 201 and p.get('finished') and p.get('errors') == 0, (s, p))
    return ok


def remove_fixture():
    s, p = call('DELETE', '/projects/' + q(PROJECT))
    expect('T-0 delete the test project', s, p, 204)
    s, p = call('DELETE', '/files/%s/products.csv' % TAG)
    expect('T-0 delete the test file', s, p, 204)
    s, p = call('DELETE', '/databases/' + q(DATABASE), api='olap')
    expect('T-0 delete the test database', s, p, 204)


# ---------------------------------------------------------------- status and catalog (T-S*)
def status():
    s, p = call('GET', '/status', auth=False)
    check('T-S1 status is public and shows the version only', s == 200 and p.get('status') == 'ok' and 'version' in p and 'user' not in p, (s, p))
    s, p = call('GET', '/status/details', auth=False)
    expect('T-S1 details without token -> 401', s, p, 401)
    s, p = call('GET', '/status/details')
    check('T-S1 details with the role', s == 200 and p.get('user') == ENV['OLAP_API_USERNAME'] and 'etladmin' in p.get('roles', []) and 'maxMemory' in p, (s, p))


def catalog():
    s, p = call('GET', '/scopes', auth=False)
    expect('T-S2 scopes need the role now', s, p, 401)
    s, p = call('GET', '/scopes')
    check('T-S2 scopes', s == 200 and p == ['connections', 'extracts', 'transforms', 'loads', 'jobs'], (s, p))
    s, p = call('GET', '/component-types?scope=extracts')
    check('T-S2 component types of extracts, with schema', s == 200 and len(p) > 3 and all(t['scope'] == 'extracts' and t.get('schema') for t in p), (s, p if s != 200 else len(p)))
    s, p = call('GET', '/component-types')
    check('T-S2 component types of all scopes', s == 200 and {t['scope'] for t in p} == {'connections', 'extracts', 'transforms', 'loads', 'jobs'}, (s, p if s != 200 else len(p)))
    name = p[0]['type'] if s == 200 else 'x'
    scope = p[0]['scope'] if s == 200 else 'x'
    s, p = call('GET', '/component-types?scope=%s&name=%s' % (scope, q(name)))
    check('T-S2 one component type by name', s == 200 and len(p) == 1 and p[0]['type'] == name, (s, p))
    s, p = call('GET', '/component-types?scope=extracts&name=NoSuchType')
    expect('T-S2 unknown component type -> 404', s, p, 404)
    s, p = call('GET', '/component-types?scope=bogus')
    expect('T-S2 unknown scope -> 400', s, p, 400)
    s, p = call('GET', '/tree-formats')
    check('T-S2 tree formats', s == 200 and len(p) > 1 and 'NONE' not in p, (s, p))
    s, p = call('GET', '/execution-statuses')
    check('T-S2 execution statuses with code and name', s == 200 and len(p) > 3 and all('code' in x and 'name' in x for x in p), (s, p))
    for old in ('/components/types?scope=extracts', '/executions/status-codes'):
        s, p = call('GET', old)
        check('T-S2 old path gone: ' + old, s in (404, 405), (s, p))


# ---------------------------------------------------------------- executions (T-E*)
def executions():
    P = PROJECT
    created = []
    s, p = call('POST', '/executions', {'project': P, 'scope': 'jobs', 'name': 'Initdata', 'start': False})
    ok = check('T-E1 create without start -> 201, not started', s == 201 and p.get('id') and not p.get('finished'), (s, p))
    if ok:
        eid = p['id']
        created.append(eid)
        s, p = call('POST', '/executions/%d/run' % eid)
        check('T-E1 run it', s == 200 and p['id'] == eid, (s, p))
        s, p = call('GET', '/executions/%d?wait=true&timeout=300' % eid)
        check('T-E1 wait for it (queued at first: the T-L19 bug fixed)', s == 200 and p.get('finished') and 'Completed' in p.get('status', ''), (s, p))
        s, p = call('POST', '/executions/%d/run' % eid)
        expect('T-E1 run an ended execution again -> 409', s, p, 409)
        s, p = call('GET', '/executions/%d/log?limit=5' % eid)
        check('T-E3 log as records, paged', s == 200 and p['total'] > 0 and 0 < len(p['items']) <= 5 and all('message' in e and 'level' in e for e in p['items']), (s, p))
        total = p.get('total', 0)
        s, p2 = call('GET', '/executions/%d/log?level=ERROR' % eid)
        check('T-E3 log level filter', s == 200 and p2['total'] <= total, (s, p2))
        if p.get('items'):
            s, p3 = call('GET', '/executions/%d/log?after=%d' % (eid, p['items'][0]['id']))
            check('T-E3 log after an id (tailing)', s == 200 and p3['total'] == total - 1, (s, p3.get('total'), total))
        s, t = call('GET', '/executions/%d/log?level=INFO' % eid, accept='text/plain')
        check('T-E3 log as text (RemoteHandler)', s == 200 and isinstance(t, bytes) and t.strip(), (s, t[:200]))
        s, p = call('GET', '/executions/%d/details' % eid)
        check('T-E4 details answer a list', s == 200 and isinstance(p, list), (s, p))
        check('T-E4b details: one entry per component run', s == 200 and len(p) >= 6, (s, p))
        s, p = call('GET', '/executions?project=%s&name=Initdata&limit=5' % q(P))
        check('T-E5 list by project and name, newest first', s == 200 and p['items'] and p['items'][0]['id'] == eid, (s, p))
        s, p = call('GET', '/executions?project=%s&status=%s&from=%s' % (q(P), q('Completed successfully'), '2020-01-01T00:00:00Z'))
        check('T-E5 list by status and from', s == 200 and any(e['id'] == eid for e in p['items']), (s, p if s != 200 else p['total']))
        s, p = call('GET', '/executions?status=bogus')
        expect('T-E5 unknown status -> 400', s, p, 400)
        s, p = call('GET', '/executions?offset=0&limit=2')
        check('T-E5 paging totals', s == 200 and len(p['items']) <= 2 and p['total'] >= len(p['items']), (s, p))
    s, p = call('POST', '/executions', {'locator': P + '.jobs.Initdata', 'wait': True, 'timeout': 300})
    check('T-E2 start and wait in one call', s == 201 and p.get('finished') and 'Completed' in p.get('status', ''), (s, p))
    if p.get('id'):
        created.append(p['id'])
    s, p = call('POST', '/executions', {'locator': P + '.jobs.Masterdata', 'wait': True, 'timeout': 1})
    check('T-E2 wait shorter than the run -> 202', s in (202, 201) and p.get('id'), (s, p))
    if p.get('id'):
        mid = p['id']
        created.append(mid)
        if s == 202:
            s, p = call('POST', '/executions/%d/stop' % mid)
            check('T-E6 stop a running execution', s == 200, (s, p))
            s, p = call('GET', '/executions/%d?wait=true&timeout=120' % mid)
            check('T-E6 it ends', p.get('finished'), (s, p))
    s, p = call('POST', '/executions/stop')
    check('T-E6 stop the caller\'s executions (nothing of ours running; others\' are left alone)', s == 200 and p == [], (s, p))
    for bad, want in (({'project': P, 'scope': 'jobs', 'name': 'NoSuchJob'}, 404), ({'project': 'NoSuchProject', 'scope': 'jobs', 'name': 'x'}, 404),
                      ({'project': P, 'scope': 'bogus', 'name': 'x'}, 400), ({'locator': 'a.b'}, 400), ({}, 400)):
        s, p = call('POST', '/executions', bad)
        expect('T-E8 create refused %s -> %d' % (json.dumps(bad), want), s, p, want)
    s, p = call('GET', '/executions/999999999')
    expect('T-E8 unknown execution -> 404', s, p, 404)
    if created:
        s, p = call('DELETE', '/executions/%d' % created[0])
        expect('T-E7 delete one', s, p, 204)
        s, p = call('GET', '/executions/%d' % created[0])
        expect('T-E7 deleted -> 404', s, p, 404)
        if len(created) > 1:
            s, p = call('DELETE', '/executions?ids=' + ','.join(str(i) for i in created[1:]))
            expect('T-E7 delete the others', s, p, 204)
        s, p = call('GET', '/executions?project=%s&name=Initdata&limit=50' % q(P))
        check('T-E7 none of the test runs left', not any(e['id'] in created for e in p['items']), p)


def comp(project, scope, name):
    return '/projects/%s/%s/%s' % (q(project), scope, q(name))


# ---------------------------------------------------------------- projects (T-P*)
SCOPES = ('connections', 'extracts', 'transforms', 'loads', 'jobs')


def counts(project):
    """The project's component counts per scope, as the server tells them now (the sample project changes)."""
    return call('GET', '/projects/' + q(project))[1]['components']


def projects():
    P = PROJECT
    s, p = call('GET', '/projects?q=' + q(TAG))
    check('T-P1 list with q', s == 200 and P in [x['name'] for x in p['items']], (s, p))
    s, p2 = call('GET', '/projects?offset=1&limit=1')
    check('T-P1 paging', s == 200 and len(p2['items']) == 1 and p2['total'] >= 2, (s, p2))
    s, p = call('GET', '/projects/' + q(P))
    listed = {sc: call('GET', '/projects/%s/components?scope=%s&limit=1' % (q(P), sc))[1]['total'] for sc in SCOPES}
    check('T-P2 get with counts (as many as listed per scope)', s == 200 and p['components'] == listed, (s, p.get('components') if s == 200 else p, listed))
    s, p = call('GET', '/projects/NoSuchProject')
    expect('T-P2 unknown project -> 404', s, p, 404)
    name = TAG + '-project'
    s, p = call('POST', '/projects', {'name': name, 'description': 'API test', 'tags': 'apitest'})
    expect('T-P3 create', s, p, 201)
    s, p = call('POST', '/projects', {'name': name.upper()})
    expect('T-P4 create with an existing name (case) -> 409', s, p, 409)
    s, p = call('POST', '/projects', {'name': 'a.b'})
    expect('T-P4 create with "." -> 400', s, p, 400)
    s, p = call('PUT', '/projects/' + q(name), {'description': 'API test 2', 'contactOnError': 'nobody@example.com'})
    check('T-P3 id and editor', s == 200 and p['editor'] == '/ETL/project/edit.xhtml?id=%s' % p['id'], (s, p))
    check('T-P3 update', s == 200 and p['description'] == 'API test 2' and p['contactOnError'] == 'nobody@example.com' and p['tags'] == 'apitest', (s, p))
    s, p = call('POST', '/projects/%s/rename' % q(name), {'newName': name + '-renamed'})
    check('T-P3 rename', s == 200 and p['name'] == name + '-renamed', (s, p))
    s, p = call('DELETE', '/projects/' + q(name + '-renamed'))
    expect('T-P3 delete', s, p, 204)
    s, p = call('GET', '/projects/' + q(name + '-renamed'))
    expect('T-P3 deleted -> 404', s, p, 404)
    s, t = call('GET', '/projects/%s/documentation' % q(P), accept='text/html')
    check('T-P5 documentation is HTML naming the jobs', s == 200 and t.startswith(b'<!DOCTYPE html>') and b'Masterdata' in t
          and b'id="c-%s.jobs.' % re.sub(r'[^A-Za-z0-9_.-]', '_', P).encode() in t, (s, t[:200] if isinstance(t, bytes) else t))
    s, t = call('GET', '/projects/%s/documentation?format=pdf' % q(P), accept='application/pdf')
    check('T-P5 documentation as PDF', s == 200 and t[:5] == b'%PDF-', (s, t[:200] if isinstance(t, bytes) else t))
    s, p = call('GET', '/projects/%s/documentation?format=xml' % q(P), accept='text/html, application/json')
    expect('T-P5 documentation, unknown format -> 400', s, p, 400)
    # backup, restore into a copy, compare
    s, z = call('GET', '/projects/%s/backup' % q(P), accept='application/gzip')
    check('T-P6 backup', s == 200 and z[:2] == b'\x1f\x8b', (s, z[:50] if isinstance(z, bytes) else z))
    copy = TAG + '-restored'
    s, p = call('PUT', '/projects/%s/backup' % q(copy), raw=z, ctype='application/gzip')
    check('T-P6 restore into a new project -> 201, counts as the original', s == 201 and p['components'] == counts(P), (s, p.get('components') if s == 201 else p))
    s, p = call('PUT', '/projects/%s/backup' % q(copy), raw=z, ctype='application/gzip')
    expect('T-P6 restore again -> 200 (replaced)', s, p, 200)
    same = True
    for scope in ('connections', 'extracts', 'transforms', 'loads', 'jobs'):
        _, a = call('GET', '/projects/%s/components?scope=%s&limit=100' % (q(P), scope))
        _, b2 = call('GET', '/projects/%s/components?scope=%s&limit=100' % (q(copy), scope))
        if sorted(x['name'] for x in a['items']) != sorted(x['name'] for x in b2['items']):
            same = False
    _, x1 = call('GET', comp(P, 'jobs', 'default'), accept='application/xml')
    _, x2 = call('GET', comp(copy, 'jobs', 'default'), accept='application/xml')
    check('T-P6 the copy has the same components and XML', same and x1 == x2, (same, x1[:200], x2[:200]))
    _, src = call('GET', '/projects/' + q(P))
    _, dst = call('GET', '/projects/' + q(copy))
    check('T-P6 the copy keeps the contacts (in the project file since 2026-10-23, not the restoring user)',
          (src['contactPerson'], src['contactOnError']) == (dst['contactPerson'], dst['contactOnError']),
          ((src['contactPerson'], src['contactOnError']), (dst['contactPerson'], dst['contactOnError'])))
    s, p = call('POST', '/projects/%s/copy' % q(P), {'newName': TAG + '-copied'})
    check('T-CP1 copy a project, counts as the original', s == 201 and p['components'] == counts(P), (s, p.get('components') if s == 201 else p))
    s, p = call('POST', '/projects/%s/copy' % q(P), {'newName': TAG + '-copied'})
    expect('T-CP1 copy to an existing name -> 409', s, p, 409)
    for n in (copy, TAG + '-copied'):
        s, p = call('DELETE', '/projects/' + q(n))
        expect('T-P6 delete ' + n, s, p, 204)
    # validate a whole project
    s, p = call('POST', '/projects/%s/validate' % q(TAG + '-new'), raw=b'<project><extracts><extract name="x" type="File"><connection nameref="nope"/></extract></extracts></project>',
                ctype='application/xml')
    check('T-P7 validate a project XML with a broken component -> 409 naming it', s == 409 and 'x' in json.dumps(p), (s, p))
    # T-P9: a restore reports the access changes it makes (viewer groups follow the file)
    _, z = call('GET', '/projects/%s/backup' % q(P), accept='application/gzip')
    xml = gzip.decompress(z).decode()
    if '<access' not in xml:
        xml = xml.replace('</project>', '<access/></project>')
    i = xml.rindex('<access')
    end = xml.index('>', i)
    head = xml[i:end + 1]
    known = ENV.get('OLAP_API_GROUP')  # one of the installation's groups: then adding and removing it is checked, too
    groups = ('<group name="%s" />' % known if known else '') + '<group name="NoSuchGroup-apitest" />'
    if head.endswith('/>'):
        changed = xml[:i] + '<access>' + groups + '</access>' + xml[end + 1:]
    else:
        changed = xml[:end + 1] + groups + xml[end + 1:]
    name = TAG + '-access'
    s, p = call('PUT', '/projects/%s/backup' % q(name), raw=gzip.compress(changed.encode()), ctype='application/gzip')
    ch = p.get('accessChanges') or [] if isinstance(p, dict) else []
    check('T-P9 restore reports a group missing here', s == 201 and any('NoSuchGroup-apitest' in c for c in ch), (s, ch))
    if known:
        check('T-P9 ... and the group added', any(c.startswith('project %s: ' % name) and 'groups added: ' + known in c for c in ch), ch)
        s, p = call('PUT', '/projects/%s/backup' % q(name), raw=z, ctype='application/gzip')
        ch = p.get('accessChanges') or [] if isinstance(p, dict) else []
        check('T-P9 restoring the original reports the group removed', s == 200 and any('groups removed: ' + known in c for c in ch), (s, ch))
    s, p = call('DELETE', '/projects/' + q(name))
    expect('T-P9 delete ' + name, s, p, 204)


# ---------------------------------------------------------------- components (T-C*, T-H1, T-CP1)
def components():
    P = PROJECT
    s, p = call('GET', '/projects/%s/components?scope=loads' % q(P))
    check('T-C1 list loads', s == 200 and p['total'] == counts(P)['loads'] and all(x['scope'] == 'loads' and 'type' in x for x in p['items']), (s, p.get('total') if s == 200 else p))
    s, p = call('GET', '/projects/%s/components?q=orders' % q(P))
    check('T-C1 list with q', s == 200 and p['total'] >= 3, (s, p if s != 200 else p['total']))
    s, p = call('GET', comp(P, 'extracts', 'Products'))
    s2, x = call('GET', comp(P, 'extracts', 'Products'), accept='application/xml')
    check('T-C2 get as JSON and as XML: same XML', s == 200 and s2 == 200 and p.get('xml') == x.decode(), (s, s2))
    check('T-C2 id and editor address', isinstance(p.get('id'), int) and p.get('editor') == '/ETL/extract/edit.xhtml?id=%s' % p.get('id'), (p.get('id'), p.get('editor')))
    products = p.get('xml', '')
    e1 = TAG + '-extract'
    xml = products.replace('name="Products"', 'name="%s"' % e1)
    s, p = call('PUT', comp(P, 'extracts', e1), raw=xml.encode(), ctype='application/xml')
    check('T-C3 create an extract -> 201', s == 201 and p['name'] == e1 and p['type'] == 'File', (s, p))
    xml2 = xml.replace('<comment />', '<comment>changed</comment>') if '<comment />' in xml else xml.replace('</extract>', '<comment>changed</comment></extract>')
    s, p = call('PUT', comp(P, 'extracts', e1), {'xml': xml2})
    check('T-C4 replace it (XML in JSON) -> 200', s == 200 and 'changed' in p.get('xml', ''), (s, p))
    s, p = call('GET', comp(P, 'extracts', e1) + '/history')
    ok = check('T-H1 history has the first version', s == 200 and len(p) >= 1, (s, p))
    if ok:
        hid = p[0]['id']
        s, h = call('GET', comp(P, 'extracts', e1) + '/history/%d' % hid)
        check('T-H1 history entry with XML and diff', s == 200 and 'changed' not in h.get('xml', 'changed') and h.get('diff'), (s, h))
        s, p = call('POST', comp(P, 'extracts', e1) + '/history/%d/restore' % hid)
        check('T-H1 restore the first version', s == 200 and 'changed' not in p.get('xml', 'changed'), (s, p))
    s, p = call('PUT', comp(P, 'extracts', TAG + '-bad'), raw=b'<extract name="x"', ctype='application/xml')
    expect('T-C5 not XML -> 400', s, p, 400)
    s, p = call('PUT', comp(P, 'extracts', TAG + '-bad'), raw=xml.replace('Products_file', 'NoSuchConnection').encode(), ctype='application/xml')
    check('T-C5 reference to a missing connection -> 409', s == 409 and p.get('error'), (s, p))
    s, p = call('PUT', comp(P, 'transforms', e1), raw=b'<transform name="x" type="TableView"/>', ctype='application/xml')
    expect('T-C5 a transform with the name of an extract -> 409', s, p, 409)
    # a load that uses the extract, then rename with updateReferences
    _, lx = call('GET', comp(P, 'loads', 'Test'), accept='application/xml')
    l1 = TAG + '-load'
    lxml = lx.decode().replace('name="Test"', 'name="%s"' % l1).replace('nameref="CustomerRegions"', 'nameref="%s"' % e1)
    s, p = call('PUT', comp(P, 'loads', l1), raw=lxml.encode(), ctype='application/xml')
    expect('T-C6 a load that uses the extract', s, p, 201)
    e2 = e1 + '2'
    s, p = call('POST', comp(P, 'extracts', e1) + '/rename', {'newName': e2, 'updateReferences': True})
    check('T-C6 rename with updateReferences', s == 200 and p['component']['name'] == e2 and p['referencesUpdated'] == 1, (s, p))
    s, x = call('GET', comp(P, 'loads', l1), accept='application/xml')
    check('T-C6 the load refers to the new name', s == 200 and ('nameref="%s"' % e2).encode() in x, (s, x[:300]))
    s, p = call('POST', comp(P, 'extracts', e2) + '/rename', {'newName': 'Products'})
    expect('T-C7 rename to an existing name -> 409', s, p, 409)
    s, p = call('POST', comp(P, 'extracts', e2) + '/rename', {'newName': 'a.b'})
    expect('T-C7 rename to a name with "." -> 400', s, p, 400)
    s, p = call('POST', comp(P, 'extracts', e2) + '/validate')
    expect('T-C9 validate the stored XML', s, p, 200)
    s, p = call('POST', comp(P, 'extracts', e2) + '/validate', raw=xml.replace('Products_file', 'NoSuchConnection').encode(), ctype='application/xml')
    expect('T-C9 validate posted XML that is not valid -> 409', s, p, 409)
    s, p = call('POST', comp(P, 'extracts', e2) + '/copy', {'newName': e1 + '-copy'})
    check('T-CP1 copy a component', s == 201 and p['name'] == e1 + '-copy', (s, p))
    s, p = call('PATCH', comp(P, 'extracts', e2), {'description': 'API test', 'tags': 'apitest', 'active': False})
    check('T-C1 patch description, tags, active', s == 200 and p['description'] == 'API test' and p['active'] is False, (s, p))
    s, p = call('DELETE', comp(P, 'extracts', e2))
    check('T-C8 delete a referenced component -> 409 naming the load', s == 409 and l1 in json.dumps(p), (s, p))
    s, p = call('DELETE', comp(P, 'loads', l1))
    expect('T-C8 delete the load', s, p, 204)
    s, p = call('DELETE', comp(P, 'extracts', e2))
    expect('T-C8 delete the extract', s, p, 204)
    s, p = call('DELETE', comp(P, 'extracts', e1 + '-copy') + '?force=true')
    expect('T-C8 delete with force', s, p, 204)
    s, x = call('POST', '/projects/%s/components/migrate' % q(P), raw=xml.encode(), ctype='application/xml', accept='application/xml')
    check('T-C10 migrate (convert) an XML', s == 200 and b'<extract' in x, (s, x[:200]))
    for path, want in ((comp('NoSuchProject', 'extracts', 'x'), 404), (comp(P, 'bogus', 'x'), 400), (comp(P, 'extracts', 'NoSuchExtract'), 404)):
        s, p = call('GET', path)
        expect('T-C11 %s -> %d' % (path, want), s, p, want)
    s, p = call('GET', '/projects/%s/components?q=%s' % (q(P), TAG))
    check('T-C cleanup: no test component left', p['total'] == 0, p)


# ---------------------------------------------------------------- dependencies (T-D*)
def dependencies():
    P = PROJECT
    s, p = call('GET', comp(P, 'jobs', 'default') + '/dependencies?direct=true')
    _, job = call('GET', comp(P, 'jobs', 'default'))
    named = set()
    for e in re.findall(r'<execution\b[^>]*>', job.get('xml', '')):  # attributes in any order
        t, n = re.search(r'\btype="([^"]+)"', e), re.search(r'\bnameref="([^"]+)"', e)
        if t and n:
            named.add('%s.%ss.%s' % (P, t.group(1), n.group(1)))
    check('T-D1 direct dependencies of jobs.default: the steps its XML names', s == 200 and len(p) == 1 and set(p[0]['components']) == named, (s, p, sorted(named)))
    s, p = call('GET', comp(P, 'jobs', 'default') + '/dependencies')
    check('T-D1 all dependencies of jobs.default', s == 200 and len(p) > 4 and any('loads.Customers' in d['component'] for d in p), (s, p if s != 200 else len(p)))
    s, p = call('GET', comp(P, 'connections', 'biker') + '/dependents?direct=true')
    check('T-D1 direct dependents of connections.biker', s == 200 and len(p[0]['components']) > 0, (s, p))
    s, t = call('GET', comp(P, 'jobs', 'Masterdata') + '/graph', accept='image/svg+xml')
    check('T-D2 graph is SVG', s == 200 and b'<svg' in t, (s, t[:200] if isinstance(t, bytes) else t))


# ---------------------------------------------------------------- data (T-X*)
def data():
    P = PROJECT
    s, p = call('POST', comp(P, 'extracts', 'Products') + '/data', {'lines': 10})
    check('T-X1 data as csv', s == 200 and p['format'] == 'csv' and p['data'].count('\n') >= 5 and p['execution']['finished'], (s, p))
    s, p = call('POST', comp(P, 'extracts', 'Products') + '/data', {'lines': 10, 'format': 'json'})
    check('T-X1 data as json rows', s == 200 and p.get('header') and 'ProductID' in p['header'] and 1 <= len(p['rows']) <= 10, (s, p))
    header = p.get('header') or []
    first = (p.get('rows') or [[None]])[0]
    second = (p.get('rows') or [[None], [None]])[1]
    s, p = call('POST', comp(P, 'extracts', 'Products') + '/data', {'lines': 1, 'offset': 1, 'format': 'json'})
    check('T-X1 lines and offset (also for a file extract)', s == 200 and p.get('rows') == [second], (s, p.get('rows'), second))
    check('T-X5 count and truncated (one row of more)', p.get('count') == 1 and p.get('truncated') is True, p)
    s, all_rows = call('POST', comp(P, 'extracts', 'Products') + '/data', {'lines': 0, 'format': 'json'})
    n = len(all_rows.get('rows') or [])
    check('T-X5 all rows, streamed: count, not truncated, execution last', s == 200 and n > 2 and all_rows.get('count') == n
          and all_rows.get('truncated') is False and list(all_rows)[-1] == 'execution' and all_rows['execution']['finished'], (s, str(all_rows)[:300]))
    s, p = call('POST', comp(P, 'extracts', 'Products') + '/data', {'lines': n, 'format': 'json'})
    check('T-X5 exactly all rows inline: not truncated', s == 200 and p.get('count') == n and p.get('truncated') is False, (s, str(p)[:300]))
    s, p = call('POST', comp(P, 'extracts', 'Products') + '/data', {'lines': 1, 'offset': 1, 'format': 'csv'})
    check('T-X5 csv: lines and offset, count', s == 200 and p.get('count') == 1 and p.get('truncated') is True and p['data'].count('\n') == 2, (s, p))
    s, p = call('POST', comp(P, 'extracts', 'Products') + '/data', {'lines': 2, 'offset': 1, 'format': 'xml'})
    check('T-X5 xml (streamed): lines and offset, count', s == 200 and p.get('count') == 2 and p.get('truncated') is True
          and p['data'].lstrip().startswith('<') and p['execution']['finished'], (s, str(p)[:300]))
    s, p = call('POST', comp(P, 'extracts', 'Products') + '/data', {'lines': 100, 'format': 'json', 'filter': {'conditions': [{'column': 'ProductID', 'operator': 'equal', 'value': first[0]}]}})
    check('T-X2 with a filter: the one row', s == 200 and len(p.get('rows') or []) == 1, (s, p))
    s, p = call('POST', comp(P, 'extracts', 'Products') + '/data', {'count': True})
    check('T-X2 count only', s == 200 and (p.get('data') or '').strip() != '', (s, p))
    s, p = call('POST', comp(P, 'extracts', 'Products') + '/data', {'filter': {'conditions': [{'operator': 'like', 'value': 'x'}]}})
    expect('T-X2 filter without a column -> 400', s, p, 400)
    s, p = call('POST', comp(P, 'extracts', 'Products') + '/data', {'format': 'bogus'})
    expect('T-X2 unknown format -> 400', s, p, 400)
    s, p = call('POST', comp(P, 'transforms', 'OrdersData') + '/outputs')
    check('T-X3 outputs of transforms.OrdersData: columns with types', s == 200 and p.get('columns') and all('type' in c for c in p['columns']), (s, p))
    s, p = call('POST', comp(P, 'transforms', 'OrdersData') + '/metadata')
    check('T-X3 metadata of transforms.OrdersData', s == 200 and p.get('finished'), (s, p))
    for c in ('biker', 'TestFile'):
        s, p = call('POST', comp(P, 'connections', c) + '/test')
        check('T-X4 test connections.' + c + ' answers with its outcome', s == 200 and p.get('finished') and p.get('status'), (s, p))


# ---------------------------------------------------------------- schedules (T-J*)
def schedules():
    P = PROJECT
    s, p = call('GET', '/schedules')
    check('T-J1 list', s == 200 and isinstance(p, list), (s, p))
    s, p = call('POST', '/schedules', {'cron': '0 17 3 1 1 ?', 'label': TAG})
    ok = check('T-J1 create', s == 201 and p['cron'] == '0 17 3 1 1 ?', (s, p))
    s, p2 = call('POST', '/schedules', {'cron': 'every day'})
    expect('T-J1 invalid cron -> 400', s, p2, 400)
    if not ok:
        return
    sid = p['id']
    s, p2 = call('POST', '/schedules', {'cron': '0 17 3 1 1 ?'})
    expect('T-J1 duplicate cron -> 409', s, p2, 409)
    s, p2 = call('PUT', '/schedules/%d' % sid, {'cron': '0 18 3 1 1 ?', 'label': TAG, 'description': 'API test'})
    check('T-J1 update', s == 200 and p2['cron'] == '0 18 3 1 1 ?' and p2['description'] == 'API test', (s, p2))
    job = TAG + '-job'
    _, jx = call('GET', comp(P, 'jobs', 'Initdata'), accept='application/xml')
    s, p2 = call('PUT', comp(P, 'jobs', job), raw=jx.decode().replace('name="Initdata"', 'name="%s"' % job).encode(), ctype='application/xml')
    expect('T-J1 a test job', s, p2, 201)
    s, p2 = call('GET', comp(P, 'jobs', job) + '/schedule')
    check('T-J1 a new job is manual', s == 200 and p2.get('manual') is True and not p2.get('scheduled'), (s, p2))
    _, st = call('GET', '/status/details')
    cron = st.get('scheduledJobs') is not False  # a server with colibri.etl.cron.enabled=false stores but doesn't schedule
    s, p2 = call('PUT', comp(P, 'jobs', job) + '/schedule', {'scheduleId': sid, 'manual': False})
    check('T-C12/T-J1 assign the interval: scheduled at once (not while scheduled jobs are off: %s)' % ('on' if cron else 'off'),
          s == 200 and p2['scheduleId'] == sid and p2['scheduled'] is cron, (s, p2))
    s, p2 = call('GET', '/schedules/%d' % sid)
    check('T-J1 the interval lists the job', s == 200 and P + '.jobs.' + job in p2['jobs'], (s, p2))
    # T-P8: a job's schedule travels in the project file, taken by a job new to the target only
    a, b = TAG + '-schedA', TAG + '-schedB'
    _, z = call('GET', '/projects/%s/backup' % q(P), accept='application/gzip')
    call('PUT', '/projects/%s/backup' % q(a), raw=z, ctype='application/gzip')
    s, p2 = call('PUT', comp(a, 'jobs', 'Initdata') + '/schedule', {'scheduleId': sid, 'manual': False})
    _, za = call('GET', '/projects/%s/backup' % q(a), accept='application/gzip')
    s, p2 = call('PUT', '/projects/%s/backup' % q(b), raw=za, ctype='application/gzip')
    expect('T-P8 restore into a new project', s, p2, 201)
    check('T-P8 the restore lists the job awaiting clearance', 'Initdata' in json.dumps(p2.get('pendingClearances') if isinstance(p2, dict) else None), (s, p2))
    s, p2 = call('GET', comp(b, 'jobs', 'Initdata') + '/schedule')
    # guarded (the default since 9bec751b4): the interval comes along, the job stays manual until cleared
    check('T-P8 a new job takes the interval from the file, manual and pending clearance', s == 200 and p2.get('scheduleId') == sid
          and p2.get('manual') is True and p2.get('pendingClearance') is True, (s, p2))
    s, p2 = call('GET', comp(b, 'jobs', 'Masterdata') + '/schedule')
    check('T-P8 a job without one stays manual', s == 200 and p2.get('manual') is True and p2.get('scheduleId') is None, (s, p2))
    call('PUT', comp(b, 'jobs', 'Initdata') + '/schedule', {'manual': True})
    s, p2 = call('PUT', '/projects/%s/backup' % q(b), raw=za, ctype='application/gzip')
    expect('T-P8 restore over the existing project', s, p2, 200)
    s, p2 = call('GET', comp(b, 'jobs', 'Initdata') + '/schedule')
    check('T-P8 an existing job keeps its own schedule', s == 200 and p2.get('manual') is True, (s, p2))
    s, p2 = call('PUT', '/projects/%s/backup?schedules=file' % q(b), raw=za, ctype='application/gzip')
    expect('T-P8 restore with schedules=file', s, p2, 200)
    s, p2 = call('GET', comp(b, 'jobs', 'Initdata') + '/schedule')
    check('T-P8 schedules=file: the job runs by the file\'s schedule', s == 200 and p2.get('scheduleId') == sid and p2.get('manual') is False
          and p2.get('scheduled') is cron and not p2.get('pendingClearance'), (s, p2))
    for n in (a, b):
        s, p2 = call('DELETE', '/projects/' + q(n))
        expect('T-P8 delete ' + n, s, p2, 204)
    s, p2 = call('DELETE', '/schedules/%d' % sid)
    check('T-J2 delete an interval in use -> 409 naming the job', s == 409 and job in json.dumps(p2), (s, p2))
    s, p2 = call('PUT', comp(P, 'jobs', job) + '/schedule', {'manual': True})
    check('T-J1 manual again: no longer scheduled', s == 200 and p2['manual'] is True and p2['scheduled'] is False, (s, p2))
    _, existing = call('GET', '/schedules')
    taken = {x.get('cron') for x in existing} if isinstance(existing, list) else set()
    missing = next(c for c in ('0 0 0 1 1 ? %d' % y for y in range(2099, 2199)) if c not in taken)
    s, p2 = call('PUT', comp(P, 'jobs', job) + '/schedule', {'cron': missing, 'label': TAG, 'manual': True})
    created = p2.get('scheduleId') if s == 200 and isinstance(p2, dict) else None
    check('T-J1 a cron without an interval creates one (since 9bec751b4)', s == 200 and p2.get('cron') == missing and created not in (None, sid), (s, p2))
    s, p2 = call('DELETE', comp(P, 'jobs', job))
    expect('T-J1 delete the test job', s, p2, 204)
    if created:
        s, p2 = call('DELETE', '/schedules/%d' % created)
        expect('T-J1 delete the created interval', s, p2, 204)
    s, p2 = call('DELETE', '/schedules/%d' % sid)
    expect('T-J1 delete the interval', s, p2, 204)


# ---------------------------------------------------------------- project variables (T-PV*)
def projectvars():
    name = TAG + '-vars'
    s, p = call('POST', '/projects/%s/copy' % q(PROJECT), {'newName': name})
    if not expect('T-PV1 a copy of the test project', s, p, 201):
        return
    base = '/projects/%s/variables' % q(name)
    s, p = call('GET', base)
    check('T-PV1 list', s == 200 and isinstance(p, list), (s, p))
    before = len(p) if s == 200 else 0
    s, p = call('PUT', base + '/apitest-var', {'value': 'a.${SystemId}.b', 'comment': 'API test'})
    check('T-PV1 create -> 201', s == 201 and p.get('value') == 'a.${SystemId}.b' and p.get('comment') == 'API test', (s, p))
    s, p = call('PUT', base + '/apitest-var', {'value': 'changed'})
    check('T-PV1 update keeps the comment -> 200', s == 200 and p.get('value') == 'changed' and p.get('comment') == 'API test', (s, p))
    s, p = call('GET', base + '/apitest-var')
    check('T-PV1 get', s == 200 and p.get('value') == 'changed', (s, p))
    s, p = call('GET', base)
    check('T-PV1 appended at the end', s == 200 and len(p) == before + 1 and p[-1]['name'] == 'apitest-var', (s, p if s != 200 else [v['name'] for v in p]))
    s, p = call('PUT', base + '/_%23apitest-hidden', {'value': 'secret'})
    check('T-PV1 a hidden variable is listed without its value', s == 201 and p.get('hidden') is True and 'value' not in p, (s, p))
    s, p = call('PUT', base + '/apitest-var', {'name': 'other', 'value': 'x'})
    expect('T-PV1 a different name in the body -> 400', s, p, 400)
    s, z = call('GET', '/projects/%s/backup' % q(name), accept='application/gzip')
    xml = gzip.decompress(z).decode() if s == 200 else ''
    check('T-PV1 the project file has the variable', '<variable name="apitest-var">' in xml and '<default>changed</default>' in xml, (s, len(xml)))
    s, p = call('DELETE', base + '/apitest-var')
    expect('T-PV1 delete -> 204', s, p, 204)
    s, p = call('GET', base + '/apitest-var')
    expect('T-PV1 deleted -> 404', s, p, 404)
    s, p = call('DELETE', base + '/apitest-var')
    expect('T-PV1 delete a missing one -> 404', s, p, 404)
    s, p = call('GET', '/projects/NoSuchProject-apitest/variables')
    expect('T-PV1 unknown project -> 404', s, p, 404)
    s, p = call('DELETE', '/projects/' + q(name))
    expect('T-PV1 delete the copy', s, p, 204)


# ---------------------------------------------------------------- variables (T-V*)
def variables():
    name = TAG.replace('-', '_') + '_var'
    s, p = call('POST', '/variables', {'name': name, 'value': 'plain', 'label': 'API test'})
    ok = check('T-V1 create', s == 201 and p['value'] == 'plain', (s, p))
    if not ok:
        return
    vid = p['id']
    s, p = call('GET', '/variables')
    check('T-V1 listed', s == 200 and any(v['id'] == vid for v in p), (s, p if s != 200 else len(p)))
    s, p = call('POST', '/variables', {'name': name.upper()})
    expect('T-V1 duplicate name -> 409', s, p, 409)
    s, p = call('POST', '/variables', {'name': 'a b'})
    expect('T-V1 invalid name -> 400', s, p, 400)
    s, p = call('PUT', '/variables/%d' % vid, {'value': 'secret', 'encrypted': True})
    check('T-V1 encrypted: the value is not returned', s == 200 and p['encrypted'] is True and 'value' not in p, (s, p))
    s, p = call('PUT', '/variables/%d' % vid, {'encrypted': False})
    check('T-V1 encrypted=false without a value is refused', s == 400, (s, p))
    s, p = call('PUT', '/variables/%d' % vid, {'encrypted': False, 'value': 'plain'})
    check('T-V1 encrypted=false with a new value', s == 200 and p.get('value') == 'plain', (s, p))
    global_variables_in_executions(name, vid)
    s, p = call('DELETE', '/variables/%d' % vid)
    expect('T-V1 delete', s, p, 204)
    s, p = call('GET', '/variables/%d' % vid)
    expect('T-V1 deleted -> 404', s, p, 404)



def global_variables_in_executions(name, vid):
    """T-V2: an execution started by the API sees the global variables (_#name), as from the UI or the scheduler; a
    request variable of the same name overrides one. The script compares in single quotes, so it passes only if the
    server substituted the reference."""
    P, job = PROJECT, TAG + '-globalvar'
    call('PUT', '/variables/%d' % vid, {'value': 'global-' + TAG})
    script = "if ('${_#%s}' != '${_#apitest_expect}') { throw new RuntimeException('got ' + '${_#%s}') }" % (name, name)
    xml = '<job name="%s" type="Groovy"><comment /><jobscript><![CDATA[%s]]></jobscript></job>' % (job, script)
    s, p = call('PUT', comp(P, 'jobs', job), raw=xml.encode(), ctype='application/xml')
    if not check('T-V2 create the Groovy job', s in (200, 201), (s, p)):
        return
    ids = []
    try:
        for label, variables, ok in (('the global value', {'_#apitest_expect': 'global-' + TAG}, True),
                                     ('a request variable overrides it', {'_#' + name: 'request', '_#apitest_expect': 'request'}, True),
                                     ('a wrong value fails (the check works)', {'_#apitest_expect': 'other'}, False)):
            s, p = call('POST', '/executions', {'locator': '%s.jobs.%s' % (P, job), 'variables': variables, 'wait': True, 'timeout': 120})
            ids.append(p.get('id'))
            good = p.get('finished') and p.get('errors') == 0 and 'Completed' in p.get('status', '')
            check('T-V2 ' + label, good if ok else (p.get('finished') and not good), (s, p))
    finally:
        call('DELETE', '/executions?ids=' + ','.join(str(i) for i in ids if i))
        s, p = call('DELETE', comp(P, 'jobs', job))
        expect('T-V2 delete the Groovy job', s, p, 204)

# ---------------------------------------------------------------- files, datastores, backups
def misc():
    path = TAG + '/test file.csv'
    data = b'a;b\n1;2\n'
    s, p = call('PUT', '/files/' + urllib.parse.quote(path), raw=data, ctype='application/octet-stream')
    check('T-F1 upload -> 201', s == 201 and p['size'] == len(data), (s, p))
    s, p = call('PUT', '/files/' + urllib.parse.quote(path), raw=data, ctype='application/octet-stream')
    expect('T-F1 upload again -> 200', s, p, 200)
    s, p = call('GET', '/files')
    check('T-F1 listed', s == 200 and any(f['path'] == path for f in p), (s, p if s != 200 else len(p)))
    s, b = call('GET', '/files/' + urllib.parse.quote(path), accept='application/octet-stream')
    check('T-F1 download: the same bytes', s == 200 and b == data, (s, b))
    s, p = call('DELETE', '/files/' + urllib.parse.quote(path))
    expect('T-F1 delete', s, p, 204)
    s, p = call('GET', '/files/' + urllib.parse.quote(path), accept='application/octet-stream')
    expect('T-F1 deleted -> 404', s, p, 404)
    for bad in ('../outside.txt', TAG + '/../../outside.txt', '%2Fetc%2Fpasswd'):
        s, p = call('PUT', '/files/' + bad, raw=b'x', ctype='application/octet-stream')
        check('T-F2 path leaving the data directory refused: ' + bad, s in (400, 404), (s, p))
    s, p = call('GET', '/datastores')
    check('T-R1 list datastores', s == 200 and isinstance(p, list), (s, p))
    stores = [d for d in p if d.get('project') == PROJECT] if s == 200 else []
    if stores:
        s, t = call('POST', '/datastores/%d/drillthrough' % stores[0]['id'], {'lines': 5}, accept='text/csv')
        check('T-R1 drillthrough of a datastore of the test project', s in (200, 409), (s, t[:200] if isinstance(t, bytes) else t))
    s, z = call('GET', '/backups/users?user=' + q(ENV['OLAP_API_USERNAME']), accept='application/gzip')
    check('T-B1 user backup of the caller', s == 200 and isinstance(z, bytes) and z[:2] == b'\x1f\x8b', (s, z[:100] if isinstance(z, bytes) else z))


# ---------------------------------------------------------------- moved to OLAP (T-M1)
def moved():
    P = PROJECT
    s, p = call('GET', '/connections?project=%s&name=biker' % q(P), api='olap')
    ok = check('T-M1 OLAP connection by project and name (RemoteHandler)', s == 200 and len(p['items']) == 1 and p['items'][0]['name'] == 'biker', (s, p))
    if ok:
        cid = p['items'][0]['id']
        s, z = call('GET', '/connections/%d/backup' % cid, accept='application/zip', api='olap')
        check('T-M1 OLAP backup of connections.biker', s == 200 and isinstance(z, bytes) and len(z) > 100, (s, z[:200] if isinstance(z, bytes) else z))
        s, p = call('PUT', '/connections/%d/backup' % cid, raw=b'', ctype='application/zip', api='olap')
        expect('T-M1 OLAP restore without a backup -> 400', s, p, 400)
    s, p = call('GET', '/databases/NoSuchDatabase/backup', accept='application/zip', api='olap')
    check('T-M1 OLAP backup of an unknown database refused', s >= 400, (s, p))
    for old in ('/olap/backup?locator=x', '/portal/backup', '/users/backup', '/names', '/executions/list'):
        s, p = call('GET', old)
        check('T-M1 old path gone: ' + old, s in (404, 405), (s, p))


def remote():
    """T-R0: exactly the calls RemoteHandler (RemoteJob) makes on the remote side."""
    P = PROJECT
    s, p = call('POST', '/executions', {'locator': P + '.jobs.Initdata', 'variables': {'apitest': '1'}})
    if not check('T-R0 start as RemoteHandler does (locator, variables as a map)', s == 201 and p.get('id'), (s, p)):
        return
    eid = p['id']
    since = 0
    lines = []
    for _ in range(150):
        s, d = call('GET', '/executions/%d' % eid)
        s2, t = call('GET', '/executions/%d/log?level=INFO&since=%d' % (eid, since), accept='text/plain')
        since = int(time.time() * 1000)
        lines += [l for l in (t.decode() if isinstance(t, bytes) else '').splitlines() if l.strip()]
        if d.get('finished'):
            break
        time.sleep(2)
    check('T-R0 polled until finished, without errors', d.get('finished') and d.get('errors') == 0 and 'Completed' in d.get('status', ''), d)
    check('T-R0 log lines arrived as text', len(lines) > 0, lines[:3])
    call('DELETE', '/executions/%d' % eid)
    if ENV.get('OLAP_API_PASSWORD'):
        remote_jobs()
    else:
        print('SKIP T-R1 to T-R4: need the password grant', flush=True)


def _remote_xml(kind, name, body):
    """A RemoteJob/SyncJob calling this server with the API user. The password and the client
    secret are not in the XML (which the component history keeps) but hidden execution variables (_#…: not declared,
    not logged)."""
    realm = ENV['OLAP_API_TOKEN_URL'].split('/protocol/openid-connect/')[0]
    esc = lambda v: v.replace('&', '&amp;').replace('<', '&lt;')
    return ('<job name="%s" type="%s"><comment /><host>%s</host><user>%s</user>'
            '<password encrypted="false">${_#apitest_password}</password><clientId>%s</clientId>'
            '<clientSecret encrypted="false">${_#apitest_secret}</clientSecret><oidcRealm>%s</oidcRealm>%s</job>'
            % (name, kind, esc(ENV['OLAP_API_BASE_URL'].rstrip('/')), esc(ENV['OLAP_API_USERNAME']), esc(ENV['OLAP_API_CLIENT_ID']), esc(realm), body))


def _run_remote(project, name, password=None):
    variables = {'_#apitest_password': password if password is not None else ENV['OLAP_API_PASSWORD'],
                 '_#apitest_secret': ENV['OLAP_API_CLIENT_SECRET']}
    s, p = call('POST', '/executions', {'locator': '%s.jobs.%s' % (project, name), 'variables': variables, 'wait': True, 'timeout': 600})
    if isinstance(p, dict) and p.get('id'):
        _, t = call('GET', '/executions/%d/log' % p['id'], accept='text/plain')
        p['_log'] = t.decode() if isinstance(t, bytes) else ''
    return s, p


def _components(project):
    result = {}
    for scope in ('connections', 'extracts', 'transforms', 'loads', 'jobs'):
        _, a = call('GET', '/projects/%s/components?scope=%s&limit=100' % (q(project), scope))
        for x in a['items']:
            _, xml = call('GET', comp(project, scope, x['name']), accept='application/xml')
            result[scope + '/' + x['name']] = xml
    return result


def remote_jobs():
    """T-R1 to T-R3: a real RemoteJob and SyncJob from the server to itself. A SyncJob restores each project under
    its own name, so it only ever syncs a throwaway copy of the test project, never the test project itself."""
    P = PROJECT
    home, synced = TAG + '-remotejobs', TAG + '-synced'
    own = []  # executions to delete at the end
    s, p = call('POST', '/projects', {'name': home, 'description': 'API test: RemoteJob and SyncJob', 'tags': 'apitest'})
    if not expect('T-R1 project for the jobs', s, p, 201):
        return
    try:
        jobs = {'remote': ('RemoteJob', '<locator>%s.jobs.Initdata</locator>' % P),
                'push': ('SyncJob', '<sync direction="LocalToRemote"><projects><project>%s</project></projects></sync>' % synced),
                'pull': ('SyncJob', '<sync direction="RemoteToLocal"><projects><project>%s</project></projects></sync>' % synced),
                # the OLAP database of the test project's connection biker (Biker_ETL), onto itself: RemoteHandler finds the
                # connection on the remote side through the paged /api/olap/connections?project=&name=
                'olap': ('SyncJob', '<sync direction="LocalToRemote"><olapdata><database>%s.connections.biker</database></olapdata></sync>' % P)}
        for name, (kind, body) in jobs.items():
            s, p = call('PUT', comp(home, 'jobs', name), raw=_remote_xml(kind, name, body).encode(), ctype='application/xml')
            check('T-R1 create the %s job %s' % (kind, name), s in (200, 201), (s, p))
        # T-R1: RemoteJob runs Initdata over the API and brings its log back
        _, before = call('GET', '/executions?project=%s&name=Initdata&limit=1' % q(P))
        last = before['items'][0]['id'] if before.get('items') else 0
        s, p = _run_remote(home, 'remote')
        own.append(p.get('id'))
        check('T-R1 the RemoteJob completes without errors', s == 201 and p.get('finished') and p.get('errors') == 0 and 'Completed' in p.get('status', ''),
              (s, {k: v for k, v in p.items() if k != '_log'} if isinstance(p, dict) else p))
        _, after = call('GET', '/executions?project=%s&name=Initdata&limit=5' % q(P))
        runs = [e for e in after.get('items', []) if e['id'] > last]
        check('T-R1 the remote side ran Initdata once, successfully', len(runs) == 1 and 'Completed' in runs[0]['status'], runs)
        own += [e['id'] for e in runs]
        check('T-R1 the remote log arrived in the RemoteJob\'s log', 'Date' in p.get('_log', '') and 'Measures' in p.get('_log', ''), p.get('_log', '')[-500:])
        check('T-R1 no secret in the log', ENV['OLAP_API_PASSWORD'] not in p.get('_log', '') and ENV['OLAP_API_CLIENT_SECRET'] not in p.get('_log', ''), 'secret found')
        # T-R2: SyncJob in both directions on a throwaway copy of the test project
        s, z = call('GET', '/projects/%s/backup' % q(P), accept='application/gzip')
        s, p = call('PUT', '/projects/%s/backup' % q(synced), raw=z, ctype='application/gzip')
        if expect('T-R2 throwaway copy of the test project', s, p, 201):
            original = _components(synced)
            for name in ('push', 'pull'):
                s, p = _run_remote(home, name)
                own.append(p.get('id'))
                check('T-R2 the SyncJob %s (%s) completes without errors' % (name, jobs[name][1].split('"')[1]),
                      s == 201 and p.get('finished') and p.get('errors') == 0 and 'Completed' in p.get('status', ''),
                      (s, {k: v for k, v in p.items() if k != '_log'} if isinstance(p, dict) else p, p.get('_log', '')[-500:] if isinstance(p, dict) else ''))
                now = _components(synced)
                check('T-R2 after %s the project has the same components and XML' % name, now == original,
                      sorted(set(original) ^ set(now)) or [k for k in original if original[k] != now.get(k)])
        # T-R4: SyncJob of a connection's OLAP database (RemoteHandler's connection lookup and the connection backup)
        _, conns = call('GET', '/connections?project=%s&name=biker' % q(P), api='olap')
        database = conns['items'][0]['database'] if conns.get('items') else None
        _, db_before = call('GET', '/databases/' + q(database or 'x'), api='olap')
        s, p = _run_remote(home, 'olap')
        own.append(p.get('id'))
        check('T-R4 the SyncJob of connections.biker\'s OLAP database completes without errors',
              s == 201 and p.get('finished') and p.get('errors') == 0 and 'Completed' in p.get('status', ''),
              (s, {k: v for k, v in p.items() if k != '_log'} if isinstance(p, dict) else p, p.get('_log', '')[-800:] if isinstance(p, dict) else ''))
        _, db_after = call('GET', '/databases/' + q(database or 'x'), api='olap')
        same = lambda d: {k: v for k, v in (d.get('database') or {}).items() if k in ('name', 'dimensions', 'cubes', 'cells')}
        check('T-R4 the database is the same after the restore', database and same(db_before) == same(db_after) and same(db_after), (same(db_before), same(db_after)))
        # T-R3: a wrong password fails the job instead of passing silently
        for name in ('remote', 'push'):
            s, p = _run_remote(home, name, password='wrong-' + TAG)
            own.append(p.get('id'))
            check('T-R3 %s with a wrong password ends with an error' % name, p.get('finished') and (p.get('errors') or 0) > 0,
                  {k: v for k, v in p.items() if k != '_log'} if isinstance(p, dict) else p)
    finally:
        ids = [str(i) for i in own if i]
        # an execution created but never started goes with its project, too
        _, p = call('POST', '/executions', {'locator': home + '.jobs.remote', 'start': False})
        unstarted = str(p['id']) if isinstance(p, dict) and p.get('id') else None
        if ids:
            s, p = call('DELETE', '/executions?ids=' + ','.join(ids))
            check('T-R test executions removed', s == 204 and all(call('GET', '/executions/' + i)[0] == 404 for i in ids), (s, p))
        for n in (home, synced):
            call('DELETE', '/projects/' + q(n))
        if unstarted:
            s, p = call('GET', '/executions/' + unstarted)
            check('T-E7 an unstarted execution is deleted with its project', s == 404, (s, p))
        _, left = call('GET', '/projects?q=' + q(TAG))
        check('T-R test projects removed', not [x for x in left.get('items', []) if x['name'] in (home, synced)], left)


# ---------------------------------------------------------------- optimistic locking (T-V*, plan api-cleanup.md step 6)
def versions():
    P = PROJECT
    s, p = call('GET', comp(P, 'extracts', 'Products'))
    name = TAG + '-version'
    xml = p['xml'].replace('name="Products"', 'name="%s"' % name)
    s, c = call('PUT', comp(P, 'extracts', name), raw=xml.encode(), ctype='application/xml')
    if not check('T-V1 a component answers with its version', s == 201 and isinstance(c.get('version'), int), (s, c)):
        return
    v0 = c['version']
    try:
        changed = xml.replace('</extract>', '<comment>v1</comment></extract>') if '<comment' not in xml else xml.replace('<comment />', '<comment>v1</comment>')
        s, c = call('PUT', comp(P, 'extracts', name), {'xml': changed, 'version': v0})
        check('T-V2 PUT with the current version -> 200, version changes', s == 200 and c['version'] != v0, (s, c))
        v1 = c.get('version')
        s, p = call('PUT', comp(P, 'extracts', name), {'xml': xml, 'version': v0})
        check('T-V3 PUT with an old version -> 409', s == 409 and 'changed in the meantime' in p.get('error', ''), (s, p))
        s, p = call('PUT', comp(P, 'extracts', name), raw=xml.encode(), ctype='application/xml', extra={'If-Match': '"%d"' % v0})
        check('T-V4 PUT XML with an old If-Match -> 409', s == 409, (s, p))
        s, p = call('PUT', comp(P, 'extracts', name), raw=changed.encode(), ctype='application/xml', extra={'If-Match': 'W/"%d"' % v1})
        check('T-V5 PUT XML with the current If-Match (weak form) -> 200', s == 200, (s, p))
        s, p = call('PATCH', comp(P, 'extracts', name), {'description': 'x', 'version': v0})
        check('T-V6 PATCH with an old version -> 409', s == 409, (s, p))
        s, p = call('PATCH', comp(P, 'extracts', name), {'description': 'without version'})
        check('T-V7 without a version as before -> 200', s == 200 and p.get('description') == 'without version', (s, p))
        s, p = call('PATCH', comp(P, 'extracts', name), {'description': 'x'}, extra={'If-Match': 'abc'})
        check('T-V8 If-Match that is not a version -> 400', s == 400, (s, p))
        s, p = call('PATCH', comp(P, 'extracts', name), {'description': 'x', 'version': 1}, extra={'If-Match': '2'})
        check('T-V8 version and If-Match differ -> 400', s == 400, (s, p))
        s, p = call('PUT', comp(P, 'extracts', TAG + '-version-missing'), {'xml': xml.replace(name, TAG + '-version-missing'), 'version': 3})
        check('T-V9 PUT of a missing component with a version -> 409', s == 409, (s, p))
    finally:
        s, p = call('DELETE', comp(P, 'extracts', name))
        check('T-V10 test component deleted', s in (200, 204), (s, p))


# ---------------------------------------------------------------- ad-hoc reads, read-only sessions (T-A*)
def adhoc():
    """A statement that writes although the statement check passes it (a function call) is refused by the database,
    because the ad-hoc read's session is read-only. Writes nothing when it passes."""
    P, conn = PROJECT, 'drill'

    def read(query):
        return call('POST', '/projects/%s/adhoc/data' % q(P), {'connection': conn, 'query': query, 'format': 'json', 'lines': 10})

    def failed(p):
        e = p.get('execution') or {}
        return e.get('finished') and not p.get('rows') and 'read-only' in json.dumps(e)

    s, p = read('select 1 as one')
    check('T-A1 a plain select', s == 200 and p.get('rows') == [['1']], (s, p))
    s, p = read('select count(*) as n from pg_largeobject_metadata')
    before = p.get('rows')
    check('T-A2 count of large objects (read)', s == 200 and before, (s, p))
    s, p = read("insert into x values (1)")
    expect('T-A3 an insert is refused by the statement check -> 400', s, p, 400)
    s, p = read('select lo_create(0)')
    check('T-A4 a writing function passes the check, the read-only session refuses it', s == 200 and failed(p), (s, str(p)[:500]))
    s, p = read("with a as (select set_config('default_transaction_read_only', 'off', false) as x) select lo_create(0) from a")
    check('T-A5 switching the session default off in the same statement does not help', s == 200 and failed(p), (s, str(p)[:500]))
    s, p = read("select set_config('default_transaction_read_only', 'off', false)")
    s, p = read('select lo_create(0)')
    check('T-A6 nor in an earlier read: every read opens its session read-only', s == 200 and failed(p), (s, str(p)[:500]))
    s, p = read('select count(*) as n from pg_largeobject_metadata')
    check('T-A7 no large object was created', s == 200 and p.get('rows') == before, (s, p.get('rows'), before))


def expect(name, status, resp, want):
    return check(name, status == want, '%s %s' % (status, resp))


SECTIONS = {'status': status, 'catalog': catalog, 'executions': executions, 'remote': remote, 'projects': projects, 'projectvars': projectvars, 'components': components,
            'dependencies': dependencies, 'data': data, 'schedules': schedules, 'variables': variables, 'misc': misc,
            'moved': moved, 'versions': versions, 'adhoc': adhoc}
if __name__ == '__main__':
    wanted = sys.argv[1:] or list(SECTIONS)
    unknown = [n for n in wanted if n not in SECTIONS]
    if unknown:
        sys.exit('Unknown section: ' + ' '.join(unknown))
    try:
        if create_fixture():
            for name in wanted:
                print('== ' + name, flush=True)
                try:
                    SECTIONS[name]()
                except Exception as e:
                    check(name + ' aborted', False, repr(e))
    finally:
        remove_fixture()
    failed = [r for r in results if not r[1]]
    print('\n%d checks, %d failed' % (len(results), len(failed)))
    for r in failed:
        print('FAILED: ' + r[0])
    sys.exit(1 if failed else 0)
