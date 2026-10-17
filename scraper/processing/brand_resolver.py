"""
หาแบรนด์ของสินค้าที่ร้านไม่ระบุแบรนด์ (scraper ใส่ "Unknown" — สินค้า JIB ทั้งหมด) จากชื่อสินค้า
ผลเก็บในคอลัมน์ products.display_brand (migration 014) — คอลัมน์ brand เดิมไม่แก้
backend ใช้ display_brand กับทุกหน้าที่แสดงแบรนด์, เมนูแบรนด์ด้านข้าง และตัวกรอง ?brand=

ใช้ 2 ที่ (ตัวหาแบรนด์มีที่เดียวคือไฟล์นี้):
  - setup_db.py ตอน import สินค้าจาก scraper (คำนวณให้ทุกแถวที่ import)
  - backfill_brands.py อัปเดตข้อมูลเดิมในตารางครั้งเดียว

วิธี: ตัดคำนำหน้าประเภทสินค้า เช่น "VGA (การ์ดแสดงผล)" ออก แล้ว
  1) คำแรก (หรือ 2 คำแรก เช่น "COOLER MASTER") ตรงกับรายชื่อแบรนด์ -> ใช้เลย (รวมแบรนด์ที่เป็นคำทั่วไป)
  2) ไม่ตรง -> หาแบรนด์ที่เป็นคำเต็มที่ไหนก็ได้ในชื่อ (ก่อน " - ") เอาตัวซ้ายสุด แต่ข้ามแบรนด์ที่เป็นคำทั่วไป
หาไม่เจอ -> "Unknown" (หน้าเว็บแสดง "ไม่ระบุแบรนด์")
"""

import re

UNKNOWN = "Unknown"

# แบรนด์ที่รู้จัก = แบรนด์ที่ร้าน Advice/Banana ระบุไว้ใน DB + แบรนด์ที่พบเป็นคำแรกในชื่อสินค้า JIB (เขียนตามที่ใช้แสดง)
KNOWN = [
    # ---- จาก DB (Advice/Banana) ----
    "ACER", "ACS", "ADATA", "AEROCOOL", "AFOX", "AFTERSHOKZ", "AJAZZ", "AMD", "ANITECH", "ANKER", "ANTEC", "AOC",
    "APACER", "ARCTIC", "ASROCK", "ASUS", "AUKEY", "AULA", "BAMBU LAB", "BASEUS", "BAZIC", "BEATS", "BELKIN", "BENQ",
    "BE QUIET", "BETENO", "BEYERDYNAMIC", "BIOSTAR", "BLACKBERRY", "BLUE BOX", "BOSE", "BOWERS & WILKINS", "BROTHER",
    "B&W", "CANON", "CHEERDOTS", "CIPHER LAB", "CLEER", "COLORFUL", "COMMY", "COOLER MASTER", "CORSAIR", "CREALITY",
    "CREATIVE", "DAHUA", "DEEPCOOL", "DEFUNC", "DELI", "DELL", "DTECH", "EGA", "EINAREX", "ELOOP", "ENERGEA",
    "EPSON", "FANTECH", "FUJIFILM", "FYNX", "GALAX", "GAMEMAX", "GCONIC", "GIGABYTE", "G.SKILL", "HAVIT",
    "HIKSEMI", "HONEYWELL", "HP", "HPRT", "HUAWEI", "HUNTKEY", "HYNIX", "HYPERX", "HYTE", "ID-COOLING", "IMIN", "IMOO",
    "INNO3D", "INTEK", "INTEL", "ITSONAS", "JBL", "JLAB", "JONSBO", "JOYROOM", "KINGBANK", "KINGSTON", "KLEVV",
    "LEADTEK", "LENOVO", "LEXAR", "LEXMARK", "LG", "LOGITECH", "LONGWELL", "MAGICTECH", "MARSHALL", "MATICA",
    "MICROSOFT", "MOFII", "MONTECH", "MSI", "NUBWO", "NVIDIA", "NZXT", "OCYPUS", "OKER", "OKI", "OLESSON",
    "ONIKUMA", "OPPO", "ORSEN", "PADMATE", "PALIT", "PANTUM", "PHILIPS", "PISEN", "POWER COLOR", "QPLUS", "RAPOO",
    "RAZER", "REALME", "REMAX", "RICOH", "ROCKETEK", "SAMSUNG", "SAPPHIRE", "SEGOTEP", "SENNHEISER", "SHOKZ", "SIGNO",
    "SILVERSTONE", "SKULLCANDY", "SONY", "SOUNDCORE", "SUDIO", "SVOA", "TAZATA", "TECHPRO", "T-FORCE", "THERMALTAKE",
    "THREEBOY", "TIMEKETTLE", "TRANSCEND", "TRYX", "TSC", "TSUNAMI", "UGREEN", "UVOLT", "VENTION", "VIAIM",
    "VIEWSONIC", "VIKINGS", "VOLTME", "VPOS", "WEKOME", "WJCOOLMAN", "XIAOMI", "XIGMATEK", "XPRINTER", "YEALINK",
    "ZALMAN", "ZEBRA", "ZIRCON", "ZOTAC",
    # ---- แบรนด์ที่พบในชื่อสินค้า JIB แต่ร้านอื่นไม่มี ----
    "1MORE", "1STPLAYER", "ACOME", "ALIENWARE", "ARROW-X", "AVERMEDIA", "B&O", "CEFLAR", "CHERRY", "COUGAR", "CRUCIAL",
    "D-POWER", "DAREU", "DIVOOM", "EARFUN", "EDIFIER", "EIZO", "EKONTA", "ELAC", "ERGONOZ", "FIFINE", "FIIO", "FSP",
    "GAMDIAS", "GAMEN", "GAMER STORM", "GENIUS", "GLORIOUS", "GRAVASTAR", "HIFUTURE", "IINVICTOR", "IKARAO", "INNERGIE",
    "IPASON", "JABRA", "KEYCHRON", "KINGMAX", "KREAFUNK", "LIAN LI", "MAONO", "MICROLAB", "MICROPACK", "MISTEL",
    "MYFIRST", "NEOLUTION", "NUPHY", "ORICO", "PNY", "POWERCOLOR", "PROMATE", "PULSAR", "REDMI", "REDRAGON",
    "ROYAL KLUDGE", "S-GEAR", "SAAG", "SARU", "SEAGATE", "SHARP", "SIMGOT", "SKYWORTH", "SNOWSKY", "SOUNDPEATS",
    "STEELSERIES", "SUPER FLOWER", "SYNDOME", "TARGUS", "THERMALRIGHT", "TRONSMART", "TURTLE BEACH", "ULTIMATE EARS",
    "UNITEK", "VEGER", "VEXXO", "VICTROLA", "VORTEX", "WD", "XPG", "XTRFY", "YOOKIE", "ZOWIE", "PATRIOT", "OCPC",
    "FORMULA V", "ICONN", "ROBOT", "HOSHI", "ADDLINK", "NANO", "ADV", "DRAGON",
    # ---- แบรนด์ที่เป็นคำทั่วไป (เชื่อเฉพาะต้นชื่อ ดู AMBIGUOUS) ----
    "BETTER", "ELEMENT", "FOX", "HANA", "MAG", "MAXX", "MELON", "MONDO", "MONSTER", "NEXT", "NOVORA", "SCR", "SMILE",
    "SOUL", "SURFACE", "VT", "WHY",
]

# แบรนด์ที่เป็นคำทั่วไป/สั้น — เชื่อเฉพาะเมื่ออยู่ต้นชื่อ ("MOUSE (เมาส์) NEXT ...") ไม่ค้นกลางชื่อ
AMBIGUOUS = {
    "BETTER", "ELEMENT", "FOX", "HANA", "MAG", "MAXX", "MELON", "MONDO", "MONSTER", "NEXT", "NOVORA", "SCR", "SMILE",
    "SOUL", "SURFACE", "VT", "WHY", "ARCTIC", "CREATIVE", "TSUNAMI", "COLORFUL", "BLUE BOX", "SHARP", "VORTEX", "PULSAR",
    "SAAG", "ELAC", "ULTIMATE EARS", "MI", "WD", "LG", "HP", "ROBOT", "NANO", "ADV",
}

# สะกดต่าง/สะกดผิดในชื่อสินค้า -> ชื่อที่ใช้แสดง
ALIASES = {
    "TRGUS": "TARGUS", "THERMALTAK": "THERMALTAKE", "MI": "XIAOMI", "BOWERS &": "BOWERS & WILKINS",
    "WESTERN DIGITAL": "WD", "ARROW X": "ARROW-X", "TRIDENT Z5": "G.SKILL", "COOLER MWE": "COOLER MASTER",
    "NOTEPAL": "COOLER MASTER",
}

# คอมประกอบของร้านเอง ("COMPUTER SET JIB MARU-...", "Computer Set intel #i428") — ไม่มีแบรนด์ (intel/AMD คือแพลตฟอร์ม)
_COMPUTER_SET = re.compile(r"computer\s+set", re.IGNORECASE)
# "VGA (การ์ดแสดงผล) " — คำนำหน้าประเภทสินค้าของ JIB (วงเล็บมีภาษาไทย)
_TYPE_PREFIX = re.compile(r"^[^(]*\([^)฀-๿]*[฀-๿][^)]*\)\s*")


def _word_pattern(word):
    # คำเต็ม: ไม่ติดตัวอักษร/ตัวเลขทั้งหน้าและหลัง ("REDRAGON" ไม่นับเป็น "DRAGON")
    return re.compile(r"(?<![^\W_])" + re.escape(word) + r"(?![^\W_])", re.IGNORECASE)


# เรียงจากยาวไปสั้น — "COOLER MASTER" ต้องถูกลองก่อน "COOLER"
_ENTRIES = sorted(
    [(word, word) for word in KNOWN] + list(ALIASES.items()),
    key=lambda e: len(e[0]), reverse=True,
)
_COMPILED = [(word, brand, _word_pattern(word)) for word, brand in _ENTRIES]


def _before_spaced_dash(text):
    """ข้อความก่อน " - " ตัวแรก (ช่องว่างกี่ตัวก็ได้รอบขีด) — ส่วนหลังมักเป็นสเปก/สี
    ("PATRIOT VIPER VENOM DDR5 - AMD EXPO INTEL XMP") ไม่ใช่แบรนด์
    เดินผ่านข้อความรอบเดียว แทน regex r"\\s+-\\s+.*$" ที่ต้องย้อนลองทุกตำแหน่งในช่องว่างยาว ๆ"""
    for j in range(1, len(text) - 1):
        if text[j] == "-" and text[j - 1].isspace() and text[j + 1].isspace():
            start = j - 1
            while start > 0 and text[start - 1].isspace():
                start -= 1
            return text[:start]
    return text


def is_known(brand):
    return bool(brand) and bool(str(brand).strip()) and str(brand).strip().lower() != UNKNOWN.lower()


def from_name(product_name):
    """หาแบรนด์จากชื่อสินค้า ไม่เจอ = None"""
    if not product_name or not str(product_name).strip():
        return None
    name = str(product_name)
    if _COMPUTER_SET.search(name):
        return None
    rest = _TYPE_PREFIX.sub("", name, count=1).strip()
    # 1) ต้นชื่อ (หลังตัดประเภทสินค้า)
    for _, brand, pattern in _COMPILED:
        m = pattern.search(rest)
        if m and m.start() == 0:
            return brand
    # 2) ที่ไหนก็ได้ (ก่อน " - ") ตัวซ้ายสุด ไม่รวมคำทั่วไป; ตำแหน่งเท่ากันได้คำที่ยาวกว่า (ลองก่อน)
    head = _before_spaced_dash(rest)
    best, best_at = None, None
    for word, brand, pattern in _COMPILED:
        if word.upper() in AMBIGUOUS:
            continue
        m = pattern.search(head)
        if m and (best_at is None or m.start() < best_at):
            best, best_at = brand, m.start()
    return best


def display_brand(brand, product_name):
    """แบรนด์ที่ใช้แสดง/กรอง: แบรนด์ที่ร้านระบุ > แบรนด์จากชื่อสินค้า > "Unknown" """
    if is_known(brand):
        return str(brand).strip()
    return from_name(product_name) or UNKNOWN
