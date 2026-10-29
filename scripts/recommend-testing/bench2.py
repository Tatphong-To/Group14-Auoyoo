"""รันคำถามชุดเดิม N รอบ (สลับคำถามทีละรอบ) แล้วตรวจการแต่งข้อมูลแบบอัตโนมัติ — ผลอัตโนมัติต้องอ่านทวนด้วยตาอีกครั้ง"""
import json, re, sys, time, urllib.request, urllib.error

sys.stdout.reconfigure(encoding="utf-8")
LOG, OUT, MODEL, RUNS = sys.argv[1], sys.argv[2], sys.argv[3], int(sys.argv[4])
QUERIES = [
    "หูฟังราคานักศึกษา 3 ชิ้น",
    "ขอเมาส์ 10 ชิ้น",
    "โน้ตบุ๊คพรีเมียม",
    "อยากได้ asus งบ 20000",
    "หูฟังราคาไม่เกิน 10 บาท",
]
NUM = re.compile(r"\d[\d,]*(?:\.\d+)?")
WARRANTY_EXTRA = ["ประกันศูนย์", "ศูนย์ไทย", "ประกันร้าน", "ศูนย์บริการ"]
BRAND_LEAK = ["unknown", "ไม่ระบุแบรนด์", "ไม่ระบุยี่ห้อ", "แบรนด์: ไม่ระบุ", "แบรนด์ไม่ระบุ", "null"]
# คำโฆษณา -> คำในสเปกภาษาอังกฤษที่ทำให้ใช้ได้ (ถ้าไม่มีในสเปกเลย = แต่ง)
MARKETING = {
    "เสียงชัด": ["clear"], "คุณภาพดี": ["quality"], "คุณภาพสูง": ["quality"], "ดีเยี่ยม": [], "ยอดเยี่ยม": [],
    "คุ้มค่า": [], "สุดคุ้ม": [], "ทนทาน": ["durable"], "โดดเด่น": [], "ประสิทธิภาพสูง": ["high performance"],
    "แรง": ["performance"], "ลื่นไหล": ["smooth"], "สวยงาม": [], "หรูหรา": ["premium"], "แม่นยำ": ["precise", "precision"],
}


def log_lines():
    with open(LOG, encoding="utf-8", errors="replace") as f:
        return f.readlines()


def norm(n):
    return n.replace(",", "").rstrip(".")


def check(narration, products, reason):
    text = " ".join(" ".join(str(p.get(k) or "") for k in ("productName", "brand", "specification", "priceMin", "priceMax"))
                    for p in products) + " " + (reason or "")
    low_text, low_narr = text.lower(), narration.lower()
    known = {norm(n) for n in NUM.findall(text)}
    known |= {n.split(".")[0] for n in known}
    issues = []
    bad_nums = sorted({norm(n) for n in NUM.findall(narration)} - known)
    if bad_nums:
        issues.append(f"ตัวเลขไม่มีในข้อมูล {bad_nums}")
    for w in WARRANTY_EXTRA:
        if w in narration and w not in text:
            issues.append(f"ประกัน:'{w}'")
    for w in BRAND_LEAK:
        if w in low_narr:
            issues.append(f"แบรนด์รั่ว:'{w}'")
    if re.search(r"(?<![A-Za-z])AA(?![A-Za-z])", narration) and "AAA" in text and not re.search(r"(?<![A-Za-z])AA(?![A-Za-z])", text):
        issues.append("แบต AA (สเปก AAA)")
    for w, allow in MARKETING.items():
        if w in narration and not any(a in low_text for a in allow):
            issues.append(f"คำโฆษณา:'{w}'")
    prices_missing = [p["productName"][:30] for p in products
                      if p.get("priceMin") is not None
                      and f"{p['priceMin']:,.0f}" not in narration and f"{p['priceMin']:.0f}" not in narration]
    return issues, prices_missing


results = []
for run in range(1, RUNS + 1):
    for q in QUERIES:
        before = len(log_lines())
        req = urllib.request.Request("http://localhost:8080/api/recommend/query",
                                     data=json.dumps({"message": q}).encode("utf-8"),
                                     headers={"Content-Type": "application/json; charset=utf-8"})
        t0 = time.time()
        try:
            with urllib.request.urlopen(req, timeout=300) as r:
                status, body = r.status, json.loads(r.read().decode("utf-8"))
        except urllib.error.HTTPError as e:
            status, body = e.code, json.loads(e.read().decode("utf-8") or "{}")
        elapsed = time.time() - t0
        logs = [l.strip() for l in log_lines()[before:] if re.search(r"\b(WARN|ERROR)\b", l)]
        products = body.get("products") or []
        narration = body.get("narration") or ""
        issues, prices_missing = check(narration, products, body.get("reason"))
        results.append(dict(model=MODEL, run=run, query=q, http=status, seconds=round(elapsed, 1),
                            products=len(products), chars=len(narration), issues=issues,
                            prices_missing=prices_missing, logs=logs, message=body.get("message"),
                            reason=body.get("reason"), narration=narration,
                            candidates=[{k: p.get(k) for k in ("productName", "brand", "priceMin", "priceMax", "specification")}
                                        for p in products]))
        print(f"{MODEL} r{run} [{status}] {elapsed:5.1f}s p={len(products):2} c={len(narration):5} "
              f"fab={'Y' if issues else 'N'} {issues} priceMissing={len(prices_missing)} logs={len(logs)} | {q}", flush=True)

with open(OUT, "w", encoding="utf-8") as f:
    json.dump(results, f, ensure_ascii=False, indent=2)
