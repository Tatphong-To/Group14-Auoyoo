import re


# =========================================================
# TARGET CATEGORIES
# =========================================================

TARGET_CATEGORIES = [
    "Notebook",
    "Computer / PC",
    "Computer Hardware",
    "Monitor",
    "Printer",
    "Headphone",
    "Keyboard",
    "Mouse",
    "Mouse Pad",
    "Computer Set",
    "Speaker",
    "Accessories",
]


# =========================================================
# TEXT NORMALIZATION
# =========================================================

def normalize_text(text):
    if text is None:
        return ""

    text = str(text).lower().strip()

    # Normalize separators
    text = re.sub(r"[-_/|,+().]", " ", text)

    # Remove extra spaces
    text = re.sub(r"\s+", " ", text)

    return text


def contains_keyword(text, keywords):
    return any(keyword in text for keyword in keywords)


def contains_word(text, words):
    """
    Word-boundary match, for short/ambiguous keywords where plain substring
    matching risks false positives -- e.g. bare "ram" would also match
    inside "gram" (LG GRAM notebook), "framework", "programming", etc.
    """
    return any(re.search(rf"\b{re.escape(w)}\b", text) for w in words)


# =========================================================
# REMOVE / EXCLUDE
# =========================================================

EXCLUDE_KEYWORDS = [

    # -----------------------------------------------------
    # Smartphone / Tablet
    # -----------------------------------------------------

    "smartphone",
    "mobile phone",
    "iphone",
    "ipad",
    "android phone",
    "tablet pc",

    "สมาร์ทโฟน",
    "โทรศัพท์มือถือ",
    "มือถือ",
    "แท็บเล็ต",
    "แทปเล็ต",

    # -----------------------------------------------------
    # Mobile / Tablet cases
    # -----------------------------------------------------

    "phone case",
    "mobile case",
    "iphone case",
    "ipad case",
    "tablet case",
    "tablet cover",
    "phone cover",

    "เคสมือถือ",
    "เคสโทรศัพท์",
    "เคสไอโฟน",
    "เคสแท็บเล็ต",

    # -----------------------------------------------------
    # Screen protection
    # -----------------------------------------------------

    "screen protector",
    "tempered glass",
    "protective glass",
    "privacy glass",
    "screen film",

    "ฟิล์ม",
    "ฟิล์มกระจก",
    "ฟิล์มกันรอย",
    "กระจกกันรอย",

    # -----------------------------------------------------
    # Notebook bags / cases / sleeves
    # -----------------------------------------------------

    "notebook sleeve",
    "laptop sleeve",
    "notebook bag",
    "laptop bag",
    "notebook case",
    "laptop case",
    "notebook cover",
    "laptop cover",

    "notebook backpack",
    "laptop backpack",

    "กระเป๋าโน๊ตบุ๊ค",
    "กระเป๋าโน้ตบุ๊ค",
    "กระเป๋าโนตบุ๊ค",
    "ซองโน๊ตบุ๊ค",
    "ซองโน้ตบุ๊ค",
    "กระเป๋าแล็ปท็อป",

    # -----------------------------------------------------
    # Printer consumables
    # -----------------------------------------------------

    "printer ink",
    "ink cartridge",
    "toner cartridge",
    "toner",
    "cartridge",

    "หมึกพิมพ์",
    "หมึกเครื่องปริ้น",
    "หมึกปริ้น",
    "ตลับหมึก",
    "โทนเนอร์",

    # -----------------------------------------------------
    # 3D Printer consumables
    # -----------------------------------------------------

    "3d printer filament",
    "pla filament",
    "abs filament",
    "petg filament",
    "filament 1kg",

    "เส้นพลาสติก 3d",
    "เส้นพลาสติกสำหรับเครื่องพิมพ์สามมิติ",

    # -----------------------------------------------------
    # Products outside our target categories
    # -----------------------------------------------------

    "barcode scanner",
    "barcode reader",
    "cash drawer",

    "เครื่องสแกนบาร์โค้ด",
    "เครื่องอ่านบาร์โค้ด",
    "ลิ้นชักเก็บเงิน",

    "microphone",
    "ไมโครโฟน",

    "webcam",
    "web camera",
    "เว็บแคม",

    "wacom tablet",
    "wacom intuos",
    "wacom one",
    "pen tablet",
    "drawing tablet",

    "stylus pen",
    "active stylus",
    "ปากกาสไตลัส",

    "laptop stand",
    "notebook stand",
    "laptop holder",
    "notebook holder",

    "monitor arm",
    "monitor stand",
    "monitor mount",
    "monitor bracket",

    "ขาตั้งจอ",
    "แขนจับจอ",
    "แขนจับมอนิเตอร์",

    "lcd panel",
    "จอแอลซีดี",
]

EXCLUDE_WORD_KEYWORDS = [
    "case",
    "เคส",
]

COMPUTER_SET_KEYWORDS = [
    "computer set",
    "pc set",
    "desktop set",
    "computer bundle",
    "desktop bundle",

    "ชุดคอมพิวเตอร์",
    "คอมพิวเตอร์เซ็ต",
    "คอมพิวเตอร์ชุด",
]

MOUSE_PAD_KEYWORDS = [
    "mouse pad",
    "mousepad",
    "gaming mouse pad",
    "extended mouse pad",

    "desk mat",
    "deskmat",
    "desk pad",

    "เมาส์แพด",
    "เม้าส์แพด",
    "แผ่นรองเมาส์",
    "แผ่นรองเม้าส์",
]

MOUSE_KEYWORDS = [
    "gaming mouse",
    "wireless mouse",
    "optical mouse",
    "bluetooth mouse",
    "mouse",

    "เมาส์",
    "เม้าส์",
]

KEYBOARD_KEYWORDS = [
    "gaming keyboard",
    "mechanical keyboard",
    "wireless keyboard",
    "bluetooth keyboard",
    "keyboard",
    "numpad",
    "num pad",
    "keypad",

    "คีย์บอร์ด",
    "แป้นพิมพ์",
    "แป้นตัวเลข",
]

HEADPHONE_KEYWORDS = [
    "gaming headset",
    "gaming headphone",
    "wireless headset",
    "wireless headphone",
    "bluetooth headset",
    "bluetooth headphone",

    "headphones",
    "headphone",
    "headset",

    "earphone",
    "earphones",
    "earbuds",

    "หูฟัง",
    "เฮดเซ็ต",
    "เฮดโฟน",
    "เอียร์โฟน",
    "เอียร์บัด",
]

SPEAKER_KEYWORDS = [
    "bluetooth speaker",
    "portable speaker",
    "gaming speaker",

    "soundbar",
    "sound bar",

    "speaker",
    "speakers",

    "ลำโพง",
]

MONITOR_KEYWORDS = [
    "gaming monitor",
    "computer monitor",
    "lcd monitor",
    "led monitor",

    "monitor",

    "จอมอนิเตอร์",
    "จอคอม",
    "จอภาพ",
    "มอนิเตอร์",
]

PRINTER_KEYWORDS = [
    "laser printer",
    "inkjet printer",
    "multifunction printer",
    "all in one printer",
    "printer scanner",

    "printer",
    "printing",
    "ink tank",
    "แท็งค์หมึก",

    "เครื่องพิมพ์",
    "ปริ้นเตอร์",
    "พรินเตอร์",
    "เครื่องปริ้น",
    "เครื่องปริ้นท์",
    "เครื่องปริ๊น",
]

ACCESSORIES_KEYWORDS = [

    # -----------------------------------------------------
    # Cable
    # -----------------------------------------------------

    "usb cable",
    "usb c cable",
    "type c cable",

    "hdmi cable",
    "displayport cable",
    "display port cable",
    "dp cable",

    "vga cable",
    "dvi cable",

    "lan cable",
    "ethernet cable",
    "network cable",

    "สาย usb",
    "สายชาร์จ",
    "สาย hdmi",
    "สาย displayport",

    # -----------------------------------------------------
    # Adapter
    # -----------------------------------------------------

    "usb adapter",
    "usb c adapter",
    "type c adapter",

    "power adapter",
    "ac adapter",

    "display adapter",
    "hdmi adapter",

    "wifi adapter",
    "wireless adapter",
    "bluetooth adapter",

    "adapter",

    "อะแดปเตอร์",
    "แอดปเตอร์",
    "notebook adapter",
    "laptop adapter",
    "notebook charger",
    "laptop charger",

    # -----------------------------------------------------
    # Charger
    # -----------------------------------------------------

    "usb charger",
    "wall charger",
    "travel charger",
    "charger",

    "ที่ชาร์จ",
    "อุปกรณ์ชาร์จ",

    # -----------------------------------------------------
    # Power Bank
    # -----------------------------------------------------

    "power bank",
    "powerbank",

    "พาวเวอร์แบงค์",
    "พาวเวอร์แบงก์",

    # -----------------------------------------------------
    # USB Hub
    # -----------------------------------------------------

    "usb hub",
    "type c hub",
    "usb c hub",
    "hub usb",

    # -----------------------------------------------------
    # Card Reader
    # -----------------------------------------------------

    "card reader",
    "memory card reader",

    "เครื่องอ่านการ์ด",

    # -----------------------------------------------------
    # USB Receiver
    # -----------------------------------------------------

    "usb receiver",
    "wireless receiver",
    "nano receiver",

    # -----------------------------------------------------
    # Docking Station
    # -----------------------------------------------------

    "docking station",
    "dock station",
    "usb dock",
    "usb docking",
]

NOTEBOOK_ACCESSORY_OVERRIDE_KEYWORDS = [
    "notebook adapter",
    "laptop adapter",
    "notebook charger",
    "laptop charger",
]

NOTEBOOK_KEYWORDS = [
    "gaming laptop",
    "business laptop",

    "notebook",
    "laptop",

    "โน๊ตบุ๊ค",
    "โน้ตบุ๊ค",
    "โนตบุ๊ค",
    "แล็ปท็อป",
    "แล็ปทอป",
]

COMPUTER_HARDWARE_KEYWORDS = [

    # -----------------------------------------------------
    # CPU
    # -----------------------------------------------------

    "cpu",
    "processor",

    "intel core",
    "intel xeon",
    "amd ryzen",
    "amd threadripper",

    # -----------------------------------------------------
    # GPU
    # -----------------------------------------------------

    "gpu",
    "graphics card",
    "graphic card",
    "video card",

    "geforce",
    "rtx",
    "gtx",
    "radeon",
    "radeon rx",

    "rx 5",
    "rx 6",
    "rx 7",

    "intel arc",

    "การ์ดจอ",
    "กราฟิกการ์ด",



    "memory module",

    "ddr3",
    "ddr4",
    "ddr5",

    "sodimm",
    "udimm",

    "หน่วยความจำ",
    "แรม",

    # -----------------------------------------------------
    # Storage
    # -----------------------------------------------------

    "ssd",
    "nvme",
    "m.2",

    "hard disk",
    "hard drive",
    "hdd",

    "ฮาร์ดดิสก์",
    "ฮาร์ดไดรฟ์",

    # -----------------------------------------------------
    # Motherboard
    # -----------------------------------------------------

    "motherboard",
    "mainboard",

    "เมนบอร์ด",

    # -----------------------------------------------------
    # PSU
    # -----------------------------------------------------

    "power supply",
    "power supplies",
    "psu",

    "เพาเวอร์ซัพพลาย",
    "พาวเวอร์ซัพพลาย",

    # -----------------------------------------------------
    # Cooling
    # -----------------------------------------------------

    "cpu cooler",
    "cpu cooling",
    "liquid cooling",
    "water cooling",
    "aio cooler",
    "heatsink",

    "ฮีตซิงก์",

    # -----------------------------------------------------
    # UPS / power backup
    # -----------------------------------------------------

    "เครื่องสำรองไฟ",

    # -----------------------------------------------------
    # Sound card (belongs here, NOT in Computer Set)
    # -----------------------------------------------------

    "sound card",
    "audio card",
    "ซาวด์การ์ด",
    "การ์ดเสียง",
]

COMPUTER_HARDWARE_WORD_KEYWORDS = [
    "ram",
    "ups",
]

COMPUTER_KEYWORDS = [
    "desktop computer",
    "desktop pc",
    "desktop",
    "pc computer",
    "personal computer",

    "คอมพิวเตอร์ตั้งโต๊ะ",
    "คอมพิวเตอร์",
]

# ประเภทสินค้าที่ขึ้นต้นชื่อ ("HEADSET (หูฟัง) ...", "Monitor (จอมอนิเตอร์) ...", "NOTEBOOK 2 IN 1 ...")
# ชนะคำอื่นในชื่อ/สเปก — เดิมหูฟังที่สเปกมีคำว่า speaker ไปอยู่หมวดลำโพง, จอที่มีลำโพงในตัวไปอยู่ลำโพง,
# Surface 2-in-1 ("แยกคีย์บอร์ด") ไปอยู่คีย์บอร์ด (database/migrations/015 แก้ข้อมูลเดิม)
# เรียงคำยาวก่อน; ไม่ใส่ mouse/keyboard เพราะชื่อสินค้าชุด ("MOUSE WIRELESS + MOUSE PAD") ต้องใช้กฎเดิม
LEADING_TYPE_RULES = [
    ("Headphone", [
        "true wireless", "gaming headset", "gaming headphone", "wireless headset", "wireless headphones",
        "wireless headphone", "bluetooth headset", "bluetooth headphone", "headset", "headphones", "headphone",
        "earphones", "earphone", "earbuds", "หูฟัง",
    ]),
    ("Monitor", ["gaming monitor", "monitor", "จอมอนิเตอร์", "จอคอม"]),
    ("Notebook", ["notebook", "laptop", "โน๊ตบุ๊ค", "โน้ตบุ๊ค", "โน้ตบุ๊ก", "โนตบุ๊ค"]),
]


def leading_type(name):
    """หมวดจากคำที่ขึ้นต้นชื่อสินค้า (name ผ่าน normalize_text แล้ว) ไม่ตรงกฎ = None"""
    for category, prefixes in LEADING_TYPE_RULES:
        for prefix in prefixes:
            if name == prefix or name.startswith(prefix + " ") or (not prefix.isascii() and name.startswith(prefix)):
                return category
    return None


PC_CASE_INDICATOR_KEYWORDS = [
    "atx", "micro-atx", "micro atx", "m-atx", "e-atx", "eatx",
    "itx", "mini-itx", "mini itx", "mid tower", "full tower", "cabinet",
]

SOURCE_CATEGORY_MAP = {

    "Notebook": "Notebook",

    "Computer Set": "Computer Set",

    "Monitor": "Monitor",

    "Printer": "Printer",

    "Computer / PC": "Computer / PC",

}

SOURCE_CATEGORY_MAP_NORMALIZED = {
    normalize_text(k): v for k, v in SOURCE_CATEGORY_MAP.items()
}


# =========================================================
# CLASSIFICATION
# =========================================================

def classify_category(
    product_name,
    specification="",
    source_category=""
):
    """
    Re-classify product using:

        Product Name
        Specification
        Source Category (fallback)

    Returns:
        Target category
        None = REMOVE
    """

    name = normalize_text(product_name)
    spec = normalize_text(specification)
    source = normalize_text(source_category)

    text = f"{name} {spec}".strip()

    if not text:
        return None
    
    is_standalone_mic = "microphone" in name and not contains_keyword(name, HEADPHONE_KEYWORDS)

    if (
        contains_keyword(name, [k for k in EXCLUDE_KEYWORDS if k != "microphone"])
        or contains_word(name, EXCLUDE_WORD_KEYWORDS)
        or is_standalone_mic
    ):
        return None

    if contains_keyword(text, COMPUTER_SET_KEYWORDS):
        return "Computer Set"

    # อะแดปเตอร์/ที่ชาร์จโน้ตบุ๊ก ("NOTEBOOK ADAPTER (...)") ขึ้นต้นด้วย notebook แต่เป็นอุปกรณ์เสริม
    if contains_keyword(name, NOTEBOOK_ACCESSORY_OVERRIDE_KEYWORDS):
        return "Accessories"

    # ประเภทที่ขึ้นต้นชื่อชนะคำอื่น (ดู LEADING_TYPE_RULES)
    lead = leading_type(name)
    if lead:
        return lead

    if contains_keyword(text, MOUSE_PAD_KEYWORDS):
        return "Mouse Pad"

    if contains_keyword(text, SPEAKER_KEYWORDS):
        return "Speaker"

    if contains_keyword(text, HEADPHONE_KEYWORDS):
        return "Headphone"

    if contains_keyword(text, KEYBOARD_KEYWORDS):
        return "Keyboard"

    if contains_keyword(text, MOUSE_KEYWORDS):
        return "Mouse"

    if contains_keyword(text, MONITOR_KEYWORDS):
        return "Monitor"

    if contains_keyword(text, PRINTER_KEYWORDS):
        return "Printer"

    if contains_keyword(text, NOTEBOOK_ACCESSORY_OVERRIDE_KEYWORDS):
        return "Accessories"

    if contains_keyword(text, NOTEBOOK_KEYWORDS):
        return "Notebook"

    if contains_keyword(text, COMPUTER_HARDWARE_KEYWORDS) or contains_word(text, COMPUTER_HARDWARE_WORD_KEYWORDS):
        return "Computer Hardware"

    if contains_keyword(text, COMPUTER_KEYWORDS):
        return "Computer / PC"

    if contains_keyword(text, ACCESSORIES_KEYWORDS):
        return "Accessories"

    for key_norm, fallback_category in SOURCE_CATEGORY_MAP_NORMALIZED.items():
        if key_norm and key_norm in source:

            # IMPORTANT:
            # Only use fallback if no obvious exclusion
            # was detected above.

            return fallback_category

    return None


# =========================================================
# KEEP / REMOVE
# =========================================================

def should_keep(
    product_name,
    specification="",
    source_category=""
):
    category = classify_category(
        product_name,
        specification,
        source_category
    )

    return category is not None


# =========================================================
# TEST
# =========================================================

if __name__ == "__main__":

    test_products = [
        ("Logitech G102 Gaming Mouse", "", ""),
        ("Razer Gaming Mouse Pad", "", ""),
        ("ASUS Vivobook 15 Notebook", "", ""),
        ("Microsoft Surface USB-C Travel Charger", "", ""),
        ("Notebook Sleeve Bag", "", ""),
        ("Kingston DDR5 RAM", "", ""),
        ("ASUS GeForce RTX 4060", "", ""),
        ("JBL Bluetooth Speaker", "", ""),
        ("Samsung 24 inch Monitor", "", ""),
        ("Monitor Arm Stand", "", ""),
        ("HP Laser Printer", "", ""),
        ("Barcode Scanner", "", ""),
        ("Mechanical Keyboard", "", ""),
        ("USB-C Cable", "", ""),
        ("Power Bank 20000mAh", "", ""),
        ("iPhone 15 Case", "", ""),
        ("iPhone 15", "", ""),
        ("Computer Set Intel Core i5", "", ""),
        ("Desktop PC", "", ""),
        ("Creative Sound Blaster Sound Card", "", ""),
        ("Notebook Charger 65W", "", ""),
        ("LG GRAM Notebook 16Z90S", "", ""),  # must stay Notebook, not Hardware via "gram"~"ram"
        ("BENQ Programming Monitor RD320U", "", ""),  # must stay Monitor, not Hardware via "program"~"ram"
        ("ATX CASE DEEPCOOL CG330", "", ""),
        ("CASE (เคส) COOLER MASTER MB311L", "", ""),
        ("เครื่องสำรองไฟ ZIRCON UPS AX 1000VA", "", ""),
        ("แป้นตัวเลข Anitech Keypad Numeric N185", "", ""),
        ("Suitcase Travel Bag", "", ""),  # must NOT match Computer Hardware via "case"

        # Test Source Category fallback
        ("EPSON M3170 + INK TANK", "", "Printer"),
        ("BROTHER DCP-T230 + INK TANK", "", "Printer"),

        # Test Printer consumable
        ("HP 683 Ink Cartridge", "", "Printer"),

        ("ASUS RTX 5070 Gaming OC", "", ""),
        ("USB Receiver Logitech", "", ""),
        ("USB-C Docking Station", "", ""),
        ("Wacom Intuos Pen Tablet", "", ""),
        ("Bambu Lab PLA Filament", "", ""),
    ]

    print("=" * 80)
    print("CATEGORY CLASSIFICATION V2 TEST (fixed)")
    print("=" * 80)

    for product_name, specification, source_category in test_products:

        category = classify_category(
            product_name,
            specification,
            source_category
        )

        print(
            f"{product_name:<45} -> {category}"
        )