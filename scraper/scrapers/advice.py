from playwright.sync_api import sync_playwright
import time
import pandas as pd
import os
from datetime import datetime
from pathlib import Path


# =========================================================
# รายการหมวดหมู่ที่ต้องการ Scrape
# =========================================================

categories = {

    "Notebook":
        "https://www.advice.co.th/product/notebooks",

    "Printer Scanner Fax":
        "https://www.advice.co.th/product/printer-scanner-fax",

    "Headset":
        "https://www.advice.co.th/product/headset-microphone",

    "Smartphone Tablet Accessories":
        "https://www.advice.co.th/product/smartphone-tablet-accessories",

    "Mouse Pad":
        "https://www.advice.co.th/product/mouse-pads",

    "Keyboard Combo":
        "https://www.advice.co.th/product/keyboard-comboset",

    "Smartphone Tablet":
        "https://www.advice.co.th/product/smartphone-tablet",

    "Computer Set":
        "https://www.advice.co.th/product/comset",

    "Computer Hardware":
        "https://www.advice.co.th/product/computer-hardware"
}

# =========================================================
# ตำแหน่งไฟล์ Raw Data
# =========================================================

BASE_DIR = Path(__file__).resolve().parent.parent

RAW_DIR = BASE_DIR / "data" / "raw"

RAW_DIR.mkdir(
    parents=True,
    exist_ok=True
)

# =========================================================
# ชื่อไฟล์ Excel
# =========================================================

file_name = RAW_DIR / "advice_products.xlsx"

# =========================================================
# เริ่ม Playwright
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


    # =====================================================
    # เก็บข้อมูลทุกหมวด
    # =====================================================

    all_data = []


    # =====================================================
    # วนทีละหมวด
    # =====================================================

    for category, url in categories.items():

        print("\n")
        print("=" * 60)
        print(f"กำลัง Scrape หมวด: {category}")
        print(f"URL: {url}")
        print("=" * 60)


        # =================================================
        # เปิดหน้า
        # =================================================

        try:

            page.goto(
                url,
                wait_until="domcontentloaded",
                timeout=60000
            )

            page.wait_for_selector(
                ".col-product-list",
                timeout=60000
            )

            print("เปิดหน้าเว็บแล้ว")

        except Exception as e:

            print(
                f"เปิดหน้า {category} ไม่สำเร็จ:"
            )

            print(e)

            continue


        # =================================================
        # โหลดสินค้า
        # =================================================

        no_change = 0


        while True:

            products = page.locator(
                ".col-product-list"
            )

            before = products.count()

            print(
                f"สินค้าปัจจุบัน: {before}"
            )


            # ---------------------------------------------
            # หา sentinel
            # ---------------------------------------------

            sentinel = page.locator(
                ".sentinel"
            )


            if sentinel.count() == 0:

                print(
                    "ไม่พบ sentinel"
                )

                break


            # ---------------------------------------------
            # เลื่อนไปหา sentinel
            # ---------------------------------------------

            try:

                sentinel.last.scroll_into_view_if_needed()

            except Exception as e:

                print(
                    "เลื่อน sentinel ไม่สำเร็จ:",
                    e
                )

                break


            # ---------------------------------------------
            # รอสินค้าโหลด
            # ---------------------------------------------

            time.sleep(4)


            # ---------------------------------------------
            # นับสินค้าอีกครั้ง
            # ---------------------------------------------

            products = page.locator(
                ".col-product-list"
            )

            after = products.count()

            print(
                f"หลังโหลด: {after}"
            )


            # ---------------------------------------------
            # ตรวจสอบว่ามีสินค้าเพิ่มหรือไม่
            # ---------------------------------------------

            if after == before:

                no_change += 1

                print(
                    f"ไม่มีสินค้าเพิ่ม "
                    f"({no_change}/5)"
                )

            else:

                no_change = 0


            # ---------------------------------------------
            # ไม่มีสินค้าเพิ่ม 5 รอบ
            # ---------------------------------------------

            if no_change >= 5:

                print(
                    "โหลดครบแล้ว"
                )

                break


        # =================================================
        # จำนวนสินค้าสุดท้าย
        # =================================================

        products = page.locator(
            ".col-product-list"
        )

        total_products = products.count()


        print("\n-------------------------")
        print(
            f"{category}: {total_products} รายการ"
        )
        print("-------------------------")


        # =================================================
        # เวลา Scraping
        # =================================================

        scrape_datetime = datetime.now().strftime(
            "%Y-%m-%d %H:%M:%S"
        )


        # =================================================
        # เก็บข้อมูลสินค้า
        # =================================================

        for i in range(total_products):

            try:

                product = products.nth(i)


                # -----------------------------------------
                # Product Name
                # -----------------------------------------

                try:

                    name = product.locator(
                        ".fn-name"
                    ).inner_text().strip()

                except:

                    name = ""


                # -----------------------------------------
                # Brand
                # -----------------------------------------

                try:

                    brand = product.locator(
                        ".item-brand-name"
                    ).inner_text().strip()

                except:

                    brand = ""


                # -----------------------------------------
                # Specification
                # -----------------------------------------

                try:

                    spec = product.locator(
                        ".item-spec"
                    ).inner_text().strip()

                except:

                    spec = ""


                # -----------------------------------------
                # Price
                # -----------------------------------------

                try:

                    price = product.locator(
                        ".item-price-sale"
                    ).inner_text().strip()

                except:

                    price = ""


                # -----------------------------------------
                # URL
                # -----------------------------------------

                try:

                    product_url = product.locator(
                        ".fn-name"
                    ).get_attribute(
                        "href"
                    )


                    if product_url:

                        if product_url.startswith("/"):

                            product_url = (
                                "https://www.advice.co.th"
                                + product_url
                            )

                except:

                    product_url = ""


                # -----------------------------------------
                # Image
                # -----------------------------------------

                try:

                    image = product.locator(
                        ".img-product"
                    ).get_attribute(
                        "src"
                    )

                except:

                    image = ""


                # -----------------------------------------
                # เพิ่มข้อมูล
                # -----------------------------------------

                all_data.append({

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
                    f"{i + 1}/{total_products} "
                    f": {name}"
                )


            except Exception as e:

                print(
                    f"อ่านสินค้าไม่ได้ "
                    f"{i}: {e}"
                )


        print(
            f"เสร็จสิ้นหมวด {category}"
        )


    # =====================================================
    # ปิด Browser
    # =====================================================

    browser.close()


# =========================================================
# สร้าง DataFrame
# =========================================================

new_df = pd.DataFrame(
    all_data
)


print("\n")
print("=" * 60)
print("สรุปข้อมูลที่ Scrape ได้")
print("=" * 60)

print(
    f"จำนวนข้อมูลทั้งหมด: "
    f"{len(new_df)} รายการ"
)


# =========================================================
# ตรวจสอบ Duplicate ภายในรอบ Scrape
# =========================================================

print("\nกำลังตรวจสอบข้อมูลซ้ำ...")


before_duplicate = len(new_df)


# ใช้ URL เป็น Unique Key

new_df["Unique Key"] = new_df["URL"]


# ถ้า URL ว่าง ให้ใช้ Product Name แทน

new_df.loc[
    new_df["Unique Key"].isna()
    | (new_df["Unique Key"] == ""),
    "Unique Key"
] = new_df["Product Name"]


# ถ้าซ้ำ ให้เอาตัวล่าสุด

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

    print("\nพบไฟล์ Excel เดิม")

    old_df = pd.read_excel(
        file_name
    )


    print(
        f"ข้อมูลเดิม: "
        f"{len(old_df)} รายการ"
    )


    # ---------------------------------------------
    # สร้าง Unique Key ของข้อมูลเก่า
    # ---------------------------------------------

    old_df["Unique Key"] = old_df["URL"]


    old_df.loc[
        old_df["Unique Key"].isna()
        | (old_df["Unique Key"] == ""),
        "Unique Key"
    ] = old_df["Product Name"]


    # ---------------------------------------------
    # รวมข้อมูลเก่า + ใหม่
    # ---------------------------------------------

    combined_df = pd.concat(
        [
            old_df,
            new_df
        ],
        ignore_index=True
    )


    # ---------------------------------------------
    # Duplicate
    # ---------------------------------------------

    combined_df = combined_df.drop_duplicates(
        subset=["Unique Key"],
        keep="last"
    )


    print(
        f"หลังตรวจสอบข้อมูลซ้ำ: "
        f"{len(combined_df)} รายการ"
    )


else:

    print(
        "\nไม่พบไฟล์ Excel เดิม"
    )

    print(
        "สร้างไฟล์ใหม่"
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
# สรุปผล
# =========================================================

print("\n")
print("=" * 60)
print(
    f"บันทึกไฟล์ {file_name} เรียบร้อย"
)
print(
    f"จำนวนสินค้าทั้งหมด: "
    f"{len(combined_df)} รายการ"
)
print("=" * 60)


input(
    "\nกด Enter เพื่อปิด..."
)