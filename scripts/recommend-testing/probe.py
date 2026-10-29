"""ยิง /api/recommend/query แล้วพิมพ์ผลสั้น ๆ: python probe.py <label> <message> [<message> ...]  (หรือ --concurrent N <message>)"""
import json, sys, time, threading, urllib.request, urllib.error

sys.stdout.reconfigure(encoding="utf-8")
URL = "http://localhost:8080/api/recommend/query"


def call(msg, raw=None):
    data = raw if raw is not None else json.dumps({"message": msg}, ensure_ascii=False).encode("utf-8")
    req = urllib.request.Request(URL, data=data, headers={"Content-Type": "application/json; charset=utf-8"})
    t0 = time.time()
    try:
        with urllib.request.urlopen(req, timeout=200) as r:
            status, body, hdr = r.status, json.loads(r.read().decode("utf-8")), dict(r.headers)
    except urllib.error.HTTPError as e:
        status, hdr = e.code, dict(e.headers)
        txt = e.read().decode("utf-8")
        body = json.loads(txt) if txt.startswith("{") else {"raw": txt[:200]}
    return status, round(time.time() - t0, 1), body, hdr


def summary(msg, status, secs, body, hdr):
    shown = msg if len(msg) <= 60 else msg[:40] + f"...({len(msg)} chars)"
    extra = ""
    if "Retry-After" in hdr:
        extra = f" Retry-After={hdr['Retry-After']}"
    prods = body.get("products")
    print(f"[{status}] {secs:5.1f}s understood={body.get('understood')} products={len(prods) if prods is not None else '-'}"
          f" reason={body.get('reason')!r} message={body.get('message')!r}{extra}"
          f" narration={(body.get('narration') or '')[:70]!r} | {shown!r}", flush=True)


if sys.argv[1] == "--concurrent":
    n, msg = int(sys.argv[2]), sys.argv[3]
    out = []
    ts = [threading.Thread(target=lambda: out.append(call(msg))) for _ in range(n)]
    [t.start() for t in ts]
    [t.join() for t in ts]
    for s, secs, b, h in sorted(out, key=lambda x: x[1]):
        summary(msg, s, secs, b, h)
elif sys.argv[1] == "--raw":
    s, secs, b, h = call(None, raw=sys.argv[2].encode("utf-8"))
    summary("RAW " + sys.argv[2][:40], s, secs, b, h)
else:
    for m in sys.argv[1:]:
        summary(m, *call(m))
