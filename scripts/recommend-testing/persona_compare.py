"""เทียบผลแนะนำ ไม่มี persona vs โปรแกรมเมอร์ vs นักตัดต่อ — python persona_compare.py <out.jsonl>"""
import json, re, sys, time, urllib.request

sys.stdout.reconfigure(encoding="utf-8")
URL = "http://localhost:8080/api/recommend/query"
RAM = re.compile(r"(?i)RAM\s*:?\s*(\d{1,3})\s*GB|(\d{1,3})\s*GB\s*(?:\([^)]*\)\s*)?(?:(?:Soldered|C?SODIMM|LPCAMM2|On\s*board)\s*)*(?:LP)?DDR?\d|\|\s*(\d{1,3})\s*GB\s*\|")
GPU = re.compile(r"(?i)(RTX\s*(?:PRO\s*)?\d{3,4}\s*(?:Ti)?|GTX\s*\d{4}|RX\s*\d{4}\s*(?:XT|GRE)?)")


def call(msg):
    req = urllib.request.Request(URL, data=json.dumps({"message": msg}).encode(), headers={"Content-Type": "application/json"})
    t0 = time.time()
    with urllib.request.urlopen(req, timeout=240) as r:
        return round(time.time() - t0, 1), json.loads(r.read())


def short(p):
    text = f"{p.get('specification') or ''} | {p['productName']}"
    m = RAM.search(text)
    ram = next((g for g in m.groups() if g), "?") if m else "?"
    g = GPU.search(text)
    return f"{p['priceMin']:>9.0f}  RAM {ram:>3}GB  GPU {(g.group(1).upper().replace(' ', '') if g else 'onboard'):12} {p['productName'][:58]}"


out = open(sys.argv[1], "w", encoding="utf-8")
GROUPS = [
    ["โน้ตบุ๊ค", "โน้ตบุ๊คสำหรับโปรแกรมเมอร์", "โน้ตบุ๊คสำหรับนักตัดต่อวิดีโอ"],
    ["โน้ตบุ๊ค งบ 40000", "โน้ตบุ๊คสำหรับโปรแกรมเมอร์ งบ 40000", "โน้ตบุ๊คสำหรับนักตัดต่อวิดีโอ งบ 40000"],
    ["โน้ตบุ๊คประหยัด", "โน้ตบุ๊คประหยัดสำหรับโปรแกรมเมอร์", "โน้ตบุ๊คประหยัดสำหรับนักตัดต่อวิดีโอ"],
    ["คอมเซ็ต", "คอมเซ็ตสำหรับนักตัดต่อวิดีโอ"],
    ["หูฟังสำหรับโปรแกรมเมอร์"],
]
for group in GROUPS:
    for q in group:
        secs, b = call(q)
        print(f"\n### {q}  ({secs}s)\nreason : {b.get('reason')}\nmessage: {b.get('message')}")
        for p in b.get("products") or []:
            print("   ", short(p))
        out.write(json.dumps(dict(q=q, secs=secs, body=b), ensure_ascii=False) + "\n")
    print("\n" + "=" * 110)
