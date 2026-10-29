"""ส่วนที่ 1: ตรวจ narration (ไม่มีแบรนด์) กับ Ollama จริง + regression สินค้าผิดหมวด — python verify_part1.py <out.jsonl>"""
import json, re, sys, time, urllib.request

sys.stdout.reconfigure(encoding="utf-8")
URL = "http://localhost:8080/api/recommend/query"
MISSING_BRAND = re.compile(r"ไม่(?:ได้)?(?:ระบุ|มี|ทราบ)(?:ข้อมูล)?(?:ชื่อ)?แบรนด์|แบรนด์\s*:?\s*(?:ไม่ระบุ|ไม่ทราบ|ไม่มี|-|Unknown)|Unknown", re.I)
FALLBACK = "จากข้อมูลที่มี พบสินค้าที่เกี่ยวข้องดังนี้"
NOT_MACHINE = re.compile(r"^(BACKPACK|BAGPACK|BAG|SLEEVE|SLIPCASE|COOLING PAD|RAM NOTEBOOK|PORTABLE STAND|DOCKING|ADEPTER|ADAPTER|CADDY)\b"
                         r"|RAM NOTEBOOK|HDD 2\.5|LED WALL|^PRINTER \(|REINFORCEMENT PLATE|VGA \(การ์ดแสดงผล\)", re.I)


def call(msg):
    req = urllib.request.Request(URL, data=json.dumps({"message": msg}).encode(), headers={"Content-Type": "application/json"})
    t0 = time.time()
    with urllib.request.urlopen(req, timeout=240) as r:
        return round(time.time() - t0, 1), json.loads(r.read())


out = open(sys.argv[1], "w", encoding="utf-8")
print("== 1) narration กับสินค้าไม่มีแบรนด์ (3 รอบต่อคำถาม)")
for q in ["เครื่องอ่านบัตร", "อยากได้อุปกรณ์เสริม งบ 20000", "accessories 11 items"]:
    for run in range(1, 4):
        secs, b = call(q)
        prods = b.get("products") or []
        nobrand = [p["productName"][:40] for p in prods if p.get("brand") in (None, "", "Unknown")]
        narr = b.get("narration") or ""
        hit = MISSING_BRAND.findall(narr)
        kind = "FALLBACK" if narr.startswith(FALLBACK) else ("LLM" if narr else "-")
        print(f"{q!r} run{run} {secs}s understood={b.get('understood')} n={len(prods)} noBrandProducts={len(nobrand)} "
              f"narration={kind} missingBrandText={hit or 'none'}")
        out.write(json.dumps(dict(part="narration", q=q, run=run, body=b), ensure_ascii=False) + "\n")

print("\n== 4) regression สินค้าผิดหมวด")
for q in ["โน้ตบุ๊คประหยัด", "จอพรีเมียม", "จอประหยัด", "โน้ตบุ๊ค 10 ชิ้น", "โน้ตบุ๊ค งบ 3000", "จอ 10 ชิ้น"]:
    secs, b = call(q)
    prods = b.get("products") or []
    bad = [p["productName"][:50] for p in prods if NOT_MACHINE.search(p["productName"])]
    print(f"{q!r} {secs}s reason={b.get('reason')!r} n={len(prods)} bad={bad or 'none'}")
    for p in prods:
        print(f"     {p['priceMin']:>9} {p['category']:12} {p['productName'][:70]}")
    out.write(json.dumps(dict(part="regression", q=q, body=b), ensure_ascii=False) + "\n")
