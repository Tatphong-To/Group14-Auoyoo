import sys
import numpy as np
import pandas as pd
from pathlib import Path

sys.path.append(str(Path(__file__).resolve().parent.parent))
from classify import classify_category, TARGET_CATEGORIES

# =========================================================
# PATH
# =========================================================

BASE_DIR = Path(__file__).resolve().parent.parent.parent

CLEANED_DIR = BASE_DIR / "data" / "cleaned"
PROFILING_DIR = BASE_DIR / "data" / "profiling"

PROFILING_DIR.mkdir(
    parents=True,
    exist_ok=True
)

# =========================================================
# LOAD CLEANED / CLASSIFIED DATA
# =========================================================

def load_cleaned_data():
    """
    อ่านไฟล์ .xlsx ทั้งหมดใน data/cleaned/ แล้วรวมเป็น DataFrame เดียว

    - ถ้าไฟล์มีคอลัมน์ "Category" อยู่แล้ว (ผ่าน classify มาแล้ว) จะใช้ค่านั้นเลย
    - ถ้าไม่มีคอลัมน์ "Category" จะคำนวณให้ใหม่ด้วย classify_category()
      (เผื่อไฟล์ใน cleaned ยังไม่ได้ classify)
    """

    files = sorted(CLEANED_DIR.glob("*.xlsx"))

    if not files:
        raise FileNotFoundError(
            f"ไม่พบไฟล์ .xlsx ใน {CLEANED_DIR} "
            f"(รัน classify/clean ให้เสร็จก่อน แล้วค่อยรัน profiling.py)"
        )

    frames = []

    for file_path in files:

        df = pd.read_excel(file_path)
        df["Source File"] = file_path.name

        frames.append(df)

    combined = pd.concat(frames, ignore_index=True)

    if "Category" not in combined.columns:

        print("ไม่พบคอลัมน์ 'Category' ในไฟล์ cleaned -> คำนวณใหม่ด้วย classify_category()")

        combined["Category"] = combined.apply(
            lambda row: classify_category(
                row.get("Product Name", ""),
                row.get("Specification", ""),
                row.get("Source Category", "")
            ),
            axis=1
        )

        before = len(combined)

        combined = combined[combined["Category"].notna()].copy()

        removed = before - len(combined)

        if removed:
            print(f"ตัดออก {removed} รายการ (classify_category คืนค่า None / ไม่เข้าเงื่อนไข)")

    return combined


# =========================================================
# CLEAN PRICE COLUMN
# =========================================================

def clean_price(series):
    extracted = (
        series.astype(str)
        .str.replace(",", "", regex=False)
        .str.replace("บาท", "", regex=False)
        .str.extract(r"(\d+(?:\.\d+)?)")[0]
    )

    return pd.to_numeric(extracted, errors="coerce")


# =========================================================
# CATEGORY PROFILE
# =========================================================

def build_category_profile(df):

    df = df.copy()

    if "Price" in df.columns:
        df["Price_Numeric"] = clean_price(df["Price"])
    else:
        df["Price_Numeric"] = np.nan

    total = len(df)

    rows = []

    # เรียงตาม TARGET_CATEGORIES ก่อน เพื่อให้เห็นครบทั้ง 12 หมวด
    # แม้บางหมวดจะมี Count = 0 ก็ตาม (จะได้รู้ทันทีว่าหมวดไหนหาย)

    for category in TARGET_CATEGORIES:

        subset = df[df["Category"] == category]

        price_data = subset["Price_Numeric"].dropna()

        rows.append({
            "Category": category,
            "Count": len(subset),
            "% of Total": round(len(subset) / total * 100, 2) if total else 0,
            "Avg Price": round(price_data.mean(), 2) if not price_data.empty else None,
            "Median Price": round(price_data.median(), 2) if not price_data.empty else None,
            "Min Price": price_data.min() if not price_data.empty else None,
            "Max Price": price_data.max() if not price_data.empty else None,
            "Price Missing": len(subset) - len(price_data),
        })

    # เผื่อมีค่า Category หลุดออกนอก 12 หมวด (บั๊กใน classify หรือพิมพ์ผิด)
    unexpected = set(df["Category"].dropna().unique()) - set(TARGET_CATEGORIES)

    for category in sorted(unexpected):

        subset = df[df["Category"] == category]
        price_data = subset["Price_Numeric"].dropna()

        rows.append({
            "Category": f"{category} (⚠ UNEXPECTED)",
            "Count": len(subset),
            "% of Total": round(len(subset) / total * 100, 2) if total else 0,
            "Avg Price": round(price_data.mean(), 2) if not price_data.empty else None,
            "Median Price": round(price_data.median(), 2) if not price_data.empty else None,
            "Min Price": price_data.min() if not price_data.empty else None,
            "Max Price": price_data.max() if not price_data.empty else None,
            "Price Missing": len(subset) - len(price_data),
        })

    profile_df = pd.DataFrame(rows)

    return profile_df.sort_values(
        "Count",
        ascending=False
    ).reset_index(drop=True)


# =========================================================
# SANITY FLAGS (ให้รู้ทันทีว่าจุดไหนน่าสงสัย ไม่ต้องไล่ดูตารางเอง)
# =========================================================

def flag_issues(profile_df):

    flags = []

    for _, row in profile_df.iterrows():

        if row["Count"] == 0:
            flags.append(
                f"[EMPTY] {row['Category']}: ไม่มีสินค้าเลย"
            )
            continue

        if "UNEXPECTED" in str(row["Category"]):
            flags.append(
                f"[UNEXPECTED CATEGORY] {row['Category']}: {row['Count']} รายการ "
                f"-- ไม่อยู่ใน TARGET_CATEGORIES ตรวจ classify_category()"
            )

        if pd.notna(row["Avg Price"]) and row["Avg Price"] < 10:
            flags.append(
                f"[LOW PRICE] {row['Category']}: ราคาเฉลี่ยต่ำผิดปกติ ({row['Avg Price']} บาท)"
            )
        
        if pd.notna(row["Min Price"]) and pd.notna(row["Median Price"]):
            if row["Min Price"] < row["Median Price"] * 0.05:
                flags.append(
                    f"[LOW OUTLIER] {row['Category']}: "
                    f"Min {row['Min Price']} vs Median {row['Median Price']}"
                )

        if pd.notna(row["Max Price"]) and pd.notna(row["Median Price"]):
            if row["Max Price"] > row["Median Price"] * 10:
                flags.append(
                    f"[HIGH OUTLIER] {row['Category']}: "
                    f"Max {row['Max Price']} vs Median {row['Median Price']}"
                )

        if row["Count"] > 0:

            pct_missing = round(row["Price Missing"] / row["Count"] * 100, 1)

            if pct_missing > 20:
                flags.append(
                    f"[MISSING PRICE] {row['Category']}: ราคาหาย {pct_missing}% "
                    f"({row['Price Missing']}/{row['Count']})"
                )

    return flags


# =========================================================
# MAIN
# =========================================================

def main():
    df = load_cleaned_data()

    # สร้างราคาตัวเลขไว้ใช้วิเคราะห์ต่อ
    df["Price_Numeric"] = clean_price(df["Price"])

    print(
        f"\nรวมสินค้าทั้งหมด: {len(df)} รายการ "
        f"จาก {df['Source File'].nunique()} ไฟล์ ({CLEANED_DIR})"
    )

    profile_df = build_category_profile(df)

    print("\n" + "=" * 70)
    print("CATEGORY PROFILE SUMMARY")
    print("=" * 70)
    print(profile_df.to_string(index=False))

    issues = flag_issues(profile_df)

    print("\n" + "=" * 70)

    if issues:
        print("จุดที่ควรตรวจสอบเพิ่มเติม:")
        for issue in issues:
            print(f" - {issue}")
    else:
        print("ไม่พบความผิดปกติเบื้องต้นจากตัวเลขสรุป")

    print("=" * 70)

    # =====================================================
    # ตรวจสอบสินค้าที่ราคาผิดปกติ
    # =====================================================

    notebook_lowest = (
        df[df["Category"] == "Notebook"]
        .nsmallest(5, "Price_Numeric")
        [["Product Name", "Price", "Price_Numeric", "Source File"]]
    )

    monitor_highest = (
        df[df["Category"] == "Monitor"]
        .nlargest(5, "Price_Numeric")
        [["Product Name", "Price", "Price_Numeric", "Source File"]]
    )

    print("\n" + "=" * 70)
    print("NOTEBOOK — 5 ราคาต่ำสุด")
    print("=" * 70)
    print(notebook_lowest.to_string(index=False))

    print("\n" + "=" * 70)
    print("MONITOR — 5 ราคาสูงสุด")
    print("=" * 70)
    print(monitor_highest.to_string(index=False))

    # =====================================================
    # Export
    # =====================================================

    output_file = PROFILING_DIR / "data_profile.xlsx"

    with pd.ExcelWriter(output_file) as writer:
        profile_df.to_excel(
            writer,
            sheet_name="Category Summary",
            index=False
        )

        notebook_lowest.to_excel(
            writer,
            sheet_name="Notebook Lowest",
            index=False
        )

        monitor_highest.to_excel(
            writer,
            sheet_name="Monitor Highest",
            index=False
        )

    print(f"\nสร้าง Data Profiling เรียบร้อย: {output_file}")

    return df, profile_df

if __name__ == "__main__":
    main()