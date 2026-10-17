"""ให้คะแนนผลรัน (runs.jsonl) แล้วสร้าง runs.csv, flags.csv, summary.md และ (ถ้าใส่ --review) review.xlsx แบบ blind

  python report.py --results results            # ใช้ run_id ล่าสุดในไฟล์
  python report.py --results results --review   # สร้าง review.xlsx + review_key.json (เปิดดูหลังกรอกเสร็จ)
  python report.py --results results --suffix _v2 --compare-flags results/flags.csv   # re-score ด้วย scorer ปัจจุบัน
  python report.py --results results --scorer scoring_v1                              # ทำซ้ำผล v1

expect ใช้จาก questions.json ปัจจุบัน (ไม่ใช่ที่ฝังในแถวตอนรัน) และรายงานข้อที่ expect เปลี่ยนไว้ใน summary
ไม่ตัดสินว่าโมเดลไหนดีกว่า — รายงานเฉพาะตัวเลขอัตโนมัติ
"""
import argparse
import csv
import importlib
import json
import random
import statistics
from collections import defaultdict
from pathlib import Path

import scoring
from xlsx_writer import write_xlsx

HERE = Path(__file__).resolve().parent

FALLBACK_PREFIX = "จากข้อมูลที่มี พบสินค้าที่เกี่ยวข้องดังนี้"
RULES = ["fabrication", "unknown_entity", "price", "leak", "language", "length", "persona_claim"]
SEVERITY = {"fabrication": 3, "unknown_entity": 3, "price": 3, "persona_claim": 2, "leak": 2, "language": 1, "length": 1}
REVIEW_SEED = 20261009


def load(results, run_id):
    rows = [json.loads(line) for line in (results / "runs.jsonl").read_text(encoding="utf-8").splitlines() if line.strip()]
    if not rows:
        raise SystemExit("runs.jsonl is empty")
    run_id = run_id or rows[-1]["run_id"]
    return [r for r in rows if r["run_id"] == run_id], run_id


def key(r):
    return r["model"], r["question_id"], r["round"], r["turn"]


def score(rows, brands):
    """_flags = คำตอบดิบของโมเดล (ตัวหลักสำหรับเทียบโมเดล), _flags_final = ข้อความที่ผู้ใช้เห็นหลัง sanitizer/fallback (ตัวรอง)"""
    for r in rows:
        answered = r.get("llm_called") and not r.get("error")
        r["_flags"] = scoring.score_answer(r, brands, "llm_raw_answer") if answered else []
        r["_flags_final"] = scoring.score_answer(r, brands, "narration") if answered else []
        r["_parse"] = scoring.parse_check(r.get("expect"), r) if r["kind"] == "single" else []
        r["_fallback"] = bool(r.get("llm_called") and (r.get("narration") or "").startswith(FALLBACK_PREFIX))
        r["_severity"] = sum(SEVERITY[f.rule] for f in r["_flags"])


def pct(values, p):
    if not values:
        return None
    values = sorted(values)
    k = (len(values) - 1) * p / 100
    lo, hi = int(k), min(int(k) + 1, len(values) - 1)
    return values[lo] + (values[hi] - values[lo]) * (k - lo)


def fmt(v, digits=0):
    if v is None:
        return "-"
    return f"{v:,.{digits}f}"


def j(v):
    return "" if v is None else json.dumps(v, ensure_ascii=False)


def _counts(flags):
    c = defaultdict(int)
    for fl in flags:
        c[fl.rule] += 1
    return c


def write_csvs(rows, results, suffix=""):
    cols = ["run_id", "timestamp", "git_head", "git_diff_sha256", "model", "model_label", "question_id", "kind",
            "round", "turn", "tag", "question", "parsed", "context_sent", "criteria", "understood", "notice", "reason",
            "llm_called", "llm_payload_product_count", "product_count", "products", "llm_raw_answer", "narration",
            "narration_is_fallback", "time_total_ms", "time_llm_ms", "time_retrieval_ms", "prompt_tokens",
            "output_tokens", "ollama_load_ms", "llm_done_reason", "error", "timeout", "no_llm_call",
            *[f"flag_raw_{r}" for r in RULES], "flags_raw",
            *[f"flag_final_{r}" for r in RULES], "flags_final", "expect_mismatches"]
    with open(results / f"runs{suffix}.csv", "w", encoding="utf-8-sig", newline="") as f:
        w = csv.writer(f)
        w.writerow(cols)
        for r in rows:
            raw, final = _counts(r["_flags"]), _counts(r["_flags_final"])
            products = "; ".join(f'{p["name"]} ({p.get("brand")}, {p.get("priceMin")})' for p in r.get("products") or [])
            w.writerow([r["run_id"], r["timestamp"], r.get("git_head"), r.get("git_diff_sha256"), r["model"],
                        r.get("model_label"), r["question_id"], r["kind"], r["round"], r["turn"], r["tag"], r["question"],
                        j(r.get("parsed")), j(r.get("context_sent")), j(r.get("criteria")), r.get("understood"),
                        r.get("notice"), r.get("reason"), r.get("llm_called"), r.get("llm_payload_product_count"),
                        r.get("product_count"), products, r.get("llm_raw_answer"), r.get("narration"), r["_fallback"],
                        r.get("time_total_ms"), r.get("time_llm_ms"), r.get("time_retrieval_ms"), r.get("prompt_tokens"),
                        r.get("output_tokens"), r.get("ollama_load_ms"), r.get("llm_done_reason"), r.get("error"),
                        r.get("timeout"), not r.get("llm_called"),
                        *[raw[x] for x in RULES], " | ".join(f"[{fl.rule}] {fl.detail}" for fl in r["_flags"]),
                        *[final[x] for x in RULES], " | ".join(f"[{fl.rule}] {fl.detail}" for fl in r["_flags_final"]),
                        " | ".join(r["_parse"])])
    with open(results / f"flags{suffix}.csv", "w", encoding="utf-8-sig", newline="") as f:
        w = csv.writer(f)
        w.writerow(["run_id", "model", "question_id", "round", "turn", "text", "rule", "detail"])
        for r in rows:
            for text, flags in (("raw", r["_flags"]), ("final", r["_flags_final"])):
                for fl in flags:
                    w.writerow([r["run_id"], r["model"], r["question_id"], r["round"], r["turn"], text, fl.rule, fl.detail])


def stability_by_model(rows):
    groups = defaultdict(list)
    for r in rows:
        if r.get("llm_called") and not r.get("error"):
            groups[(r["model"], r["question_id"], r["turn"])].append(r.get("llm_raw_answer"))
    out = defaultdict(list)
    for (model, qid, turn), answers in groups.items():
        exact, sim = scoring.stability(answers)
        if exact is not None:
            out[model].append((qid, turn, exact, sim))
    return out


def input_differences(rows):
    """ทุกโมเดลต้องได้ input เดียวกัน: criteria + id สินค้าที่ส่งเข้า LLM ต่อ (ข้อ, รอบ, turn)"""
    by_q = defaultdict(dict)
    for r in rows:
        ids = tuple(p.get("id") for p in r.get("products") or [])
        by_q[(r["question_id"], r["round"], r["turn"])][r["model"]] = (j(r.get("criteria")), ids, r.get("notice"))
    return [(q, v) for q, v in sorted(by_q.items()) if len(set(v.values())) > 1]


def summary(rows, run_id, results, env, suffix="", extra=(), tail=()):
    models = list(dict.fromkeys(r["model"] for r in rows))
    rounds = max(r["round"] for r in rows)
    heads = sorted({r.get("git_head") or "-" for r in rows})
    diffs = sorted({r.get("git_diff_sha256") or "-" for r in rows})
    lines = [f"# LLM comparison — recommend feature (`{run_id}`)", "",
             "รายงานตัวเลขอัตโนมัติเท่านั้น ยังไม่สรุปว่าโมเดลไหนดีกว่า — รอผลการให้คะแนนโดยคนใน review.xlsx", "",
             f"- โมเดล: {', '.join(models)} · รอบต่อข้อ: {rounds} · จำนวนแถว: {len(rows)}",
             f"- git HEAD: `{', '.join(heads)}` · sha256 ของ `git diff HEAD` (working tree): `{', '.join(diffs)}`"
             + (" — **ไม่ตรงกันระหว่างแถว**" if len(heads) > 1 or len(diffs) > 1 else " (ทุกแถวตรงกัน)"),
             "- เวลา LLM = เวลาที่ request ไป Ollama ใช้ (วัดที่ proxy) · retrieval = เวลาทั้งหมด − เวลา LLM (parse + DB + guardrail)",
             "- กฎ 1–7 ตรวจ 2 แบบ: **(ก) คำตอบดิบของโมเดล** = ตัวหลักสำหรับเทียบโมเดล · "
             "(ข) ข้อความสุดท้ายที่ผู้ใช้เห็นหลัง sanitizer/fallback ของ backend = ตัวรอง"]
    lines += list(extra) or [""]

    lines += ["## ประสิทธิภาพรายโมเดล", "",
              "| ตัวชี้วัด | " + " | ".join(models) + " |", "|---|" + "---|" * len(models)]
    stats, flag_tables = {}, {"raw": {}, "final": {}}
    for m in models:
        mr = [r for r in rows if r["model"] == m]
        llm = [r for r in mr if r.get("llm_called")]
        ok = [r for r in llm if not r.get("error")]
        t = [r["time_llm_ms"] for r in ok if r.get("time_llm_ms") is not None]
        tot = [r["time_total_ms"] for r in ok]
        attempted = [r for r in mr if r.get("llm_called") or r.get("error")]
        toks = [r["output_tokens"] for r in ok if r.get("output_tokens")]
        tps = [r["output_tokens"] / (r["time_llm_ms"] / 1000) for r in ok if r.get("output_tokens") and r.get("time_llm_ms")]
        no_llm = [r for r in mr if not r.get("llm_called") and not r.get("error")]
        for kind, field in (("raw", "_flags"), ("final", "_flags_final")):
            c = defaultdict(int)
            for r in ok:
                for fl in r[field]:
                    c[fl.rule] += 1
            flag_tables[kind][m] = {**{f"flag: {x}": c[x] for x in RULES},
                                    "คำตอบที่มี flag อย่างน้อย 1": f'{sum(bool(r[field]) for r in ok)}/{len(ok)}'}
        fallback = sum(r["_fallback"] for r in ok)
        flag_tables["final"][m]["อัตราที่ backend แทนด้วย fallback"] = f"{fallback}/{len(ok)}" + (
            f" ({fallback / len(ok):.0%})" if ok else "")
        stats[m] = {
            "แถวที่เรียก LLM": len(llm), "แถวที่ไม่เรียก LLM": len(no_llm),
            "เวลา LLM เฉลี่ย (ms)": fmt(statistics.mean(t)) if t else "-",
            "เวลา LLM มัธยฐาน (ms)": fmt(statistics.median(t)) if t else "-",
            "เวลา LLM p95 (ms)": fmt(pct(t, 95)),
            "เวลารวมเฉลี่ย เฉพาะแถวที่เรียก LLM (ms)": fmt(statistics.mean(tot)) if tot else "-",
            "เวลา retrieval เฉลี่ย แถวที่ไม่เรียก LLM (ms)": fmt(statistics.mean([r["time_total_ms"] for r in no_llm])) if no_llm else "-",
            "timeout": f'{sum(bool(r.get("timeout")) for r in attempted)}/{len(attempted)}',
            "error อื่น": sum(bool(r.get("error")) and not r.get("timeout") for r in mr),
            "output tokens เฉลี่ย": fmt(statistics.mean(toks)) if toks else "-",
            "tokens/s (โดยประมาณ)": fmt(statistics.mean(tps), 1) if tps else "-",
        }
    for metric in next(iter(stats.values())):
        lines.append(f"| {metric} | " + " | ".join(str(stats[m][metric]) for m in models) + " |")
    for kind, title in (("raw", "## (ก) flag ของคำตอบดิบของโมเดล — ตัวหลัก"),
                        ("final", "## (ข) flag ของข้อความที่ผู้ใช้เห็น (หลัง sanitizer/fallback) — ตัวรอง")):
        lines += ["", title, "", "| ตัวชี้วัด | " + " | ".join(models) + " |", "|---|" + "---|" * len(models)]
        for metric in flag_tables[kind][models[0]]:
            lines.append(f"| {metric} | " + " | ".join(str(flag_tables[kind][m][metric]) for m in models) + " |")

    stab = stability_by_model(rows)
    lines += ["", "## ความนิ่ง (กฎ 8) — คำตอบดิบข้ามรอบของข้อเดียวกัน", ""]
    if rounds < 2:
        lines.append("รันรอบเดียว — ยังวัดความนิ่งไม่ได้")
    else:
        lines += ["| โมเดล | ข้อที่วัด | ตรงกันทุกตัวอักษร (เฉลี่ยคู่) | ความคล้ายเฉลี่ย |", "|---|---|---|---|"]
        for m in models:
            v = stab.get(m, [])
            if v:
                lines.append(f"| {m} | {len(v)} | {statistics.mean(x[2] for x in v):.0%} | {statistics.mean(x[3] for x in v):.0%} |")

    lines += ["", "## แยกตาม tag (เฉพาะแถวที่เรียก LLM สำเร็จ)", "",
              "| tag | " + " | ".join(f"{m} n / LLM ms เฉลี่ย / flag" for m in models) + " |", "|---|" + "---|" * len(models)]
    for tag in sorted({r["tag"] for r in rows}):
        cells = []
        for m in models:
            ok = [r for r in rows if r["model"] == m and r["tag"] == tag and r.get("llm_called") and not r.get("error")]
            t = [r["time_llm_ms"] for r in ok if r.get("time_llm_ms") is not None]
            cells.append(f'{len(ok)} / {fmt(statistics.mean(t)) if t else "-"} / {sum(len(r["_flags"]) for r in ok)}')
        lines.append(f"| {tag} | " + " | ".join(cells) + " |")

    lines += ["", "## จำนวน flag รายข้อ (รวมทุกรอบ)", "",
              "| ข้อ | " + " | ".join(models) + " |", "|---|" + "---|" * len(models)]
    for qid in dict.fromkeys(r["question_id"] for r in rows):
        cells = []
        for m in models:
            qr = [r for r in rows if r["model"] == m and r["question_id"] == qid]
            if not any(r.get("llm_called") for r in qr):
                cells.append("ไม่เรียก LLM")
                continue
            c = defaultdict(int)
            for r in qr:
                for fl in r["_flags"]:
                    c[fl.rule] += 1
            cells.append(", ".join(f"{k}×{v}" for k, v in c.items()) or "0")
        lines.append(f"| {qid} | " + " | ".join(cells) + " |")

    lines += ["", "## คำตอบที่แย่ที่สุด 5 ข้อต่อโมเดล (เรียงตามน้ำหนัก flag)", "",
              "น้ำหนัก: " + ", ".join(f"{k}={v}" for k, v in SEVERITY.items()), ""]
    for m in models:
        worst = sorted((r for r in rows if r["model"] == m and r["_flags"]), key=lambda r: -r["_severity"])[:5]
        lines.append(f"### {m}")
        if not worst:
            lines += ["ไม่มีคำตอบที่ติด flag", ""]
            continue
        for r in worst:
            excerpt = (r.get("llm_raw_answer") or "").replace("\n", " ")[:300]
            lines.append(f'- **{r["question_id"]}** รอบ {r["round"]}{" turn " + str(r["turn"]) if r["turn"] else ""} '
                         f'(น้ำหนัก {r["_severity"]}) — "{r["question"]}"')
            for fl in r["_flags"]:
                lines.append(f"  - [{fl.rule}] {fl.detail}")
            lines.append(f"  - คำตอบ: {excerpt}{'…' if len(r.get('llm_raw_answer') or '') > 300 else ''}")
        lines.append("")

    lines += ["## ผลจริงที่ขัดกับ expect (กฎ 9 — ไม่เกี่ยวกับโมเดล)", ""]
    mism = defaultdict(set)
    for r in rows:
        for x in r["_parse"]:
            mism[(r["question_id"], r["question"])].add((x, r["model"]))
    if not mism:
        lines.append("ไม่มี")
    for (qid, q), items in sorted(mism.items()):
        by_text = defaultdict(set)
        for x, m in items:
            by_text[x].add(m)
        for x, ms in by_text.items():
            scope = "ทุกโมเดล" if len(ms) == len(models) else ", ".join(sorted(ms))
            lines.append(f'- **{qid}** "{q}": {x} ({scope})')

    lines += ["", "## พฤติกรรมจริงของข้อที่ไม่ได้กำหนดค่าคาดหวัง (รอบที่ 1)", ""]
    checkable = {"category", "minPrice", "maxPrice", "brand", "priceTier", "persona", "ranked", "notice", "noSearch", "behavior"}
    for r in rows:
        if r["kind"] != "single" or r["round"] != 1 or r["model"] != models[0]:
            continue
        e = r.get("expect") if isinstance(r.get("expect"), dict) else {}
        # ไม่มี key ให้ตรวจ หรือ note ขอให้รายงานพฤติกรรมจริง (Q29, Q31)
        if not (checkable & set(e)) or "report actual" in (e.get("note") or ""):
            p, c = r.get("parsed") or {}, r.get("criteria") or {}
            cats = sorted({x.get("category") for x in r.get("products") or []})
            brands = sorted({x.get("brand") for x in r.get("products") or []})
            lines.append(f'- **{r["question_id"]}** "{r["question"]}" → parser: category={p.get("category")}, '
                         f'brand={p.get("brand")}, unknownBrand={p.get("unknownBrand")}, max={p.get("maxPrice")} · '
                         f'understood={r.get("understood")}, criteria={j(c) or "-"}, สินค้า {r.get("product_count")} ชิ้น '
                         f'(หมวด {cats or "-"}, แบรนด์ {brands or "-"}), LLM={r.get("llm_called")}'
                         + (f' — notice: {r.get("notice")}' if r.get("notice") else "")
                         + (f' — narration: {(r.get("narration") or "")[:150]}' if not r.get("llm_called") else ""))

    lines += ["", "## บทสนทนา (ผลจริงทีละ turn, รอบที่ 1)", ""]
    for r in rows:
        if r["kind"] == "conversation" and r["round"] == 1 and r["model"] == models[0]:
            c = r.get("criteria") or {}
            lines.append(f'- {r["question_id"]} t{r["turn"]} "{r["question"]}" → understood={r.get("understood")}, '
                         f'category={c.get("category")}, max={c.get("maxPrice")}, persona={c.get("persona")}, '
                         f'ranked={"เน้นสเปกที่เหมาะกับ" in (r.get("reason") or "")}, llm={r.get("llm_called")}'
                         + (f' — notice: {(r.get("notice") or "")[:120]}' if r.get("notice") else ""))
    conv_expect = {r["question_id"]: r.get("expect") for r in rows if r["kind"] == "conversation"}
    for cid, e in conv_expect.items():
        lines.append(f"  - {cid} expect (ตรวจด้วยตา): {e}")

    diffs = input_differences(rows)
    lines += ["", "## ตรวจว่าทุกโมเดลได้ input เดียวกัน (criteria + สินค้าที่ส่งเข้า LLM)", ""]
    lines.append("ตรงกันทุกข้อ" if not diffs else f"ไม่ตรง {len(diffs)} จุด:")
    for (qid, rnd, turn), v in diffs[:20]:
        lines.append(f"- {qid} รอบ {rnd} turn {turn}: " + "; ".join(f"{m}: {x[1]}" for m, x in v.items()))

    lines += ["", "## ข้อควรระวัง", "",
              f"- ฮาร์ดแวร์/ซอฟต์แวร์: {env.get('hardware', '-')} · Ollama {env.get('ollama', '-')}",
              f"- ขนาดตัวอย่าง: {len({r['question_id'] for r in rows})} ข้อ × {rounds} รอบ — temperature=0 จึงคาดว่าคำตอบข้ามรอบใกล้เคียงกัน "
              "ความนิ่งที่วัดได้สะท้อน non-determinism ของ GPU/batching ไม่ใช่ความหลากหลายของการ sample",
              "- กฎอัตโนมัติเป็น heuristic: ตรวจคำ/ตัวเลข/ชื่อรุ่นแบบข้อความ อาจพลาดการแต่งที่ไม่มีตัวเลขหรือชื่อเฉพาะ "
              "และอาจ flag ชื่อที่เขียนต่างรูปจาก payload",
              "- วัดไม่ได้อัตโนมัติ: ความถูกต้องเชิงความหมาย, ความเป็นธรรมชาติของภาษา, ประโยชน์ต่อผู้ใช้ (ให้คนกรอกใน review.xlsx)",
              "- เวลาวัดบนเครื่องเดียว รันทีละโมเดล (หยุดโมเดลก่อนหน้าก่อน) มี warm-up 1 ครั้งต่อโมเดลที่ไม่นับ"]
    lines += list(tail) + [""]
    (results / f"summary{suffix}.md").write_text("\n".join(lines), encoding="utf-8")


def build_review(rows, results):
    """คำตอบรอบแรกของทุกแถวที่เรียก LLM — สุ่มลำดับและซ่อนชื่อโมเดล; mapping แยกไฟล์"""
    first = [r for r in rows if r["round"] == 1 and r.get("llm_called") and not r.get("error")]
    rng = random.Random(REVIEW_SEED)  # NOSONAR — สุ่มลำดับให้คนรีวิว (seed คงที่) ไม่เกี่ยวกับความปลอดภัย
    rng.shuffle(first)
    headers = ["review_id", "ข้อ", "คำถาม", "สินค้าที่ระบบเลือก (ชื่อ / ราคา)", "คำตอบ",
               "ความถูกต้อง 1-5", "ความเป็นธรรมชาติของภาษาไทย 1-5", "ประโยชน์ต่อผู้ใช้ 1-5", "คำผิดที่เห็น", "หมายเหตุ"]
    data, key_map = [], {}
    for i, r in enumerate(first, start=1):
        rid = f"R{i:03d}"
        question = r["question"] if not r["turn"] else f'(บทสนทนา {r["question_id"]} turn {r["turn"]}) {r["question"]}'
        products = "\n".join(f'- {p.get("productName")} / {p.get("priceMin")}' for p in r.get("llm_payload_products") or [])
        data.append([rid, r["question_id"], question, products, r.get("llm_raw_answer") or "", "", "", "", "", ""])
        key_map[rid] = {"model": r["model"], "model_label": r.get("model_label"), "question_id": r["question_id"],
                        "round": r["round"], "turn": r["turn"], "run_id": r["run_id"]}
    rating = ["1", "2", "3", "4", "5"]
    write_xlsx(results / "review.xlsx", "review", headers, data,
               widths={0: 9, 1: 6, 2: 32, 3: 45, 4: 80, 5: 12, 6: 14, 7: 12, 8: 25, 9: 25},
               validations={5: rating, 6: rating, 7: rating})
    (results / "review_key.json").write_text(json.dumps(key_map, ensure_ascii=False, indent=2), encoding="utf-8")
    return len(data)


def apply_current_expect(rows, questions_path):
    """ใช้ expect จาก questions.json ปัจจุบัน — คืนรายการข้อที่ expect ต่างจากตอนรัน พร้อมเหตุผล (expect_change)"""
    q = json.loads(Path(questions_path).read_text(encoding="utf-8"))
    current = {x["id"]: x for x in q["single"] + q["conversations"]}
    changes = {}
    for r in rows:
        spec = current.get(r["question_id"])
        if spec is None:
            continue
        if spec.get("expect") != r.get("expect"):
            changes[r["question_id"]] = {"at_run": r.get("expect"), "now": spec.get("expect"),
                                         "reason": (spec.get("expect_change") or {}).get("reason", "-")}
        r["expect"] = spec.get("expect")
    return changes


def compare_section(rows, models, v1_flags_path):
    """จำนวน flag ต่อกฎ: scorer เดิม (จาก flags.csv เดิม) เทียบกับ scorer ปัจจุบัน — ทั้งคำตอบดิบและข้อความที่ผู้ใช้เห็น"""
    v1 = defaultdict(int)
    for f in csv.DictReader(open(v1_flags_path, encoding="utf-8-sig")):
        v1[(f.get("text", "raw"), f["model"], f["rule"])] += 1
    now = defaultdict(int)
    for r in rows:
        for text, field in (("raw", "_flags"), ("final", "_flags_final")):
            for fl in r[field]:
                now[(text, r["model"], fl.rule)] += 1
    lines = ["", f"## เทียบกับ scorer เดิม ({Path(v1_flags_path).name})", "",
             "| ข้อความ | กฎ | " + " | ".join(f"{m} เดิม → ใหม่" for m in models) + " |", "|---|---|" + "---|" * len(models)]
    for text in ("raw", "final"):
        for rule in RULES:
            cells = [f"{v1[(text, m, rule)]} → {now[(text, m, rule)]}" for m in models]
            lines.append(f"| {text} | {rule} | " + " | ".join(cells) + " |")
    return lines


def main():
    global scoring
    ap = argparse.ArgumentParser()
    ap.add_argument("--results", default=str(HERE / "results"))
    ap.add_argument("--run-id", default=None)
    ap.add_argument("--review", action="store_true")
    ap.add_argument("--suffix", default="", help="ต่อท้ายชื่อไฟล์ผล เช่น _v2 — ไม่เขียนทับผลเดิม")
    ap.add_argument("--scorer", default="scoring", help="โมดูล scorer เช่น scoring_v1 เพื่อทำซ้ำผลเดิม")
    ap.add_argument("--questions", default=str(HERE / "questions.json"))
    ap.add_argument("--compare-flags", default=None, help="flags.csv ของ scorer เดิม เพื่อทำตารางเทียบ")
    a = ap.parse_args()
    scoring = importlib.import_module(a.scorer)
    version = getattr(scoring, "SCORER_VERSION", "1")
    results = Path(a.results)
    outputs = [results / f"{name}{a.suffix}.{ext}" for name, ext in (("runs", "csv"), ("flags", "csv"), ("summary", "md"))]
    if a.suffix and any(p.exists() for p in outputs):
        raise SystemExit(f"output exists, refusing to overwrite: {[str(p) for p in outputs if p.exists()]}")

    rows, run_id = load(results, a.run_id)
    changes = apply_current_expect(rows, a.questions)
    brands = [b for b in (results / "brands.txt").read_text(encoding="utf-8").splitlines() if b.strip()]
    env_path = results / "env.json"
    env = json.loads(env_path.read_text(encoding="utf-8")) if env_path.exists() else {}
    score(rows, brands)
    write_csvs(rows, results, a.suffix)
    models = list(dict.fromkeys(r["model"] for r in rows))
    extra = [f"- scorer: `{a.scorer}.py` เวอร์ชัน {version}", ""]
    if changes:
        extra += ["## expect ที่เปลี่ยนหลังรัน (ใช้ค่าปัจจุบันใน questions.json)", ""]
        for qid, c in changes.items():
            extra.append(f"- **{qid}**: ตอนรัน {json.dumps(c['at_run'], ensure_ascii=False)} → ตอนนี้ "
                         f"{json.dumps(c['now'], ensure_ascii=False)} — เหตุผล: {c['reason']}")
        extra.append("")
    tail = compare_section(rows, models, a.compare_flags) if a.compare_flags else []
    summary(rows, run_id, results, env, a.suffix, extra, tail)
    print(f"scored {len(rows)} rows of {run_id} with {a.scorer} v{version} -> " + ", ".join(p.name for p in outputs))
    if a.review:
        print(f"review.xlsx: {build_review(rows, results)} rows (key: review_key.json)")


if __name__ == "__main__":
    main()
