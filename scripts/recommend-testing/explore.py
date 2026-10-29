"""Regression + exploratory run against the real backend. python explore.py <out.jsonl> <group> [<group> ...]
แต่ละเคส: (id, หมวดที่ตั้งใจ, ข้อความ, expect) — expect ตรวจอัตโนมัติจาก response จริง ส่วนที่ตรวจไม่ได้ต้องอ่านทวนเอง"""
import json, sys, time, threading, urllib.request, urllib.error

sys.stdout.reconfigure(encoding="utf-8")
URL = "http://localhost:8080/api/recommend/query"
OUT = sys.argv[1]
GROUPS = sys.argv[2:]

# P30 (budget max) / P70 (premium min) จริงจาก DB — หลัง migrations 005+006 (ไม่นับสินค้าที่ exclude)
P30 = {"Accessories": 369, "Computer Hardware": 2460, "Headphone": 890, "Keyboard": 750, "Monitor": 3900,
       "Mouse": 229, "Mouse Pad": 89, "Notebook": 31990, "Printer": 5730, "Speaker": 890,
       "Computer Set,Computer / PC": 34900}
P70 = {"Accessories": 1290, "Computer Hardware": 7156, "Headphone": 2990, "Keyboard": 2490, "Monitor": 9900,
       "Mouse": 658, "Mouse Pad": 452, "Notebook": 49290, "Printer": 15900, "Speaker": 3290,
       "Computer Set,Computer / PC": 55320}
CAT_SPLIT = {"Computer Set,Computer / PC": {"Computer Set", "Computer / PC"}}

# (english, thai, key) — ใช้สร้างเคส A1 กับทุกหมวดที่ไม่ใช่ หูฟัง/โน้ตบุ๊ค/เมาส์
A1_CATS = [("keyboard", "คีย์บอร์ด", "Keyboard"), ("monitor", "จอ", "Monitor"), ("printer", "ปริ้นเตอร์", "Printer"),
           ("speaker", "ลำโพง", "Speaker"), ("mouse pad", "แผ่นรองเมาส์", "Mouse Pad"),
           ("accessories", "อุปกรณ์เสริม", "Accessories"), ("hardware", "ฮาร์ดแวร์", "Computer Hardware"),
           ("computer set", "คอมเซ็ต", "Computer Set,Computer / PC")]


def A1():
    out = []
    for en, th, key in A1_CATS:
        out += [
            (f"A1-{key}-1", key, f"cheap {en} 3 pieces", dict(cat=key, tier="BUDGET", qty=3, max=P30[key])),
            (f"A1-{key}-2", key, f"อยากได้{th} งบ 20000", dict(cat=key, max=20000)),
            (f"A1-{key}-3", key, f"{th} cheap 3 ชิ้น", dict(cat=key, tier="BUDGET", qty=3, max=P30[key])),
            (f"A1-{key}-4", key, f"premium {en} 2 units under 5000", dict(cat=key, tier="NONE", qty=2, max=5000)),
        ]
    return out


CASES = {
    "A1": A1,
    "A2-7": lambda: [
        ("A2-1", "Monitor", "จอกับการ์ดจอ งบ 20000", dict(cat="Monitor", max=20000)),
        ("A2-2", "Monitor", "จอเกม งบ 10000", dict(cat="Monitor", max=10000)),
        ("A3-1", "Notebook", "cheap laptop under 20k", dict(cat="Notebook", tier="NONE", max=20000)),
        ("A3-2", "Notebook", "โน้ตบุ๊คประหยัด งบ 2 หมื่น", dict(cat="Notebook", tier="NONE", max=20000)),
        ("A3-3", "Printer", "printer ราคานักศึกษา", dict(cat="Printer", tier="BUDGET", max=P30["Printer"])),
        ("A3-4", "Speaker", "speaker งบไม่เกิน 5 พัน", dict(cat="Speaker", max=5000)),
        ("A4-1", "Monitor", "cheap but premium monitor", dict(cat="Monitor", tier="NONE")),
        ("A4-2", "-", "cheap but premium", dict(understood=False)),
        ("A5-1", "Keyboard", "คีย์บอร์ด 0 ชิ้น", dict(cat="Keyboard", qty=1)),
        ("A5-2", "Printer", "ปริ้นเตอร์ 11 ชิ้น", dict(cat="Printer", qty=10)),
        ("A5-3", "Speaker", "ลำโพง -3 ชิ้น", dict(cat="Speaker")),
        ("A5-4", "Monitor", "monitor 0 pieces", dict(cat="Monitor", qty=1)),
        ("A5-5", "Accessories", "accessories 11 items", dict(cat="Accessories", qty=10)),
        ("A5-6", "Keyboard", "คีย์บอร์ด งบ 0", dict(cat="Keyboard", zero=True)),
        ("A5-7", "Printer", "ปริ้นเตอร์ งบ -1000", dict(cat="Printer")),
        ("A7-1", "Computer Set,Computer / PC", "คอมเซ็ตประหยัด", dict(cat="Computer Set,Computer / PC", tier="BUDGET", max=P30["Computer Set,Computer / PC"])),
        ("A7-2", "Computer Set,Computer / PC", "คอมเซ็ตพรีเมียม", dict(cat="Computer Set,Computer / PC", tier="PREMIUM", min=P70["Computer Set,Computer / PC"])),
        ("A7-3", "Mouse Pad", "แผ่นรองเมาส์ประหยัด", dict(cat="Mouse Pad", tier="BUDGET", max=P30["Mouse Pad"])),
        ("A7-4", "Mouse Pad", "แผ่นรองเมาส์พรีเมียม", dict(cat="Mouse Pad", tier="PREMIUM", min=P70["Mouse Pad"])),
        ("A7-5", "Accessories", "อุปกรณ์เสริมพรีเมียม", dict(cat="Accessories", tier="PREMIUM", min=P70["Accessories"])),
        # สินค้าราคา NaN อยู่ใน Monitor / Computer Hardware — ดูว่าพรีเมียม (เรียงแพงก่อน, กรอง >= P70) เจอ NaN ไหม
        ("A7-6", "Monitor", "จอพรีเมียม", dict(cat="Monitor", tier="PREMIUM", min=P70["Monitor"])),
        ("A7-7", "Computer Hardware", "การ์ดจอพรีเมียม", dict(cat="Computer Hardware", tier="PREMIUM", min=P70["Computer Hardware"])),
        ("A7-8", "Computer Hardware", "premium hardware", dict(cat="Computer Hardware", tier="PREMIUM", min=P70["Computer Hardware"])),
        ("A7-9", "Monitor", "จอประหยัด", dict(cat="Monitor", tier="BUDGET", max=P30["Monitor"])),
    ],
    "A6": lambda: [
        ("A6-01", "-", "อยากได้ asus งบ 20000", dict(understood=True, brand="ASUS", max=20000)),
        ("A6-02", "Monitor", "จอ 24-27 นิ้ว", dict(cat="Monitor", noprice=True)),
        ("A6-03", "Computer Hardware", "คอม i5-12400 ฮาร์ดแวร์", dict(cat="Computer Hardware", noprice=True)),
        ("A6-04", "Computer Hardware", "การ์ดจอ rtx 3060-4060 ฮาร์ดแวร์", dict(cat="Computer Hardware", noprice=True)),
        ("A6-05", "Headphone", "headphone budget 1000", dict(cat="Headphone", max=1000)),
        ("A6-06", "Headphone", "headphones under 1000", dict(cat="Headphone", max=1000)),
        ("A6-07", "Notebook", "notebook under 20000 baht", dict(cat="Notebook", max=20000)),
        ("A6-08", "Mouse", "mouse 500 baht", dict(cat="Mouse", max=500)),
        ("A6-09", "Headphone", "หูฟัง under 1000", dict(cat="Headphone", max=1000)),
        ("A6-10", "Notebook", "โน้ตบุ๊ค nubwo", dict(cat="Notebook", zero=True)),
        ("A6-11", "Printer", "ปริ้นเตอร์ งบ 100", dict(cat="Printer", zero=True)),
        ("A6-12", "Headphone", "หูฟังงบ 0", dict(cat="Headphone", zero=True)),
        ("A6-13", "Headphone", "หูฟังราคานักศึกษา 3 ชิ้น", dict(cat="Headphone", tier="BUDGET", qty=3, max=P30["Headphone"])),
        ("A6-14", "Mouse", "ขอเมาส์ 10 ชิ้น", dict(cat="Mouse", qty=10)),
        ("A6-15", "Notebook", "โน้ตบุ๊คพรีเมียม", dict(cat="Notebook", tier="PREMIUM", min=P70["Notebook"])),
        ("A6-16", "Headphone", "หูฟังราคาไม่เกิน 10 บาท", dict(cat="Headphone", zero=True)),
        ("A6-17", "Notebook", "โน้ตบุ๊ค Apple", dict(cat="Notebook", notice="ไม่พบแบรนด์ Apple")),
        ("A6-18", "-", "มือถือ งบ 10000", dict(understood=False, msg="ยังไม่มีสินค้าประเภทนี้")),
        ("A6-19", "Mouse Pad", "แผ่นรองเมาส์ งบไม่เกิน 300", dict(cat="Mouse Pad", max=300)),
        ("A6-20", "-", "วันนี้อากาศเป็นยังไง", dict(understood=False)),
        ("A6-21", "Headphone", "หูฟัง'; DROP TABLE products;-- งบ 1000", dict(cat="Headphone", max=1000)),
        ("A6-22", "Headphone", "ขอหูฟัง 3-5 ชิ้น", dict(cat="Headphone", qty=5, noprice=True)),
        ("A6-23", "Laptop", "แล็ปท็อปสุดคุ้ม", dict(cat="Notebook", tier="NONE")),
        ("A6-24", "Printer", "ปริ้นเตอร์ประหยัดหมึก", dict(cat="Printer", tier="NONE")),
        ("A6-25", "-", "อยากได้ของราคานักศึกษา", dict(understood=True, tier="BUDGET", msg="ไม่ได้ระบุประเภทสินค้า")),
        ("A6-26", "Notebook", "โน้ตบุ๊ค งบ 1-2 หมื่น", dict(cat="Notebook", min=10000, max=20000)),
    ],
    "B": lambda: [
        # B1 ภาษาพูด/สแลง
        ("B1-01", "Headphone", "หูฟังดีๆ", {}), ("B1-02", "-", "ของถูกๆ หน่อย", {}),
        ("B1-03", "Mouse", "แนะนำเมาส์เกมมิ่งหน่อยครับ", {}), ("B1-04", "Monitor", "อยากได้จอสวยๆ", {}),
        ("B1-05", "Printer", "ปริ้นเตอร์ดีๆ ราคาไม่แพง", {}), ("B1-06", "Keyboard", "คีย์บอร์ดเท่ๆ", {}),
        ("B1-07", "Speaker", "ลำโพงเสียงดีๆ", {}), ("B1-08", "-", "งบไม่เยอะ", {}),
        ("B1-09", "Mouse Pad", "แผ่นรองเมาส์ใหญ่ๆ", {}), ("B1-10", "Accessories", "พาวเวอร์แบงค์ดีๆ", {}),
        ("B1-11", "Accessories", "แบตสำรองชาร์จเร็ว", {}), ("B1-12", "Computer Hardware", "แรม 16gb", {}),
        ("B1-13", "Computer Hardware", "ซีพียูแรงๆ", {}), ("B1-14", "Computer Set,Computer / PC", "คอมเล่นเกม", {}),
        ("B1-15", "Speaker", "soundbar", {}), ("B1-16", "Accessories", "power bank 10000mah", {}),
        # B2 ไม่ใช่คำสั่งซื้อ
        ("B2-1", "Mouse", "เมาส์กับคีย์บอร์ดต่างกันยังไง", {}), ("B2-2", "Notebook", "ควรซื้อโน้ตบุ๊คหรือคอมตั้งโต๊ะดี", {}),
        ("B2-3", "Headphone", "ทำไมหูฟังแพงกว่ากัน", {}), ("B2-4", "Printer", "ปริ้นเตอร์เลเซอร์กับอิงค์เจ็ทต่างกันยังไง", {}),
        # B3 สะกดผิด
        ("B3-01", "Headphone", "หูฝัง", {}), ("B3-02", "Notebook", "โนีตบุ๊ค", {}), ("B3-03", "Mouse", "เมาท์", {}),
        ("B3-04", "Keyboard", "คียบอร์ด", {}), ("B3-05", "Printer", "ปริ้นเตอ", {}), ("B3-06", "Speaker", "ลำโผง", {}),
        ("B3-07", "Speaker", "ลําโพง", {}), ("B3-08", "Notebook", "โน๊ตบุค", {}), ("B3-09", "Keyboard", "คีบอด", {}),
        ("B3-10", "Printer", "ปริ๊นเตอร์", {}), ("B3-11", "Monitor", "มอนิเตอ", {}), ("B3-12", "Mouse Pad", "แผ่นรองเม้า", {}),
        # B4 ขัดแย้ง
        ("B4-1", "Headphone", "หูฟังไร้สายแบบมีสาย", {}), ("B4-2", "Notebook", "โน้ตบุ๊คถูกที่สุดแต่สเปกดีที่สุด", {}),
        ("B4-3", "-", "งบ 100000 แต่ขอถูกๆ", {}), ("B4-4", "Printer", "ปริ้นเตอร์ที่ประหยัดหมึกแต่ราคาประหยัดด้วย",
                                                            dict(cat="Printer", tier="BUDGET", max=P30["Printer"])),
        # B5 เปรียบเทียบ/อันดับที่ไม่รองรับ
        ("B5-1", "Headphone", "หูฟังรุ่นล่าสุด", {}), ("B5-2", "-", "อะไรขายดีที่สุด", {}), ("B5-3", "-", "อันไหนคุ้มที่สุด", {}),
        ("B5-4", "-", "เพิ่งมีของใหม่เข้าไหม", {}), ("B5-5", "Computer Set,Computer / PC", "computer set ชุดไหนดีสุด", {}),
        # B6 ยาวเวิ่นเว้อ
        ("B6-1", "Headphone", "วันนี้อากาศร้อนมาก เดินทางมาไกล อยากได้หูฟังใหม่สักตัวเพราะตัวเก่าเสีย งบประมาณสัก 2000 บาท", {}),
        ("B6-2", "Computer Hardware", "เมื่อวานคอมดับไปเลย ช่างบอกว่าพาวเวอร์ซัพพลายเสีย เลยอยากหาฮาร์ดแวร์มาเปลี่ยน งบไม่เกิน 3000", {}),
        ("B6-3", "Monitor", "ทำงานออฟฟิศทั้งวันจนตาล้า เลยคิดว่าจะหาจอใหม่ที่ใหญ่ขึ้นหน่อย งบประมาณสัก 6000 บาท", {}),
        # B7 emoji
        ("B7-1", "Headphone", "อยากได้หูฟัง🎧 งบ 1000 บาทครับ🙏", {}), ("B7-2", "Monitor", "จอสวยๆ 🖥️ งบ 5000", {}),
        # B9 ตัวเลขแปลก
        ("B9-1", "Headphone", "หูฟังงบสองหมื่นห้า", {}), ("B9-2", "Notebook", "โน้ตบุ๊คงบ 20,000.50", {}),
        ("B9-3", "Monitor", "จองบ ๒๐๐๐๐", {}), ("B9-4", "Speaker", "ลำโพงงบประมาณสองหมื่น", {}),
        ("B9-5", "Keyboard", "คีย์บอร์ด งบ 1,500.75", {}), ("B9-6", "Mouse", "เมาส์ งบห้าร้อย", {}),
    ],
}


def call(msg):
    data = json.dumps({"message": msg}, ensure_ascii=False).encode("utf-8")
    req = urllib.request.Request(URL, data=data, headers={"Content-Type": "application/json; charset=utf-8"})
    t0 = time.time()
    try:
        with urllib.request.urlopen(req, timeout=240) as r:
            return r.status, round(time.time() - t0, 1), json.loads(r.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        txt = e.read().decode("utf-8")
        return e.code, round(time.time() - t0, 1), (json.loads(txt) if txt.startswith("{") else {"raw": txt[:200]})


def tier_of(message):
    if not message:
        return "NONE"
    if "กลุ่มราคาประหยัด" in message or "กลุ่มราคาถูกสุด" in message:
        return "BUDGET"
    if "กลุ่มราคาพรีเมียม" in message or "กลุ่มราคาสูงสุด" in message:
        return "PREMIUM"
    return "NONE"


def check(exp, status, body):
    fails = []
    prods = body.get("products") or []
    reason = body.get("reason") or ""
    msg = body.get("message") or ""
    narr = body.get("narration") or ""
    if status != 200:
        return [f"HTTP {status}"]
    if "understood" in exp and body.get("understood") != exp["understood"]:
        fails.append(f"understood={body.get('understood')}")
    if "cat" in exp:
        if f"หมวด {exp['cat']}" not in reason:
            fails.append(f"reason={reason!r}")
        allowed = CAT_SPLIT.get(exp["cat"], {exp["cat"]})
        bad = {p["category"] for p in prods} - allowed
        if bad:
            fails.append(f"productCats={bad}")
    if "brand" in exp and f"แบรนด์ {exp['brand']}" not in reason:
        fails.append(f"brand not in reason {reason!r}")
    if "tier" in exp and tier_of(msg) != exp["tier"]:
        fails.append(f"tier={tier_of(msg)} msg={msg!r}")
    if "qty" in exp and len(prods) != exp["qty"]:
        fails.append(f"products={len(prods)} (want {exp['qty']})")
    if "max" in exp:
        if f"{exp['max']} บาท" not in reason and f"-{exp['max']} บาท" not in reason and not exp.get("zero"):
            fails.append(f"max not in reason {reason!r}")
        over = [p["priceMax"] for p in prods if p.get("priceMax") is not None and float(p["priceMax"]) > exp["max"]]
        if over:
            fails.append(f"priceMax over {exp['max']}: {over[:3]}")
    if "min" in exp:
        under = [p["priceMin"] for p in prods if p.get("priceMin") is not None and float(p["priceMin"]) < exp["min"]]
        if under:
            fails.append(f"priceMin under {exp['min']}: {under[:3]}")
    if exp.get("noprice") and "งบ" in reason:
        fails.append(f"price parsed: {reason!r}")
    if exp.get("zero") and prods:
        fails.append(f"expected 0 products, got {len(prods)}")
    if "notice" in exp and exp["notice"] not in msg:
        fails.append(f"notice missing: {msg!r}")
    if "msg" in exp and exp["msg"] not in msg:
        fails.append(f"message={msg!r}")
    for bad_word in ("Unknown", "ประกันศูนย์", "ไม่ระบุแบรนด์"):
        if bad_word in narr:
            fails.append(f"narration has {bad_word!r}")
    return fails


def record(case_id, cat, q, exp, status, secs, body, f):
    prods = body.get("products") or []
    prices = [float(p["priceMin"]) for p in prods if p.get("priceMin") is not None]
    fails = check(exp, status, body) if exp else []
    row = dict(id=case_id, cat=cat, q=q, http=status, secs=secs, understood=body.get("understood"),
               reason=body.get("reason"), message=body.get("message"), n=len(prods),
               cats=sorted({p["category"] for p in prods}), price_lo=min(prices) if prices else None,
               price_hi=max(prices) if prices else None, names=[p["productName"][:45] for p in prods[:3]],
               narration=body.get("narration"), fails=fails, checked=bool(exp))
    f.write(json.dumps(row, ensure_ascii=False) + "\n")
    f.flush()
    verdict = ("PASS" if not fails else "FAIL") if exp else "----"
    print(f"{verdict} {case_id:22} [{status}] {secs:5.1f}s n={len(prods):2} reason={row['reason']!r} "
          f"msg={(row['message'] or '')[:60]!r} {fails if fails else ''} | {q}", flush=True)


with open(OUT, "a", encoding="utf-8") as f:
    for g in GROUPS:
        if g == "CONC":
            qs = ["คีย์บอร์ด งบ 1500", "ปริ้นเตอร์ งบ 5000", "ลำโพง งบ 2000", "จอ งบ 6000"]
            res = {}
            ts = [threading.Thread(target=lambda q=q: res.__setitem__(q, call(q))) for q in qs]
            [t.start() for t in ts]
            [t.join() for t in ts]
            for i, q in enumerate(qs):
                s, secs, b = res[q]
                record(f"A5-CONC-{i + 1}", "-", q, dict(understood=True), s, secs, b, f)
        elif g == "SEQ":
            for i, q in enumerate(["หูฟัง", "จริงๆ ขอโน้ตบุ๊คแทน งบ 20000"]):
                s, secs, b = call(q)
                record(f"B8-{i + 1}", "-", q, {}, s, secs, b, f)
        else:
            for case_id, cat, q, exp in CASES[g]():
                s, secs, b = call(q)
                record(case_id, cat, q, exp, s, secs, b, f)
