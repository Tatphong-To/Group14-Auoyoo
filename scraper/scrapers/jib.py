from playwright.sync_api import sync_playwright
import time
import pandas as pd
import os
from datetime import datetime
from pathlib import Path


# =========================================================
# JIB Categories
# =========================================================

categories = {

    "Notebook":
        "https://www.jib.co.th/web/product/product_list/1/24",

    "Computer Set":
        "https://www.jib.co.th/web/product/product_list/1/1400",

    "Computer Hardware":
        "https://www.jib.co.th/web/product/product_list/1/42",

    "Monitor":
        "https://www.jib.co.th/web/product/product_list/1/58",

    "Printer":
        "https://www.jib.co.th/web/product/product_list/2/275",

    "Keyboard Mouse":
        "https://www.jib.co.th/web/product/product_list/1/1419",

    "Headset":
        "https://www.jib.co.th/web/product/product_list/1/1420"
}


# =========================================================
# Excel
# =========================================================

BASE_DIR = Path(__file__).resolve().parent.parent

RAW_DIR = BASE_DIR / "data" / "raw"

RAW_DIR.mkdir(
    parents=True,
    exist_ok=True
)

file_name = RAW_DIR / "jib_products.xlsx"


# =========================================================
# Start Playwright
# =========================================================

with sync_playwright() as p:

    browser = p.chromium.launch(
        headless=True
    )

    page = browser.new_page(
        viewport={
            "width": 1920,
            "height": 1080
        }
    )

    all_data = []


    # =====================================================
    # วน Category
    # =====================================================

    for category, base_url in categories.items():

        print("\n")
        print("=" * 70)
        print(f"กำลัง Scrape: {category}")
        print(f"URL: {base_url}")
        print("=" * 70)


        # JIB ใช้ offset
        # หน้าแรก = ไม่มี offset
        # หน้าที่ 2 = /100
        # หน้าที่ 3 = /200
        # ...

        offset = 0


        while True:

            # =================================================
            # สร้าง URL
            # =================================================

            if offset == 0:

                url = base_url

            else:

                url = f"{base_url}/{offset}"


            print("\n")
            print(f"กำลังเปิด: {url}")


            # =================================================
            # เปิดหน้า
            # =================================================

            try:

                page.goto(
                    url,
                    wait_until="domcontentloaded",
                    timeout=60000
                )

            except Exception as e:

                print(
                    f"เปิดหน้าไม่สำเร็จ: {e}"
                )

                break


            # =================================================
            # รอ Product Card
            # =================================================

            try:

                page.wait_for_selector(
                    ".divboxpro",
                    timeout=30000
                )

            except:

                print(
                    "ไม่พบ Product Card"
                )

                print(
                    "จบหมวดนี้"
                )

                break


            # =================================================
            # หา Product
            # =================================================

            products = page.locator(
                ".divboxpro"
            )


            product_count = products.count()


            print(
                f"พบสินค้า: {product_count} รายการ"
            )


            # =================================================
            # ถ้าไม่มีสินค้า
            # =================================================

            if product_count == 0:

                print(
                    "ไม่มีสินค้าในหน้านี้"
                )

                break


            # =================================================
            # เวลา Scraping
            # =================================================

            scrape_datetime = datetime.now().strftime(
                "%Y-%m-%d %H:%M:%S"
            )


            # =================================================
            # เก็บข้อมูลสินค้า
            # =================================================

            for i in range(product_count):

                try:

                    product = products.nth(i)


                    # =========================================
                    # Product Name
                    # =========================================

                    try:

                        name = product.locator(
                            ".promo_name"
                        ).inner_text().strip()

                    except:

                        name = ""


                    # =========================================
                    # Brand
                    # =========================================
                    #
                    # JIB ไม่มี Brand element แยก
                    # จะทำ cleansing ภายหลัง
                    #

                    brand = ""


                    # =========================================
                    # Specification
                    # =========================================

                    try:

                        spec = product.locator(
                            ".description"
                        ).inner_text().strip()

                    except:

                        spec = ""


                    # =========================================
                    # Price
                    # =========================================
                    #
                    # price_total = ราคาขายจริง
                    #

                    try:

                        price = product.locator(
                            ".price_total"
                        ).inner_text().strip()

                    except:

                        # ถ้าไม่มีราคาลด
                        # ใช้ราคาปกติแทน

                        try:

                            price = product.locator(
                                ".price"
                            ).inner_text().strip()

                        except:

                            price = ""


                    # =========================================
                    # Product URL
                    # =========================================

                    try:

                        url_element = product.locator(
                            'a[href*="/web/product/readProduct/"]'
                        ).first


                        product_url = (
                            url_element
                            .get_attribute("href")
                        )


                        if product_url:

                            if product_url.startswith("/"):

                                product_url = (
                                    "https://www.jib.co.th"
                                    + product_url
                                )

                    except:

                        product_url = ""


                    # =========================================
                    # Image
                    # =========================================

                    try:

                        image = product.locator(
                            "img.imgpspecial"
                        ).first.get_attribute(
                            "src"
                        )


                        if image:

                            if image.startswith("/"):

                                image = (
                                    "https://www.jib.co.th"
                                    + image
                                )

                    except:

                        image = ""


                    # =========================================
                    # เพิ่มข้อมูล
                    # =========================================

                    all_data.append({

                        "Source": "JIB",

                        "Category": category,

                        "Brand": brand,

                        "Product Name": name,

                        "Specification": spec,

                        "Price": price,

                        "URL": product_url,

                        "Image": image,

                        "Scrape DateTime":
                            scrape_datetime

                    })


                    print(
                        f"{i + 1}/{product_count} : {name}"
                    )


                except Exception as e:

                    print(
                        f"อ่านสินค้าไม่ได้ "
                        f"{i}: {e}"
                    )


            # =================================================
            # ไปหน้าถัดไป
            # =================================================

            offset += 100


            # =================================================
            # ป้องกัน Request เร็วเกินไป
            # =================================================

            time.sleep(2)


        print("\n")
        print(
            f"เสร็จสิ้นหมวด: {category}"
        )


    # =====================================================
    # ปิด Browser
    # =====================================================

    browser.close()


# =========================================================
# DataFrame
# =========================================================

new_df = pd.DataFrame(
    all_data
)


print("\n")
print("=" * 70)
print("สรุปข้อมูล JIB")
print("=" * 70)


print(
    f"ข้อมูลที่ Scrape ได้ทั้งหมด: "
    f"{len(new_df)} รายการ"
)


# =========================================================
# ไม่มีข้อมูล
# =========================================================

if new_df.empty:

    print(
        "ไม่พบข้อมูลสินค้า"
    )

    input(
        "\nกด Enter เพื่อปิด..."
    )

    exit()


# =========================================================
# Duplicate ในรอบปัจจุบัน
# =========================================================

print(
    "\nกำลังตรวจสอบข้อมูลซ้ำในรอบนี้..."
)


before_duplicate = len(new_df)


# =========================================================
# Unique Key
# =========================================================

new_df["Unique Key"] = new_df["URL"]


# ถ้า URL ไม่มี
# ใช้ Product Name

new_df.loc[
    new_df["Unique Key"].isna()
    | (new_df["Unique Key"] == ""),
    "Unique Key"
] = new_df["Product Name"]


# =========================================================
# ลบ Duplicate
# เก็บข้อมูลล่าสุด
# =========================================================

new_df = new_df.drop_duplicates(
    subset=["Unique Key"],
    keep="last"
)


after_duplicate = len(new_df)


print(
    f"ข้อมูลซ้ำในรอบนี้: "
    f"{before_duplicate - after_duplicate} รายการ"
)


# =========================================================
# อ่าน Excel เดิม
# =========================================================

if os.path.exists(file_name):

    print(
        "\nพบไฟล์ JIB เดิม"
    )


    old_df = pd.read_excel(
        file_name
    )


    print(
        f"ข้อมูลเดิม: "
        f"{len(old_df)} รายการ"
    )


    # =====================================================
    # Unique Key ข้อมูลเก่า
    # =====================================================

    old_df["Unique Key"] = old_df["URL"]


    old_df.loc[
        old_df["Unique Key"].isna()
        | (old_df["Unique Key"] == ""),
        "Unique Key"
    ] = old_df["Product Name"]


    # =====================================================
    # รวมเก่า + ใหม่
    # =====================================================

    combined_df = pd.concat(
        [
            old_df,
            new_df
        ],
        ignore_index=True
    )


    # =====================================================
    # ลบ Duplicate
    # =====================================================

    before_update = len(combined_df)


    combined_df = combined_df.drop_duplicates(
        subset=["Unique Key"],
        keep="last"
    )


    after_update = len(combined_df)


    print(
        f"ข้อมูลเดิมที่ถูกแทนที่: "
        f"{before_update - after_update} รายการ"
    )


else:

    print(
        "\nไม่พบไฟล์ JIB เดิม"
    )

    print(
        "กำลังสร้างไฟล์ใหม่"
    )


    combined_df = new_df


# =========================================================
# ลบ Unique Key
# =========================================================

combined_df = combined_df.drop(
    columns=["Unique Key"],
    errors="ignore"
)


# =========================================================
# บันทึก Excel
# =========================================================

combined_df.to_excel(
    file_name,
    index=False
)


# =========================================================
# สรุป
# =========================================================

print("\n")
print("=" * 70)

print(
    f"บันทึกไฟล์ {file_name} เรียบร้อย"
)

print(
    f"จำนวนสินค้าทั้งหมด: "
    f"{len(combined_df)} รายการ"
)

print("=" * 70)


# =========================================================
# สรุปแต่ละ Category
# =========================================================

print(
    "\nจำนวนสินค้าแยกตามหมวด:"
)


category_summary = (
    combined_df["Category"]
    .value_counts()
)


for category, count in category_summary.items():

    print(
        f"- {category}: "
        f"{count} รายการ"
    )


input(
    "\nกด Enter เพื่อปิด..."
)