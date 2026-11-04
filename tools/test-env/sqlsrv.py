import sys, json, sqlite3
conn = sqlite3.connect(sys.argv[1], isolation_level=None)
conn.execute('PRAGMA foreign_keys=ON')
def out(o): sys.stdout.write(json.dumps(o)+'\n'); sys.stdout.flush()
for line in sys.stdin:
    try:
        r = json.loads(line); op = r['op']
        if op == 'begin': conn.execute('BEGIN'); out({'ok':True}); continue
        if op == 'commit': conn.execute('COMMIT'); out({'ok':True}); continue
        if op == 'rollback': conn.execute('ROLLBACK'); out({'ok':True}); continue
        cur = conn.execute(r['sql'], r.get('args', []))
        if op == 'query':
            out({'ok':True,'cols':[d[0] for d in cur.description] if cur.description else [],'rows':cur.fetchall()})
        else:
            out({'ok':True,'changes':cur.rowcount})
    except Exception as e:
        out({'ok':False,'error':str(e)})
