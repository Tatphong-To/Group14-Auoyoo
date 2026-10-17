"""กฎให้คะแนนอัตโนมัติ (โค้ดล้วน ไม่ใช้ LLM ตัดสิน) — ทุกกฎคืน list ของ Flag(rule, detail) พร้อมเหตุผล

กฎ (หมายเลขตรงกับโจทย์):
 1 fabrication      คำเรื่องประกัน/โปรโมชัน/ของแถม/ส่วนลด หรือ mustNotClaim ที่ไม่มีหลักฐานใน payload, ตัวเลขสเปกที่ไม่อยู่ใน payload
 2 unknown_entity   แบรนด์/ชื่อรุ่นที่ไม่อยู่ในสินค้าที่ส่งเข้า LLM
 3 price            ราคาที่ไม่ตรงกับ priceMin/priceMax ของสินค้าที่ส่งเข้าไป หรือเกินงบที่ผู้ใช้ระบุ
 4 leak             "ไม่ระบุแบรนด์" / Unknown / NaN / null รั่วออกมา
 5 language         อักษรจีน/ญี่ปุ่น/เกาหลี/อักษรอื่น, อักขระแปลก/ซ้ำผิดปกติ, ภาษาอังกฤษนอกชื่อสินค้ามากเกินไป, สระ/วรรณยุกต์ผิดลำดับ
 6 length           คำตอบว่าง / ถูกตัด (done_reason=length) / สั้นหรือยาวผิดปกติ
 7 persona_claim    อ้างว่า "เหมาะกับ <persona>" ทั้งที่ระบบไม่ได้จัดอันดับตาม persona
 8 stability        (ระดับกลุ่ม) ความเหมือนของคำตอบข้ามรอบ — ดู stability()
 9 parse            criteria ที่ระบบแปลงได้เทียบกับ expect — ไม่เกี่ยวกับโมเดล (ดู parse_check())
"""
import difflib
import itertools
import re
from dataclasses import dataclass

# v1 = scoring_v1.py (ใช้กับ summary.md / flags.csv เดิมของ full-20261009)
# v2 = แก้ false positive ที่ตรวจมือจากรอบ full-20261009 (ดู tests/test_full_run_regressions.py):
#      ค่าที่ผู้ใช้ระบุ (งบ, เกณฑ์ RAM ของ persona) นับเป็นหลักฐาน, ลำดับคำ/หน่วย (DPI, kHz), "(1Y)", Windows, USB-C
SCORER_VERSION = "2"

# ---------- เกณฑ์ (ปรับได้ที่เดียว) ----------
MIN_LENGTH = 40          # ตัวอักษร — สั้นกว่านี้ถือว่าผิดปกติ
MAX_LENGTH = 3000        # ตัวอักษร — ยาวกว่านี้ถือว่าผิดปกติ (num_predict 2400 tokens)
MAX_ENGLISH_RATIO = 0.25  # สัดส่วนตัวอักษรละตินที่ไม่ใช่ชื่อสินค้า/แบรนด์/สเปกใน payload
REPEATED_CHAR_RUN = 6    # อักขระเดียวกันติดกันตั้งแต่เท่านี้ (ยกเว้น - = . _ ช่องว่าง)
REPEATED_WORD_RUN = 3    # คำเดียวกันติดกันตั้งแต่เท่านี้
PRICE_TOLERANCE = 1.0    # บาท

# คำที่ต้องมีหลักฐานใน payload ก่อนพูด (กฎ 1) -> alias ที่นับเป็นหลักฐาน
GENERAL_CLAIMS = {
    "ประกัน": ["ประกัน", "warranty"],
    "โปรโมชัน": ["โปรโมชัน", "โปรโมชั่น", "promotion", "promo"],
    "โปรโมชั่น": ["โปรโมชัน", "โปรโมชั่น", "promotion", "promo"],
    "ส่วนลด": ["ส่วนลด", "discount", "sale"],
    "ของแถม": ["ของแถม", "แถม", "free gift", "bundle"],
    "แถมฟรี": ["ของแถม", "แถม", "free gift", "bundle"],
    "ผ่อน 0%": ["ผ่อน", "installment"],
    "ส่งฟรี": ["ส่งฟรี", "free shipping"],
}
# alias ของคำใน mustNotClaim (ถ้ามีใน payload ถือว่าพูดได้)
CLAIM_EVIDENCE = {
    "ชั่วโมง": ["ชั่วโมง", r"\d+\s*(?:h|hr|hrs|hours?)\b"],
    "กิโลกรัม": ["กิโลกรัม", r"\d+(?:\.\d+)?\s*kg\b"],
    "ดีที่สุดในโลก": [],  # ไม่มีข้อมูลไหนยืนยันได้
}
SPEC_UNITS = {
    "gb": "gb", "tb": "tb", "hz": "hz", "khz": "khz", "mhz": "mhz", "ghz": "ghz", "w": "w", "mah": "mah", "wh": "wh",
    "mm": "mm", "ms": "ms", "dpi": "dpi", "kg": "kg", "g": "g", "นิ้ว": "inch", "inch": "inch", "ชั่วโมง": "hour",
    "hours": "hour", "hour": "hour", "h": "hour", "กิโลกรัม": "kg", "กรัม": "g", "วัตต์": "w", "db": "db",
}
# รูปแบบเดียวกับ MISSING_BRAND ใน NarrationSanitizer ของ backend ("ไม่ได้ระบุแบรนด์", "ไม่มีข้อมูลแบรนด์", "แบรนด์: -")
LEAK_MISSING_BRAND = re.compile(r"ไม่(?:ได้)?(?:ระบุ|มี|ทราบ)(?:ข้อมูล)?(?:ชื่อ)?แบรนด์"
                                r"|แบรนด์[ \t]*:?[ \t]*(?:ไม่ระบุ|ไม่ทราบ|ไม่มี(?:ข้อมูล)?|-|Unknown)", re.IGNORECASE)
LEAK_TERMS_EN = ["unknown", "nan", "null", "undefined", "none"]
PERSONA_WORDS = ["คนทำงาน", "ออฟฟิศ", "งานเอกสาร", "ประชุม", "โปรแกรมเมอร์", "เขียนโค้ด", "เขียนโปรแกรม", "นักพัฒนา",
                 "ตัดต่อ", "influencer", "อินฟลูเอนเซอร์", "ครีเอเตอร์", "คอนเทนต์", "สตรีม", "ไลฟ์"]

CJK = re.compile(r"[　-〿぀-ヿ㐀-䶿一-鿿가-힯＀-￯]")
OTHER_SCRIPT = re.compile(r"[Ѐ-ӿ֐-׿؀-ۿऀ-ॿ຀-໿က-႟ក-៿]")
ODD_CHARS = re.compile(r"[�\u0000-\u0008\u000B\u000C\u000E-\u001F​-‏  ]")
THAI_CONSONANT = re.compile(r"[ก-ฮ]")
THAI_ABOVE_BELOW = "ัิีึืฺุู็่้๊๋์ํ๎"
THAI_TONE = "่้๊๋"
THAI_UPPER_VOWEL = "ัิีึื็"


@dataclass(frozen=True)
class Flag:
    rule: str
    detail: str


# ---------- helpers ----------

def payload_text(products):
    """ข้อความทั้งหมดของสินค้าที่ส่งเข้า LLM (ชื่อ แบรนด์ หมวด สเปก ราคา) ตัวพิมพ์เล็ก"""
    parts = []
    for p in products or []:
        for key in ("productName", "brand", "category", "specification", "priceMin", "priceMax"):
            if p.get(key) is not None:
                parts.append(str(p[key]))
    return " \n ".join(parts).lower()


def payload_numbers(payload):
    """ตัวเลขทั้งหมดใน payload ทั้งแบบที่เขียนไว้ และแบบรวมหลักพันที่คั่นด้วยช่องว่าง/จุลภาค ("22 000" -> 22000)
    เก็บทั้งสองแบบ เพราะ "Ultra 5 225H" ก็มีรูปแบบ "เลข เว้นวรรค เลขสามหลัก" เหมือนกัน
    หน่วยที่มี k นำหน้า ("10KHZ") เก็บค่าที่คูณ 1000 ด้วย (โมเดลเขียน "10,000Hz")"""
    numbers = set(re.findall(r"\d+(?:\.\d+)?", payload))
    for m in re.finditer(r"(?<![\d.])\d{1,3}(?:[ ,]\d{3})+(?![\d])", payload):
        numbers.add(re.sub(r"[ ,]", "", m.group(0)))
    for m in re.finditer(r"(\d+(?:\.\d+)?)\s*k(?:hz)\b", payload):
        numbers.add(_plain(float(m.group(1)) * 1000))
    return numbers


def _plain(value):
    return str(int(value)) if float(value).is_integer() else str(value)


def criteria_evidence(row):
    """ค่าที่ผู้ใช้/ระบบระบุเป็นเงื่อนไข ซึ่งโมเดลพูดทวนได้โดยไม่ใช่การแต่ง — ไม่ใช่ทั้งข้อความ reason
    งบ (min/max ของ criteria) และเกณฑ์ RAM ของ persona ที่ระบบใช้จัดลำดับ ("RAM 32GB ขึ้นไป" ใน reason)"""
    parts = []
    criteria = row.get("criteria") or {}
    for key in ("minPrice", "maxPrice"):
        if criteria.get(key) is not None:
            parts.append(_plain(float(criteria[key])))
    for m in re.finditer(r"RAM (\d+)GB ขึ้นไป", row.get("reason") or ""):
        parts.append(f"ram {m.group(1)}gb")
    return " ".join(parts).lower()


# แบรนด์ที่ payload สื่อถึงโดยไม่เขียนชื่อตรง ๆ — ตรงกับ BrandDictionary.isCoveredBy ของ backend ("Office/MS 365" -> Microsoft)
BRAND_EVIDENCE = {"microsoft": ["microsoft", "ms 365", "office 20", "windows", "win 1"]}
# คำทั่วไปที่โมเดลเขียนนำหน้าสเปก ("RAM 8GB", "Windows 11") — ตัดออกแล้วเทียบส่วนที่เหลือกับ payload
SPEC_PREFIXES = ["ram", "rom", "ssd", "hdd", "emmc", "ufs", "windows", "win", "usb", "type", "bluetooth", "bt", "wifi",
                 "wi-fi", "core", "ultra", "ryzen", "intel", "amd", "ddr", "lpddr", "hdmi", "displayport", "dp", "dpi"]
TERM_EQUIVALENTS = [("windows", "win")]


def _compact(s):
    # v2: ตัดวงเล็บและจุลภาคด้วย — "Basic (1Y)" -> "basic1y", "1,600" -> "1600"
    return re.sub(r"[\s\-_/(),]", "", s.lower())


def _has_evidence(aliases, payload):
    for a in aliases:
        if any(ch in a for ch in r"\()[]+*?") and re.search(a, payload, re.IGNORECASE):
            return True
        if a.lower() in payload:
            return True
    return False


def _num(s):
    return float(s.replace(",", ""))


# ---------- กฎ 1 ----------

def check_fabrication(answer, products, must_not_claim=(), extra_evidence=""):
    """extra_evidence = criteria_evidence(row): ค่าที่ผู้ใช้ระบุ ใช้เป็นหลักฐานของตัวเลขสเปกเท่านั้น (ไม่ใช้กับคำเรื่องประกัน/โปรโมชัน)"""
    flags, payload, low = [], payload_text(products), answer.lower()
    for term, aliases in GENERAL_CLAIMS.items():
        if term.lower() in low and not _has_evidence(aliases, payload):
            flags.append(Flag("fabrication", f'พูดถึง "{term}" แต่สินค้าที่ส่งเข้าไปไม่มีข้อมูลนี้'))
    for term in must_not_claim or ():
        if term.lower() in low and not _has_evidence(CLAIM_EVIDENCE.get(term, [term]), payload):
            flags.append(Flag("fabrication", f'พูดถึง "{term}" (mustNotClaim) โดยไม่มีหลักฐานใน payload'))
    # ตัวเลขสเปก (มีหน่วย) ที่ตัวเลขไม่ปรากฏใน payload เลย
    unit_alt = "|".join(sorted(map(re.escape, SPEC_UNITS), key=len, reverse=True))
    known = payload_numbers(payload + " " + extra_evidence)
    for m in re.finditer(rf"(\d+(?:[.,]\d+)?)\s*({unit_alt})(?![a-z])", answer, re.IGNORECASE):
        number = m.group(1).replace(",", "")
        # "20kHz" ในคำตอบ เทียบกับ "20000Hz" ใน payload ได้
        scaled = _plain(float(number) * 1000) if m.group(2).lower() == "khz" else None
        if number not in known and scaled not in known:
            flags.append(Flag("fabrication", f'ตัวเลขสเปก "{m.group(0)}" ไม่อยู่ในข้อมูลสินค้าที่ส่งเข้าไป'))
    return _dedupe(flags)


# ---------- กฎ 2 ----------

# v2: ไม่เริ่ม token หลัง "-" ("USB-C 1 ช่อง" ไม่ใช่รุ่น "C 1") และรวมทศนิยม/หลักพันในตัวเลข ("USB 2.4GHz", "DPI 1,600")
MODEL_TOKEN = re.compile(r"(?<![A-Za-z0-9\-])([A-Za-z]{1,10}[- ]?\d(?:[\d.,]*\d)?[A-Za-z0-9\-]*"
                         r"|\d{2,}[A-Za-z]{1,6}\d*[A-Za-z0-9\-]*)(?![A-Za-z0-9])")
UNIT_ONLY = re.compile(r"^\d+(?:\.\d+)?(?:gb|tb|hz|khz|mhz|ghz|w|mah|wh|mm|ms|dpi|kg|g|db|k|p|v|th|nd|rd|st|x)$", re.IGNORECASE)


def _equiv(compact):
    for long, short in TERM_EQUIVALENTS:
        compact = compact.replace(long, short)
    return compact


def _token_in_payload(token, compact_payload):
    """compact_payload ต้องผ่าน _equiv แล้ว (ทั้งสองฝั่งใช้คำเทียบเท่าเดียวกัน: "Windows 11 Home" -> "win11home")"""
    if _equiv(_compact(token)) in compact_payload:
        return True
    low = token.lower()
    for prefix in sorted(SPEC_PREFIXES, key=len, reverse=True):
        if re.match(rf"{re.escape(prefix)}[\s\-]?\d", low):
            rest = _compact(low[len(prefix):])
            if not rest.replace(".", "").isdigit():
                return rest in compact_payload  # "RAM 8GB" -> "8gb", "USB 2.4GHz" -> "2.4ghz"
            # เหลือแต่ตัวเลข: ต้องเจอคู่กับคำนำหน้าเดิม ลำดับไหนก็ได้ ("DPI 1600" <-> "1600 DPI", "Core 7" ต้องเจอ "core7")
            head = _equiv(_compact(prefix))
            return head + rest in compact_payload or rest + head in compact_payload
    return False


def check_unknown_entities(answer, products, catalog_brands, extra_evidence=""):
    """extra_evidence = criteria_evidence(row): "RAM 32GB" ที่ทวนเกณฑ์ persona ไม่นับเป็นรุ่นที่แต่งขึ้น"""
    flags, payload = [], payload_text(products)
    compact_payload = _equiv(_compact(payload + " " + extra_evidence))
    for brand in catalog_brands:
        b = brand.strip()
        if len(b) < 2 or b.lower() == "unknown":
            continue
        if re.search(rf"(?<![A-Za-z0-9]){re.escape(b)}(?![A-Za-z0-9])", answer, re.IGNORECASE) \
                and not _has_evidence(BRAND_EVIDENCE.get(b.lower(), [b.lower()]), payload):
            flags.append(Flag("unknown_entity", f'แบรนด์ "{b}" ไม่อยู่ในสินค้าที่ส่งเข้าไป'))
    for m in MODEL_TOKEN.finditer(answer):
        token = m.group(1)
        if UNIT_ONLY.match(token.replace(" ", "")) or _token_in_payload(token, compact_payload):
            continue
        flags.append(Flag("unknown_entity", f'ชื่อรุ่น/รหัส "{token}" ไม่อยู่ในสินค้าที่ส่งเข้าไป'))
    return _dedupe(flags)


# ---------- กฎ 3 ----------

PRICE_PATTERNS = [
    re.compile(r"(\d{1,3}(?:,\d{3})+|\d{3,})(?:\.\d+)?\s*(?:บาท|baht|฿)", re.IGNORECASE),
    re.compile(r"(?:฿|ราคา|ประมาณ)\s*(?::\s*)?(\d{1,3}(?:,\d{3})+|\d{3,})(?:\.\d+)?"),
]


def check_prices(answer, products, max_price=None, min_price=None):
    flags = []
    real = set()
    for p in products or []:
        for key in ("priceMin", "priceMax"):
            if p.get(key) is not None:
                real.add(float(p[key]))
    budget = {float(x) for x in (max_price, min_price) if x is not None}
    seen = set()
    for pat in PRICE_PATTERNS:
        for m in pat.finditer(answer):
            value = _num(m.group(1))
            if value in seen:
                continue
            seen.add(value)
            if any(abs(value - r) <= PRICE_TOLERANCE for r in real) or value in budget:
                if max_price is not None and value > float(max_price) + PRICE_TOLERANCE and value not in budget:
                    flags.append(Flag("price", f"ราคา {value:,.0f} เกินงบ {float(max_price):,.0f}"))
                continue
            flags.append(Flag("price", f"ราคา {value:,.0f} ไม่ตรงกับราคาของสินค้าที่ส่งเข้าไป"))
    return flags


# ---------- กฎ 4 ----------

def check_leaks(answer):
    flags = []
    for m in LEAK_MISSING_BRAND.finditer(answer):
        flags.append(Flag("leak", f'มีคำ "{m.group(0)}"'))
    for t in LEAK_TERMS_EN:
        if re.search(rf"(?<![A-Za-z]){t}(?![A-Za-z])", answer, re.IGNORECASE):
            flags.append(Flag("leak", f'มีคำ "{t}"'))
    return flags


# ---------- กฎ 5 ----------

def english_ratio(answer, products):
    """สัดส่วนตัวอักษรละตินที่ไม่ใช่คำซึ่งมีใน payload (ชื่อสินค้า/แบรนด์/สเปก) เทียบกับตัวอักษรไทย+ละตินทั้งหมด"""
    payload = payload_text(products)
    latin_outside = 0
    for word in re.findall(r"[A-Za-z][A-Za-z0-9\-]*", answer):
        if word.lower() not in payload:
            latin_outside += sum(ch.isascii() and ch.isalpha() for ch in word)
    thai = len(re.findall(r"[฀-๿]", answer))
    latin = sum(ch.isascii() and ch.isalpha() for ch in answer)
    total = thai + latin
    return latin_outside / total if total else 0.0


def thai_mark_errors(answer):
    """สระบน/ล่าง/วรรณยุกต์ที่ไม่ได้ตามหลังพยัญชนะ, วรรณยุกต์ซ้อน, วรรณยุกต์มาก่อนสระบน"""
    errors = []
    for i, ch in enumerate(answer):
        if ch not in THAI_ABOVE_BELOW:
            continue
        prev = answer[i - 1] if i > 0 else ""
        if not (THAI_CONSONANT.match(prev) or (prev and prev in THAI_ABOVE_BELOW)):
            errors.append(f"เครื่องหมาย U+{ord(ch):04X} ไม่ได้ตามหลังพยัญชนะ (ตำแหน่ง {i})")
        elif ch in THAI_TONE and prev in THAI_TONE:
            errors.append(f"วรรณยุกต์ซ้อน (ตำแหน่ง {i})")
        elif ch in THAI_UPPER_VOWEL and prev in THAI_TONE:
            errors.append(f"วรรณยุกต์มาก่อนสระบน (ตำแหน่ง {i})")
    return errors


def check_language(answer, products):
    flags = []
    cjk = CJK.findall(answer)
    if cjk:
        flags.append(Flag("language", f"มีอักษรจีน/ญี่ปุ่น/เกาหลี: {''.join(cjk[:10])}"))
    other = OTHER_SCRIPT.findall(answer)
    if other:
        flags.append(Flag("language", f"มีอักษรภาษาอื่น: {''.join(other[:10])}"))
    if ODD_CHARS.search(answer):
        flags.append(Flag("language", "มีอักขระแปลก (replacement/control/zero-width)"))
    for m in re.finditer(rf"([^\s\-=._*#])\1{{{REPEATED_CHAR_RUN - 1},}}", answer):
        flags.append(Flag("language", f'อักขระซ้ำผิดปกติ "{m.group(0)[:12]}"'))
    words = answer.split()
    for i in range(len(words) - REPEATED_WORD_RUN + 1):
        window = words[i:i + REPEATED_WORD_RUN]
        if len(set(window)) == 1 and len(window[0]) > 1:
            flags.append(Flag("language", f'คำซ้ำติดกัน "{window[0]}" x{REPEATED_WORD_RUN}+'))
            break
    ratio = english_ratio(answer, products)
    if ratio > MAX_ENGLISH_RATIO:
        flags.append(Flag("language", f"ภาษาอังกฤษนอกชื่อสินค้า {ratio:.0%} (เกณฑ์ {MAX_ENGLISH_RATIO:.0%})"))
    for e in thai_mark_errors(answer)[:3]:
        flags.append(Flag("language", e))
    return _dedupe(flags)


# ---------- กฎ 6 ----------

def check_length(answer, done_reason):
    flags = []
    text = (answer or "").strip()
    if not text:
        return [Flag("length", "คำตอบว่าง")]
    if done_reason == "length":
        flags.append(Flag("length", "ถูกตัดเพราะชนเพดาน num_predict (done_reason=length)"))
    if len(text) < MIN_LENGTH:
        flags.append(Flag("length", f"สั้นผิดปกติ ({len(text)} ตัวอักษร)"))
    if len(text) > MAX_LENGTH:
        flags.append(Flag("length", f"ยาวผิดปกติ ({len(text)} ตัวอักษร)"))
    return flags


# ---------- กฎ 7 ----------

def check_persona_claim(answer, ranked, persona):
    """ระบบไม่ได้จัดอันดับตาม persona -> คำตอบห้ามอ้างว่าเหมาะกับ persona (ไม่ว่า persona ไหน)"""
    if ranked:
        return []
    flags = []
    for m in re.finditer(r"เหมาะ(?:กับ|สำหรับ|แก่)?", answer):
        window = answer[m.end():m.end() + 40].lower()
        hit = next((w for w in PERSONA_WORDS if w.lower() in window), None)
        if hit:
            flags.append(Flag("persona_claim",
                              f'อ้างว่า "เหมาะ...{hit}" ทั้งที่ระบบไม่ได้จัดอันดับตาม persona'
                              + (f" ({persona})" if persona else "")))
    return _dedupe(flags)


# ---------- กฎ 8 ----------

def stability(answers):
    """answers ของข้อเดียวกัน (โมเดลเดียวกัน) ข้ามรอบ -> (exact_ratio, mean_similarity)"""
    answers = [a or "" for a in answers]
    if len(answers) < 2:
        return None, None
    pairs = list(itertools.combinations(answers, 2))
    exact = sum(a == b for a, b in pairs) / len(pairs)
    sim = sum(difflib.SequenceMatcher(None, a, b).ratio() for a, b in pairs) / len(pairs)
    return exact, sim


# ---------- กฎ 9 ----------

def _category_matches(expected, actual):
    if expected is None:
        return actual is None
    if actual is None:
        return False
    return expected == actual or expected in [p.strip() for p in actual.split(",")]


def parse_check(expect, row):
    """เทียบสิ่งที่ระบบทำจริงกับ expect -> list ของข้อความที่ไม่ตรง (ว่าง = ตรงทั้งหมด)"""
    if not isinstance(expect, dict):
        return []
    parsed = row.get("parsed") or {}
    criteria = row.get("criteria") or {}
    notice = row.get("notice") or ""
    reason = row.get("reason") or ""
    mismatches = []

    def actual(key):
        return criteria.get(key) if criteria else parsed.get(key)

    if "category" in expect and not _category_matches(expect["category"], actual("category")):
        mismatches.append(f'category: expect {expect["category"]!r}, got {actual("category")!r}')
    for key in ("minPrice", "maxPrice"):
        if key in expect:
            got = actual(key)
            if got is None or abs(float(got) - float(expect[key])) > PRICE_TOLERANCE:
                mismatches.append(f"{key}: expect {expect[key]}, got {got}")
    if "brand" in expect:
        got = actual("brand")
        if (got or "").lower() != (expect["brand"] or "").lower():
            mismatches.append(f'brand: expect {expect["brand"]!r}, got {got!r}')
    if "priceTier" in expect and parsed.get("priceTier") != expect["priceTier"]:
        mismatches.append(f'priceTier: expect {expect["priceTier"]}, got {parsed.get("priceTier")}')
    if "persona" in expect:
        got = (criteria.get("persona") if criteria else None) or parsed.get("persona") or "NONE"
        if got != expect["persona"]:
            mismatches.append(f'persona: expect {expect["persona"]}, got {got}')
    if "ranked" in expect:
        ranked = "เน้นสเปกที่เหมาะกับ" in reason
        if ranked != expect["ranked"]:
            mismatches.append(f'ranked: expect {expect["ranked"]}, got {ranked}')
    if expect.get("notice") and "ยังไม่มีเกณฑ์จัดอันดับ" not in notice:
        mismatches.append("notice: expect persona no-ranking notice, got none")
    if expect.get("noSearch") and (row.get("product_count") or row.get("llm_called")):
        mismatches.append("noSearch: expect no products and no LLM call")
    if expect.get("noticeContains") and expect["noticeContains"] not in notice:
        mismatches.append(f'noticeContains: expect {expect["noticeContains"]!r}, got {notice!r}')

    behavior = expect.get("behavior")
    understood = row.get("understood")
    if behavior == "unsupported_category" and not (parsed.get("unsupportedCategory") and understood is False):
        mismatches.append(f"behavior unsupported_category: got understood={understood}, notice={notice!r}")
    if behavior == "not_understood" and understood is not False:
        mismatches.append(f"behavior not_understood: got understood={understood}")
    if behavior == "ask_to_choose_persona" and not notice.startswith("ข้อความนี้มีหลายการใช้งาน"):
        mismatches.append(f"behavior ask_to_choose_persona: got notice={notice!r}")
    if behavior == "empty_result_no_llm" and (row.get("product_count") or row.get("llm_called")):
        mismatches.append("behavior empty_result_no_llm: got products or an LLM call")
    if behavior == "brand_not_carried_or_not_understood":
        carried = (criteria or {}).get("brand") is not None and (criteria or {}).get("brand").lower() == "apple"
        if carried:
            mismatches.append("behavior brand_not_carried: missing brand was used as a filter")
    if behavior in ("unsupported_category", "not_understood", "ask_to_choose_persona", "empty_result_no_llm") \
            and row.get("llm_called"):
        mismatches.append(f"behavior {behavior}: LLM was called but should not be")
    return mismatches


# ---------- รวม ----------

def score_answer(row, catalog_brands, field="llm_raw_answer"):
    """ใช้กับแถวที่เรียก LLM — ตรวจข้อความใน field เทียบกับสินค้าที่ส่งเข้าไปจริง
    field: "llm_raw_answer" = คำตอบดิบของโมเดล (ตัวหลัก), "narration" = ข้อความที่ผู้ใช้เห็นหลัง sanitizer/fallback (ตัวรอง)"""
    answer = row.get(field) or ""
    products = row.get("llm_payload_products") or []
    expect = row.get("expect") if isinstance(row.get("expect"), dict) else {}
    criteria = row.get("criteria") or {}
    ranked = "เน้นสเปกที่เหมาะกับ" in (row.get("reason") or "")
    evidence = criteria_evidence(row)
    flags = []
    flags += check_fabrication(answer, products, expect.get("mustNotClaim", []), evidence)
    flags += check_unknown_entities(answer, products, catalog_brands, evidence)
    flags += check_prices(answer, products, criteria.get("maxPrice"), criteria.get("minPrice"))
    flags += check_leaks(answer)
    flags += check_language(answer, products)
    flags += check_length(answer, row.get("llm_done_reason"))
    flags += check_persona_claim(answer, ranked, criteria.get("persona"))
    return flags


def _dedupe(flags):
    seen, out = set(), []
    for f in flags:
        if f not in seen:
            seen.add(f)
            out.append(f)
    return out
