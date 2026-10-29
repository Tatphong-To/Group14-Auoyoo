import sys, zipfile, re, statistics
import xml.etree.ElementTree as ET

sys.stdout.reconfigure(encoding="utf-8")
PATH = r"D:\IT Project\Auoyoo-Project\scraper\data\cleaned\all_products_cleaned.xlsx"
NS = {"m": "http://schemas.openxmlformats.org/spreadsheetml/2006/main"}

z = zipfile.ZipFile(PATH)
shared = []
if "xl/sharedStrings.xml" in z.namelist():
    for si in ET.fromstring(z.read("xl/sharedStrings.xml")).findall("m:si", NS):
        shared.append("".join(t.text or "" for t in si.iter("{%s}t" % NS["m"])))

def col_idx(ref):
    letters = re.match(r"[A-Z]+", ref).group()
    n = 0
    for ch in letters:
        n = n * 26 + ord(ch) - 64
    return n - 1

sheet = ET.fromstring(z.read("xl/worksheets/sheet1.xml"))
rows = []
for r in sheet.find("m:sheetData", NS).findall("m:row", NS):
    vals = {}
    for c in r.findall("m:c", NS):
        v = c.find("m:v", NS)
        t = c.get("t")
        if t == "inlineStr":
            val = "".join(x.text or "" for x in c.iter("{%s}t" % NS["m"]))
        elif v is None:
            val = None
        elif t == "s":
            val = shared[int(v.text)]
        else:
            val = v.text
        vals[col_idx(c.get("r"))] = val
    rows.append(vals)

header = {v: k for k, v in rows[0].items()}
ci, pmin, pmax, url = header["Category"], header["Price_min"], header["Price_max"], header["URL"]

def num(x):
    try:
        return float(x)
    except (TypeError, ValueError):
        return None

# replicate setup_db: drop rows without URL, dedupe on URL (last wins, like upsert)
by_url = {}
for r in rows[1:]:
    u = (r.get(url) or "").strip()
    if u:
        by_url[u] = r

cats = {}
nulls = {}
ranged = {}
for r in by_url.values():
    c = r.get(ci)
    lo, hi = num(r.get(pmin)), num(r.get(pmax))
    if lo is None:
        nulls[c] = nulls.get(c, 0) + 1
        continue
    cats.setdefault(c, []).append(lo)
    if hi is not None and hi != lo:
        ranged[c] = ranged.get(c, 0) + 1

def pct(s, p):
    k = (len(s) - 1) * p
    f = int(k)
    return s[f] + (s[min(f + 1, len(s) - 1)] - s[f]) * (k - f)

print(f"total products (unique URL): {len(by_url)}")
print(f"{'category':32} {'n':>5} {'min':>8} {'p30':>8} {'median':>8} {'p70':>8} {'max':>9} {'null':>4} {'rng':>4}  <=500  <=1000")
for c, v in sorted(cats.items(), key=lambda kv: statistics.median(kv[1])):
    s = sorted(v)
    le500 = sum(x <= 500 for x in s) / len(s) * 100
    le1k = sum(x <= 1000 for x in s) / len(s) * 100
    print(f"{str(c)[:32]:32} {len(s):5} {s[0]:8.0f} {pct(s,.3):8.0f} {pct(s,.5):8.0f} {pct(s,.7):8.0f} {s[-1]:9.0f} "
          f"{nulls.get(c,0):4} {ranged.get(c,0):4}  {le500:4.0f}%  {le1k:4.0f}%")
