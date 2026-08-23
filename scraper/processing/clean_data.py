"""
clean_data.py
=============
...
"""

import pandas as pd
import re
from pathlib import Path
from classify import classify_category


# =========================================================
# PRICE CLEANING
# =========================================================

def clean_price(val):
    """
    คืนค่า (price_min, price_max)
    - N/A -> (None, None)
    - ราคาเดียว -> min = max
    - ช่วงราคา (มี '-' คั่น) -> แยก min/max
    """
    if pd.isna(val):
        return None, None
    s = str(val).strip()
    if s.upper().startswith("N/A"):
        return None, None

    parts = re.split(r"\s*-\s*", s)
    parts = [p for p in parts if p.strip() != ""]

    def to_number(p):
        p = p.replace("฿", "").replace(",", "").replace(".-", "").strip()
        p = re.sub(r"[^\d.]", "", p)
        if p == "":
            return None
        try:
            return float(p)
        except ValueError:
            return None

    nums = [to_number(p) for p in parts]
    nums = [n for n in nums if n is not None]

    if len(nums) == 0:
        return None, None
    elif len(nums) == 1:
        return nums[0], nums[0]
    else:
        return min(nums), max(nums)

# =========================================================
# PATHS
# =========================================================

BASE_DIR = Path(__file__).resolve().parent.parent

RAW_DIR = BASE_DIR / "data" / "raw"
CLEANED_DIR = BASE_DIR / "data" / "cleaned"

CLEANED_DIR.mkdir(parents=True, exist_ok=True)


SOURCE_FILES = {
    "Advice": RAW_DIR / "advice_products.xlsx",
    "Banana": RAW_DIR / "banana_products.xlsx",
    "JIB": RAW_DIR / "jib_products.xlsx",
}


OUTPUT_KEEP = CLEANED_DIR / "all_products_cleaned.xlsx"
OUTPUT_REMOVE = CLEANED_DIR / "removed_products.xlsx"


# =========================================================
# LOAD + CLASSIFY
# =========================================================


def load_and_classify(source_name, file_path):

    print(f"\nLoading {source_name} ({file_path.name}) ...")

    df = pd.read_excel(file_path)

    before = len(df)

    df["Source"] = source_name

    # -----------------------------------------------------
    # Basic cleaning
    # -----------------------------------------------------

    if "Product Name" not in df.columns:
        df["Product Name"] = ""
    if "Specification" not in df.columns:
        df["Specification"] = ""
    if "Category" not in df.columns:
        df["Category"] = ""

    df["Product Name"] = df["Product Name"].fillna("").astype(str).str.strip()
    df["Specification"] = df["Specification"].fillna("").astype(str).str.strip()
    df["Category"] = df["Category"].fillna("").astype(str).str.strip()

        # Brand: เติมค่าว่าง/NULL ด้วย "Unknown"
    df["Brand"] = df["Brand"].fillna("Unknown").astype(str).str.strip()
    df["Brand"] = df["Brand"].replace("", "Unknown")

    # -----------------------------------------------------
    # Price cleaning  <-- ส่วนที่เพิ่มใหม่
    # -----------------------------------------------------

    if "Price" in df.columns:
        df[["Price_min", "Price_max"]] = df["Price"].apply(
            lambda v: pd.Series(clean_price(v))
        )
    else:
        df["Price_min"] = None
        df["Price_max"] = None

    # -----------------------------------------------------
    # Remove rows with empty Product Name
    # -----------------------------------------------------

    empty_name = df["Product Name"].eq("")

    df["Remove Reason"] = ""

    df.loc[empty_name, "Remove Reason"] = "EMPTY_PRODUCT_NAME"

    # -----------------------------------------------------
    # Classification
    # -----------------------------------------------------

    df["Classified Category"] = df.apply(
        lambda row: classify_category(
            row["Product Name"],
            row["Specification"],
            row["Category"],
        ),
        axis=1,
    )

    # -----------------------------------------------------
    # Classification None
    # -----------------------------------------------------

    classification_none = (
        df["Classified Category"].isna()
        & ~empty_name
    )

    df.loc[
        classification_none,
        "Remove Reason"
    ] = "CLASSIFICATION_NONE"

    # -----------------------------------------------------
    # Keep / Remove
    # -----------------------------------------------------

    df["Keep"] = df["Remove Reason"].eq("")

    # ใช้ Classified Category เป็น Category สุดท้าย
    df["Category"] = df["Classified Category"]

    # -----------------------------------------------------
    # Split
    # -----------------------------------------------------

    kept_df = df[df["Keep"]].copy()

    removed_df = df[~df["Keep"]].copy()

    after = len(kept_df)
    removed = len(removed_df)

    print(f"  Before : {before}")
    print(f"  Keep   : {after}")
    print(f"  Remove : {removed}")

    if removed_df.empty:
        print("  ไม่มีรายการถูก Remove")
    else:
        print("\n  Remove Reason:")
        print(
            removed_df["Remove Reason"]
            .value_counts()
            .to_string()
        )

    return kept_df, removed_df


# =========================================================
# MAIN
# =========================================================

def main():

    all_kept = []
    all_removed = []

    total_before = 0
    total_kept = 0
    total_removed = 0

    # -----------------------------------------------------
    # Process each source
    # -----------------------------------------------------

    for source_name, file_path in SOURCE_FILES.items():

        if not file_path.exists():

            print(
                f"\n[SKIP] ไม่พบไฟล์: {file_path}"
            )

            continue

        kept_df, removed_df = load_and_classify(
            source_name,
            file_path
        )

        all_kept.append(kept_df)
        all_removed.append(removed_df)

        total_before += len(kept_df) + len(removed_df)
        total_kept += len(kept_df)
        total_removed += len(removed_df)

    # -----------------------------------------------------
    # Check data
    # -----------------------------------------------------

    if not all_kept and not all_removed:

        print(
            "\nไม่พบไฟล์ raw เลย "
            "ตรวจสอบ path อีกครั้ง"
        )

        return

    # -----------------------------------------------------
    # Combine
    # -----------------------------------------------------

    if all_kept:

        combined_kept = pd.concat(
            all_kept,
            ignore_index=True
        )

    else:

        combined_kept = pd.DataFrame()


    if all_removed:

        combined_removed = pd.concat(
            all_removed,
            ignore_index=True
        )

    else:

        combined_removed = pd.DataFrame()

    # -----------------------------------------------------
    # Summary
    # -----------------------------------------------------

    print("\n" + "=" * 70)
    print("DATA CLEANING SUMMARY")
    print("=" * 70)

    print(f"Total Raw     : {total_before}")
    print(f"Keep          : {total_kept}")
    print(f"Remove        : {total_removed}")

    if total_before > 0:

        keep_pct = total_kept / total_before * 100
        remove_pct = total_removed / total_before * 100

        print(f"Keep %        : {keep_pct:.2f}%")
        print(f"Remove %      : {remove_pct:.2f}%")

    # -----------------------------------------------------
    # Category Summary
    # -----------------------------------------------------

    if not combined_kept.empty:

        print("\n" + "=" * 70)
        print("CATEGORY SUMMARY (KEEP)")
        print("=" * 70)

        print(
            combined_kept["Category"]
            .value_counts()
            .to_string()
        )

    # -----------------------------------------------------
    # Remove Summary
    # -----------------------------------------------------

    if not combined_removed.empty:

        print("\n" + "=" * 70)
        print("REMOVE SUMMARY")
        print("=" * 70)

        print(
            combined_removed["Remove Reason"]
            .value_counts()
            .to_string()
        )

    # -----------------------------------------------------
    # Save KEEP
    # -----------------------------------------------------

    combined_kept.to_excel(
        OUTPUT_KEEP,
        index=False
    )

    # -----------------------------------------------------
    # Save REMOVE
    # -----------------------------------------------------

    combined_removed.to_excel(
        OUTPUT_REMOVE,
        index=False
    )

    print("\n" + "=" * 70)
    print("FILES CREATED")
    print("=" * 70)

    print(f"KEEP   -> {OUTPUT_KEEP}")
    print(f"REMOVE -> {OUTPUT_REMOVE}")

    print("\nเสร็จสิ้น")


# =========================================================
# RUN
# =========================================================

if __name__ == "__main__":
    main()