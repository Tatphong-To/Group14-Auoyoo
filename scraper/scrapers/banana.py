from playwright.sync_api import sync_playwright
import time
import pandas as pd
import os
from datetime import datetime
from pathlib import Path


# =========================================================
# BaNANA Categories
# =========================================================

categories = {

    "Notebook":
        "https://www.bnn.in.th/th/p/notebook",

    "Computer Hardware":
        "https://www.bnn.in.th/th/p/computer-hardware-diy",

    "Monitor":
        "https://www.bnn.in.th/th/p/monitor",

    "Headphone":
        "https://www.bnn.in.th/th/p/home-entertainment/headphone",

    "Mouse Keyboard":
        "https://www.bnn.in.th/th/p/it-accessories/mouse-and-keyboards",

    "Printer":
        "https://www.bnn.in.th/th/p/computer-hardware-diy/printer-and-supplies"
}


BASE_DIR = Path(__file__).resolve().parent.parent

RAW_DIR = BASE_DIR / "data" / "raw"

RAW_DIR.mkdir(
    parents=True,
    exist_ok=True
)

# =========================================================
# Excel File
# =========================================================

file_name = RAW_DIR / "banana_products.xlsx"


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


    # =====================================================
    # เก็บข้อมูลทุกหมวด
    # =====================================================

    all_data = []


    # =====================================================
    # วนทุก Category
    # =====================================================

    for category, base_url in categories.items():

        print("\n")
        print("=" * 70)
        print(f"กำลัง Scrape: {category}")
        print(f"URL: {base_url}")
        print("=" * 70)


        page_number = 1


        # =================================================
        # Pagination
        # =================================================

        while True:

            # ---------------------------------------------
            # สร้าง URL ของแต่ละหน้า
            # ---------------------------------------------

            url = (
                f"{base_url}?page={page_number}"
            )


            print("\n")
            print(
                f"กำลังเปิดหน้า {page_number}"
            )

            print(
                url
            )


            # ---------------------------------------------
            # เปิดหน้า
            # ---------------------------------------------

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


            # ---------------------------------------------
            # รอ Product Card
            # ---------------------------------------------

            try:

                page.wait_for_selector(
                    "a.product-link.product-item",
                    timeout=30000
                )

            except:

                print(
                    "ไม่พบ Product Card"
                )

                print(
                    f"จบหมวด {category}"
                )

                break


            # ---------------------------------------------
            # หา Product
            # ---------------------------------------------

            products = page.locator(
                "a.product-link.product-item"
            )


            product_count = products.count()


            print(
                f"พบสินค้า: {product_count} รายการ"
            )


            # ---------------------------------------------
            # ถ้าไม่มีสินค้า → จบ Pagination
            # ---------------------------------------------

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

                        name_element = product.locator(
                            ".product-name"
                        )


                        name = name_element.get_attribute(
                            "title"
                        )


                        # ถ้าไม่มี title
                        # ให้ลองดึง inner text

                        if not name:

                            name = (
                                name_element
                                .inner_text()
                                .strip()
                            )

                        else:

                            name = name.strip()


                    except:

                        name = ""


                    # =========================================
                    # Brand
                    # =========================================

                    try:

                        brand = product.locator(
                            ".product-label-brand"
                        ).inner_text().strip()

                    except:

                        brand = ""


                    # =========================================
                    # Specification
                    # =========================================

                    try:

                        spec = product.locator(
                            ".product-short-attribute"
                        ).inner_text().strip()

                    except:

                        spec = ""


                    # =========================================
                    # Price
                    # =========================================

                    try:

                        price = product.locator(
                            ".product-price"
                        ).inner_text().strip()

                    except:

                        price = ""


                    # =========================================
                    # Product URL
                    # =========================================

                    try:

                        product_url = product.get_attribute(
                            "href"
                        )


                        if product_url:

                            if product_url.startswith("/"):

                                product_url = (
                                    "https://www.bnn.in.th"
                                    + product_url
                                )

                    except:

                        product_url = ""


                    # =========================================
                    # Image
                    # =========================================

                    try:

                        image = product.locator(
                            "img.image"
                        ).get_attribute(
                            "src"
                        )

                    except:

                        image = ""


                    # =========================================
                    # เพิ่มข้อมูล
                    # =========================================

                    all_data.append({

                        "Source": "BaNANA",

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


            # ---------------------------------------------
            # ไปหน้าถัดไป
            # ---------------------------------------------

            page_number += 1


            # ---------------------------------------------
            # ป้องกันโหลดเร็วเกินไป
            # ---------------------------------------------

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
# สร้าง DataFrame
# =========================================================

new_df = pd.DataFrame(
    all_data
)


print("\n")
print("=" * 70)
print("สรุปข้อมูลที่ Scrape ได้")
print("=" * 70)


print(
    f"ข้อมูลทั้งหมด: "
    f"{len(new_df)} รายการ"
)


# =========================================================
# ถ้าไม่มีข้อมูล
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
# Duplicate ภายในรอบ Scraping
# =========================================================

print("\nกำลังตรวจสอบข้อมูลซ้ำ...")


before_duplicate = len(new_df)


# =========================================================
# สร้าง Unique Key
# =========================================================

new_df["Unique Key"] = new_df["URL"]


# =========================================================
# ถ้า URL ว่าง ใช้ Product Name
# =========================================================

new_df.loc[
    new_df["Unique Key"].isna()
    | (new_df["Unique Key"] == ""),
    "Unique Key"
] = new_df["Product Name"]


# =========================================================
# ลบข้อมูลซ้ำ
# เก็บตัวล่าสุด
# =========================================================

new_df = new_df.drop_duplicates(
    subset=["Unique Key"],
    keep="last"
)


after_duplicate = len(new_df)


print(
    f"พบข้อมูลซ้ำในรอบนี้: "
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


    # =====================================================
    # สร้าง Unique Key ให้ข้อมูลเก่า
    # =====================================================

    old_df["Unique Key"] = old_df["URL"]


    old_df.loc[
        old_df["Unique Key"].isna()
        | (old_df["Unique Key"] == ""),
        "Unique Key"
    ] = old_df["Product Name"]


    # =====================================================
    # รวมข้อมูลเก่า + ใหม่
    # =====================================================

    combined_df = pd.concat(
        [
            old_df,
            new_df
        ],
        ignore_index=True
    )


    # =====================================================
    # Duplicate
    # =====================================================

    before_update = len(combined_df)


    combined_df = combined_df.drop_duplicates(
        subset=["Unique Key"],
        keep="last"
    )


    after_update = len(combined_df)


    print(
        f"ข้อมูลที่ถูกแทนที่/ซ้ำ: "
        f"{before_update - after_update} รายการ"
    )


else:

    print(
        "\nไม่พบไฟล์ Excel เดิม"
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
# สรุปผล
# =========================================================

print("\n")
print("=" * 70)

print(
    f"บันทึกไฟล์ {file_name} เรียบร้อย"
)

print(
    f"จำนวนสินค้าทั้งหมดในไฟล์: "
    f"{len(combined_df)} รายการ"
)

print("=" * 70)


# =========================================================
# สรุปจำนวนสินค้าแยกตาม Category
# =========================================================

print("\nจำนวนสินค้าแยกตามหมวด:")

category_summary = (
    combined_df["Category"]
    .value_counts()
)


for category, count in category_summary.items():

    print(
        f"- {category}: {count} รายการ"
    )


input(
    "\nกด Enter เพื่อปิด..."
)