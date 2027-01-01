#!/usr/bin/env python3
"""Tests of the OLAP REST API (/api/olap, resource/doc/api.md) against a running server. Address and login as for
scripts/etl-api-test.py (its top lists the variables); the user needs the role viewadmin.

Without arguments it only reads: it takes its test objects from what the installation has (a connection with
dimensions, a view with a cube), so it runs on any installation. With --write it also builds a throwaway project
(ZZ-OLAP-API-Test-<time>) with a connection, a view and a read of it, and removes it again (the project through the
ETL API, which the caller then needs too).

Usage: python3 -I scripts/olap-api-test.py [--write]
"""
import sys, os, json, time, urllib.request, urllib.parse, urllib.error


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
ROOT = ENV['OLAP_API_BASE_URL'].rstrip('/')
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


def call(method, path, body=None, raw=None, ctype=None, auth=True, api='olap', extra=None):
    """(status, parsed json or bytes, content type); extra: more request headers"""
    headers = {'Accept': 'application/json'}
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
    req = urllib.request.Request(ROOT + '/api/' + api + path, data=data, method=method, headers=headers)
    opener = urllib.request.build_opener(NoRedirect())
    try:
        with opener.open(req, timeout=600) as r:
            content, status, ct = r.read(), r.status, r.headers.get('Content-Type', '')
    except urllib.error.HTTPError as e:
        content, status, ct = e.read(), e.code, e.headers.get('Content-Type', '')
    if 'json' in ct and content:
        return status, json.loads(content), ct
    return status, content, ct


class NoRedirect(urllib.request.HTTPRedirectHandler):
    """A redirect is an answer to check (the web login), not something to follow."""

    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


results = []


def check(name, ok, detail=''):
    results.append((name, bool(ok), detail))
    print(('PASS ' if ok else 'FAIL ') + name + ('' if ok else '  -> ' + str(detail)[:600]), flush=True)
    return ok


def is_error(p, status):
    return isinstance(p, dict) and p.get('status') == status and isinstance(p.get('error'), str)


def rounded(v):
    """Without the last digits of a sum, which depend on the order in which the engine adds."""
    if isinstance(v, float):
        return float('%.10g' % v)
    if isinstance(v, list):
        return [rounded(x) for x in v]
    return {k: rounded(x) for k, x in v.items()} if isinstance(v, dict) else v


def q(s):
    return urllib.parse.quote(s, safe='')


def items(path):
    """Every item of a paged list (pages of 1000)."""
    out, offset = [], 0
    sep = '&' if '?' in path else '?'
    while True:
        s, p, ct = call('GET', '%s%soffset=%d&limit=1000' % (path, sep, offset))
        if s != 200 or not isinstance(p, dict):
            raise RuntimeError('%s -> %s %s' % (path, s, str(p)[:200]))
        out += p['items']
        offset += len(p['items'])
        if not p['items'] or offset >= p['total']:
            return out


# ---------------------------------------------------------------- errors and status

def t_errors():
    s, p, ct = call('GET', '/status')
    check('E1 status answers with the user', s == 200 and p.get('status') == 'ok' and p.get('user'), (s, p))
    s, p, ct = call('GET', '/nope')
    check('E2 unknown path -> JSON 404 (not the web login)', s == 404 and is_error(p, 404), (s, p))
    s, p, ct = call('GET', '')
    check('E3 the base path itself -> JSON 404', s == 404 and is_error(p, 404), (s, p))
    s, p, ct = call('GET', '/views/abc')
    check('E4 path parameter of the wrong type -> JSON 404', s == 404 and is_error(p, 404), (s, p))
    s, p, ct = call('POST', '/data/cells', raw=b'{bad', ctype='application/json')
    check('E5 body that is not JSON -> 400 with line and column', s == 400 and is_error(p, 400) and 'line 1' in p['error'], (s, p))
    s, p, ct = call('POST', '/data/cells', body={'connectionId': 'x'})
    check('E6 field of the wrong type -> 400 naming the field', s == 400 and is_error(p, 400) and 'connectionId' in p['error'], (s, p))
    s, p, ct = call('GET', '/dimensions/999999999')
    check('E7 missing object -> 404 in the API format', s == 404 and is_error(p, 404), (s, p))
    s, p, ct = call('GET', '/status', auth=False)
    check('E8 without a token -> 401', s == 401, (s, p))


# ---------------------------------------------------------------- reads

CTX = {}


def t_lookups():
    s, p, ct = call('GET', '/connections')
    check('L1 connections list is a page', s == 200 and isinstance(p, dict) and p['items'] and p['limit'] == 100, (s, str(p)[:200]))
    conns, views = items('/connections'), items('/views')
    check('L2 views list', views, 'no views')
    for path in ['/projects', '/dashboards', '/dynamic-elements', '/cell-formats', '/databases', '/reads', '/transfer/catalog']:
        s, p, ct = call('GET', path)
        # copies of databases belong to the embedded engine: 501 without it
        check('L3 ' + path + ' answers', s == 200 or (s == 501 and path == '/transfer/catalog'), (s, str(p)[:200]))
    # a view with a cube on an active connection of an active project: the test objects of the data reads
    projects = items('/projects')
    CTX['projects'] = projects
    live = {pr['id'] for pr in projects if pr.get('active')}
    active = {c['id']: c for c in conns if c.get('active') and c.get('projectId') in live}
    for v in views:
        if v.get('cube') and v.get('connectionId') in active and v.get('active', True) and v.get('projectId') in live:
            s, p, ct = call('POST', '/data/cube-query', {'connectionId': v['connectionId'], 'cube': v['cube'], 'limit': 1})
            if s == 200:
                CTX['view'], CTX['connection'] = v, active[v['connectionId']]
                break
    check('L4 a view with a cube was found', 'view' in CTX, 'no view with a cube on an active connection')
    if 'connection' not in CTX:
        return
    dims = items('/dimensions?connectionId=%d' % CTX['connection']['id'])
    check('L5 dimensions of the connection', dims, 'none')
    CTX['dimensions'] = dims
    s, db, ct = call('GET', '/databases/' + q(CTX['connection']['database']))
    check('L6 the connection\'s database', s == 200 and db.get('database', {}).get('name') == CTX['connection']['database'], (s, str(db)[:200]))
    s, locks, ct = call('GET', '/databases/' + q(CTX['connection']['database']) + '/locks')
    check('L7 its locks (read)', s in (200, 501), (s, str(locks)[:200]))


def t_list_filters():
    """Filters project/name on the OLAP lists, paging."""
    view, conn, dims = CTX.get('view'), CTX.get('connection'), CTX.get('dimensions') or []
    if not view:
        return
    project = next((p for p in CTX['projects'] if p['id'] == view['projectId']), None)
    check('F1 the view\'s project is listed', project, view)
    if not project:
        return

    def ids(path):
        s, p, ct = call('GET', path)
        return [x['id'] for x in p['items']] if s == 200 else (s, p)
    check('F2 projects by name', ids('/projects?name=' + q(project['name'])) == [project['id']], project['name'])
    got = ids('/views?project=%s&name=%s' % (q(project['name']), q(view['name'])))
    check('F3 views by project name and name', isinstance(got, list) and view['id'] in got, got)
    got = ids('/connections?project=%s&name=%s' % (q(project['name']), q(conn['name'])))
    check('F4 connections by project name and name', got == [conn['id']], got)
    if dims:
        d = dims[0]
        got = ids('/dimensions?project=%s&connection=%s&name=%s' % (q(project['name']), q(conn['name']), q(d['name'])))
        check('F5 dimensions by project, connection and name', got == [d['id']], got)
    s, p, ct = call('GET', '/views?name=' + q('no such view \u0387'))
    check('F6 a name that matches nothing -> empty page', s == 200 and p['items'] == [] and p['total'] == 0, (s, p))
    all_views = items('/views')
    s, page, ct = call('GET', '/views?limit=2')
    check('F7 limit', s == 200 and page['total'] == len(all_views) and page['limit'] == 2
          and [x['id'] for x in page['items']] == [x['id'] for x in all_views[:2]], (s, str(page)[:200]))
    s, page, ct = call('GET', '/views?offset=1&limit=1')
    check('F8 offset -> the next item', s == 200 and page['offset'] == 1 and [x['id'] for x in page['items']] == [x['id'] for x in all_views[1:2]], (s, str(page)[:200]))
    s, page, ct = call('GET', '/dimensions')
    check('F9 without paging parameters -> the first 100', s == 200 and page['offset'] == 0 and page['limit'] == 100 and len(page['items']) <= 100, (s, str(page)[:200]))
    s, page, ct = call('GET', '/projects?limit=100000')
    check('F10 limit capped at 1000', s == 200 and page['limit'] == 1000, (s, str(page)[:200]))
    for path in ['/dashboards', '/dynamic-elements']:
        s, page, ct = call('GET', path + '?limit=1')
        check('F11 ' + path + ' is paged', s == 200 and isinstance(page, dict) and len(page['items']) <= 1 and 'total' in page, (s, str(page)[:200]))


def t_dimension_query():
    dims = CTX.get('dimensions') or []
    if not dims:
        return
    # the largest dimension of the connection, by element count of a count-only query
    counts = []
    for d in dims[:12]:
        s, p, ct = call('POST', '/dimensions/%d/query' % d['id'], {'countOnly': True})
        if s == 200:
            counts.append((p['count'], d))
    check('D1 count-only queries', counts, 'no dimension answered')
    if not counts:
        return
    total, dim = max(counts, key=lambda c: c[0])
    CTX['dimension'] = dim
    s, tree, ct = call('POST', '/dimensions/%d/query' % dim['id'], {})
    names = set()

    def walk(es):
        for e in es:
            names.add(e['name'])
            walk(e.get('children', []))
    if s == 200:
        walk(tree['roots'])
    check('D2 the full tree holds every element of %s (%d)' % (dim['name'], total), s == 200 and len(names) == total == tree['count'], (s, len(names), total))
    s, flat, ct = call('POST', '/dimensions/%d/query' % dim['id'], {'format': 'flat', 'limit': 5})
    check('D3 flat, paged', s == 200 and len(flat['elements']) == min(5, total) and flat['truncated'] == (total > 5), (s, str(flat)[:200]))
    root = tree['roots'][0]['name'] if s == 200 and tree['roots'] else None
    if root:
        f = '<condition type="accept" operator="equal" value="%s" mode="onlyNodes"/>' % root.replace('"', '&quot;')
        s, one, ct = call('POST', '/dimensions/%d/query' % dim['id'], {'format': 'flat', 'filter': f})
        check('D4 an extract filter selects one element', s == 200 and one['count'] == 1 and one['elements'][0]['name'] == root, (s, str(one)[:200]))
    s, p, ct = call('POST', '/dimensions/%d/query' % dim['id'], {'filter': '<condition type="accept" operator="script" value="x"/>'})
    check('D5 script conditions refused', s == 400 and is_error(p, 400), (s, p))
    s, p, ct = call('POST', '/dimensions/%d/query' % dim['id'], {'limit': 5})
    check('D6 paging a tree refused', s == 400 and is_error(p, 400), (s, p))
    s, p, ct = call('GET', '/dimensions/%d/elements?depth=2&limit=10' % dim['id'])
    check('D7 element browser', s == 200 and isinstance(p, list), (s, str(p)[:200]))


def t_data():
    view, conn = CTX.get('view'), CTX.get('connection')
    if not view:
        return
    s, p, ct = call('POST', '/data/views/%d' % view['id'], {'maxRows': 5})
    check('R1 a saved view runs (%s), count and truncated' % view['name'], s == 200 and 'rows' in p and p['count'] == len(p['rows']) <= 5
          and 'truncated' in p, (s, str(p)[:300]))
    if s == 200 and p['truncated']:
        # paging: the second page of 2 rows is rows 3 and 4 of one read of 4, outer members named on its first row too
        s4, p4, ct = call('POST', '/data/views/%d' % view['id'], {'maxRows': 4})
        s2, p2, ct = call('POST', '/data/views/%d' % view['id'], {'maxRows': 2, 'offset': 2})
        check('R10 view read paged with offset', s4 == 200 and s2 == 200 and p2['offset'] == 2 and rounded(p2['rows']) == rounded(p4['rows'][2:4]),
              (s4, s2, p2.get('offset'), str(p2.get('rows')), 'expected', str(p4.get('rows', [])[2:4])))
    s, p, ct = call('POST', '/data/views/%d' % view['id'], {'offset': -1})
    check('R11 view read: negative offset -> 400', s == 400 and is_error(p, 400), (s, p))
    s, cq, ct = call('POST', '/data/cube-query', {'connectionId': conn['id'], 'cube': view['cube'], 'limit': 3})
    check('R2 cube query with a limit', s == 200 and cq['count'] <= 3 and len(cq['cells']) == cq['count'] and 'truncated' in cq, (s, str(cq)[:300]))
    if s == 200 and cq['cells']:
        cell = cq['cells'][0]
        area = {d: [e] for d, e in zip(cq['dimensions'], cell['path'])}
        s, raw, ct = call('POST', '/data/cells', {'connectionId': conn['id'], 'cube': view['cube'], 'area': area})
        same = s == 200 and raw['cells'] and rounded(raw['cells'][0]['value']) == rounded(cell['value'])
        check('R3 the cube query\'s cell has the same value through /data/cells', same, (s, cell, str(raw)[:300]))
        check('R6 /data/cells answers as the cube query (count, truncated)', s == 200 and raw['count'] == len(raw['cells']) and raw['truncated'] is False
              and raw['dimensions'] == cq['dimensions'], (s, str(raw)[:300]))
        s, raw, ct = call('POST', '/data/cells', {'connectionId': conn['id'], 'cube': view['cube'], 'area': {'Nope': ['x']}})
        check('R7 /data/cells: unknown dimension -> 400', s == 400 and is_error(raw, 400), (s, raw))
    s, p, ct = call('POST', '/data/cube-query', {'connectionId': conn['id'], 'cube': view['cube'], 'filters': {'Nope': ''}})
    check('R4 cube query: unknown dimension -> 400', s == 400 and is_error(p, 400), (s, p))
    s, p, ct = call('POST', '/data/cube-query', {'connectionId': conn['id'], 'cube': view['cube'], 'query': '<load/>'})
    check('R5 cube query: not a cube extract\'s query -> 400', s == 400 and is_error(p, 400), (s, p))
    # a connection of a deactivated project: 409, not 502 (as the view read)
    inactive = {pr['id'] for pr in CTX['projects'] if not pr.get('active')}
    dead = next((c for c in items('/connections') if c.get('projectId') in inactive), None)
    if dead:
        s, p, ct = call('POST', '/data/cube-query', {'connectionId': dead['id'], 'cube': 'x'})
        check('R8 cube query on a deactivated project\'s connection -> 409', s == 409 and is_error(p, 409), (s, p))
        s, p, ct = call('POST', '/data/cells', {'connectionId': dead['id'], 'cube': 'x', 'area': {}})
        check('R9 cells on a deactivated project\'s connection -> 409', s == 409 and is_error(p, 409), (s, p))


# ---------------------------------------------------------------- writes (--write)

def t_write():
    view, conn = CTX.get('view'), CTX.get('connection')
    if not view:
        check('W0 test objects', False, 'no view to copy the cube from')
        return
    name = 'ZZ-OLAP-API-Test-%d' % int(time.time())
    s, proj, ct = call('POST', '/projects', {'name': name, 'description': 'created by scripts/olap-api-test.py, removed at its end'})
    if not check('W1 project created', s in (200, 201) and proj.get('id'), (s, proj)):
        return
    try:
        s, p, ct = call('PUT', '/projects/%d' % proj['id'], {'description': 'changed by the test'})
        check('W2 project updated', s == 200 and p.get('description') == 'changed by the test', (s, p))
        s, c, ct = call('POST', '/connections', {'projectId': proj['id'], 'name': 'TestConnection', 'database': conn['database']})
        if not check('W3 connection to the view\'s database', s in (200, 201) and c.get('id'), (s, c)):
            return
        s, v, ct = call('POST', '/views', {'projectId': proj['id'], 'connectionId': c['id'], 'name': 'TestView', 'cube': view['cube']})
        if not check('W4 view created (default layout)', s in (200, 201) and v.get('id'), (s, str(v)[:300])):
            return
        s, p, ct = call('POST', '/data/views/%d' % v['id'], {'maxRows': 5})
        check('W5 the new view runs', s == 200 and 'rows' in p, (s, str(p)[:300]))
        s, p, ct = call('POST', '/views', {'projectId': proj['id'], 'connectionId': c['id'], 'name': 'TestView', 'cube': view['cube']})
        check('W6 a second view of the same name -> 409', s == 409 and is_error(p, 409), (s, p))
        v0 = v.get('version')
        check('W9 a view answers with its version', isinstance(v0, int), v)
        s, p, ct = call('PUT', '/views/%d' % v['id'], {'description': 'v1', 'version': v0})
        check('W10 PUT with the current version -> 200, version changes', s == 200 and p.get('version') != v0, (s, p))
        s, p, ct = call('PUT', '/views/%d' % v['id'], {'description': 'stale', 'version': v0})
        check('W11 PUT with an old version -> 409, nothing changed', s == 409 and is_error(p, 409)
              and call('GET', '/views/%d' % v['id'])[1].get('description') == 'v1', (s, p))
        s, p, ct = call('PUT', '/views/%d' % v['id'], {'description': 'stale'}, extra={'If-Match': '"%d"' % v0})
        check('W12 PUT with an old If-Match -> 409', s == 409, (s, p))
        s, p, ct = call('PUT', '/views/%d' % v['id'], {'description': 'no version'})
        check('W13 PUT without a version as before -> 200', s == 200 and p.get('description') == 'no version', (s, p))
        s, p, ct = call('DELETE', '/views/%d' % v['id'])
        check('W7 view deleted', s in (200, 204), (s, p))
    finally:
        s, p, ct = call('DELETE', '/projects/' + q(name), api='etl')
        check('W8 throwaway project removed (ETL API)', s in (200, 204), (s, p))


if __name__ == '__main__':
    t_errors()
    t_lookups()
    t_list_filters()
    t_dimension_query()
    t_data()
    if '--write' in sys.argv[1:]:
        t_write()
    failed = [r for r in results if not r[1]]
    print('\n%d checks, %d failed' % (len(results), len(failed)))
    sys.exit(1 if failed else 0)
