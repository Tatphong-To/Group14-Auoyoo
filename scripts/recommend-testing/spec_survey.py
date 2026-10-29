"""สำรวจว่า spec text ของ Notebook / Computer Set แกะ RAM, CPU, GPU, SSD, จอ ได้แค่ไหน — อ่านอย่างเดียว"""
import json, re, subprocess, sys, collections

sys.stdout.reconfigure(encoding="utf-8")
SQL = ("select coalesce(json_agg(t),'[]') from (select id, category, source, product_name name, "
       "coalesce(specification,'') spec from products where category in "
       "('Notebook','Computer Set','Computer / PC')) t")
rows = json.loads(subprocess.run(["docker", "exec", "itproject_db", "psql", "-U", "postgres", "-d", "it_project_db",
                                  "-A", "-t", "-c", SQL], capture_output=True, text=True, encoding="utf-8").stdout)

# ตัดของที่ไม่ใช่เครื่อง (กระเป๋า/อะแดปเตอร์ ฯลฯ ที่หลุดเข้าหมวด Notebook) ออกก่อน
MACHINE = re.compile(r"notebook|โน้ตบุ๊ค|โน๊ตบุ๊ค|laptop|computer set|comset|pc set|คอม|desktop|all.in.one|\bnb\b|vivobook|thinkpad|"
                     r"ideapad|zenbook|aspire|nitro|legion|tuf|rog|pavilion|victus|omen|inspiron|vostro|latitude|"
                     r"macbook|surface|modern|katana|thin|swift|yoga|expertbook|loq|predator|gaming|stealth", re.I)

RAM = [  # (ชื่อรูปแบบ, regex) — ลำดับสำคัญ: รูปแบบที่เจาะจงกว่าก่อน
    ("RAM: 16GB / RAM 16GB", re.compile(r"\bRAM\s*:?\s*(\d{1,3})\s*GB", re.I)),
    ("16GB RAM", re.compile(r"(\d{1,3})\s*GB\s*(?:\([^)]*\)\s*)?RAM", re.I)),
    ("16GB DDR5/LPDDR5", re.compile(r"(\d{1,3})\s*GB\s*(?:\([^)]*\)\s*)?(?:LP)?DDR\d", re.I)),
    ("หน่วยความจำ 16GB", re.compile(r"หน่วยความจำ\D{0,10}(\d{1,3})\s*GB", re.I)),
    ("| 16GB | (Banana ช่องที่ 3)", re.compile(r"\|\s*(\d{1,3})\s*GB\s*\|", re.I)),
    ("/ 16GB / (ช่องคั่นด้วย /)", re.compile(r"/\s*(\d{1,3})\s*GB\s*/", re.I)),
]
CPU = re.compile(r"(Intel\s+Core\s+(?:Ultra\s+)?\d\s*[\w-]*|Core\s+i\d[\s-]*\d{4,5}\w*|\bi[3579][\s-]\d{4,5}\w*|"
                 r"Ryzen\s*(?:AI\s+)?\d\s*[\w-]*\s*\d{0,4}\w*|Snapdragon\s+X[\w\s-]{0,12}|Celeron\s*\w*|Pentium\s*\w*|"
                 r"Athlon\s*\w*|Apple\s+M\d|\bM[1-4]\s*(?:Pro|Max)?\b|Intel\s+(?:Processor\s+)?N\d{2,3})", re.I)
GPU_DISCRETE = re.compile(r"(RTX\s*(?:PRO\s*)?\d{3,4}\s*(?:Ti|SUPER)?|GTX\s*\d{3,4}\s*(?:Ti)?|Radeon\s+RX\s*\d{3,4}\s*(?:XT|M|S)?|"
                          r"\bRX\s*\d{4}\s*(?:XT|M|S)?|Arc\s+A\d{3}M?|MX\s*\d{3})", re.I)
GPU_INTEGRATED = re.compile(r"(Intel\s+(?:Iris\s*Xe|UHD|Arc|Graphics)|Radeon\s+(?:Graphics|\d{3}M|Vega)|Integrated|"
                            r"Adreno|Apple\s+GPU|\d+-core\s+GPU)", re.I)
SSD = re.compile(r"(\d{3,4}\s*GB|\d\s*TB)\s*(?:PCIe|NVMe|M\.2|SSD)", re.I)
SCREEN = re.compile(r"(\d{2}(?:\.\d)?)\s*(?:\"|inch|นิ้ว|''|”)", re.I)

stats = collections.defaultdict(collections.Counter)
ram_forms = collections.defaultdict(collections.Counter)
ram_values = collections.defaultdict(collections.Counter)
gpu_values = collections.Counter()
cpu_values = collections.Counter()
misses = collections.defaultdict(list)

for r in rows:
    text = f"{r['name']} | {r['spec']}"
    grp = "Notebook" if r["category"] == "Notebook" else "Computer Set/PC"
    key = f"{grp} / {r['source']}"
    s = stats[key]
    s["total"] += 1
    if grp == "Notebook" and not MACHINE.search(r["name"]):
        s["not_a_machine"] += 1
        continue
    s["machines"] += 1
    for form, rx in RAM:
        m = rx.search(text)
        if m:
            s["ram"] += 1
            ram_forms[grp][form] += 1
            ram_values[grp][int(m.group(1))] += 1
            break
    else:
        misses[key + " RAM"].append(r)
    if CPU.search(text):
        s["cpu"] += 1
        cpu_values[re.sub(r"\s+", " ", CPU.search(text).group(1)).strip().upper()[:22]] += 1
    else:
        misses[key + " CPU"].append(r)
    d, i = GPU_DISCRETE.search(text), GPU_INTEGRATED.search(text)
    if d:
        s["gpu_discrete"] += 1
        gpu_values[re.sub(r"\s+", " ", d.group(1)).upper()] += 1
    elif i:
        s["gpu_integrated"] += 1
    else:
        s["gpu_none"] += 1
        misses[key + " GPU"].append(r)
    if SSD.search(text):
        s["ssd"] += 1
    if SCREEN.search(text):
        s["screen"] += 1

print("== ความครอบคลุม (นับเฉพาะที่เป็นเครื่องจริง)")
print(f"{'group':28} {'total':>5} {'notMach':>7} {'mach':>5} {'RAM%':>5} {'CPU%':>5} {'dGPU%':>5} {'iGPU%':>5} {'noGPU%':>6} {'SSD%':>5} {'จอ%':>5}")
for key in sorted(stats):
    s = stats[key]
    m = max(s["machines"], 1)
    pct = lambda k: f"{s[k] * 100 / m:5.0f}"
    print(f"{key:28} {s['total']:5} {s['not_a_machine']:7} {s['machines']:5} {pct('ram')} {pct('cpu')} {pct('gpu_discrete')} "
          f"{pct('gpu_integrated')} {pct('gpu_none'):>6} {pct('ssd')} {pct('screen')}")

for grp in ram_forms:
    print(f"\n== RAM รูปแบบที่เจอ ({grp})", dict(ram_forms[grp].most_common()))
    print(f"   ค่า RAM (GB)", dict(sorted(ram_values[grp].items())))
print("\n== GPU แยก (top 25 จาก", len(gpu_values), "ชื่อไม่ซ้ำ)", gpu_values.most_common(25))
print("\n== CPU (top 20 จาก", len(cpu_values), "ชื่อไม่ซ้ำ)", cpu_values.most_common(20))
print("\n== ตัวอย่างที่แกะไม่ได้")
for k, lst in sorted(misses.items()):
    print(f"-- {k}: {len(lst)}")
    for r in lst[:3]:
        print("   ", r["name"][:60], "¦", r["spec"][:150].replace("\n", " "))
