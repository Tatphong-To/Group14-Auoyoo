"""
spot_check.py
=============

สุ่มข้อมูลจาก removed_products.xlsx
เพื่อใช้ตรวจสอบว่า Classification / Filtering
ตัดสินใจถูกต้องหรือไม่

Input:
    data/cleaned/removed_products.xlsx

Output:
    data/profiling/spot_check_remove.xlsx
"""

import pandas as pd
from pathlib import Path


# =========================================================
# PATHS
# =========================================================

BASE_DIR = Path(__file__).resolve().parent.parent.parent

CLEANED_DIR = BASE_DIR / "data" / "cleaned"
PROFILING_DIR = BASE_DIR / "data" / "profiling"

PROFILING_DIR.mkdir(
    parents=True,
    exist_ok=True
)

INPUT_FILE = CLEANED_DIR / "removed_products.xlsx"

OUTPUT_FILE = PROFILING_DIR / "spot_check_remove.xlsx"


# =========================================================
# SETTINGS
# =========================================================

# จำนวนข้อมูลที่ต้องการสุ่ม
SAMPLE_SIZE = 100

# ทำให้สุ่มได้ชุดเดิมทุกครั้ง
# เปลี่ยนเลขนี้ได้ถ้าต้องการสุ่มชุดใหม่
RANDOM_STATE = 42


# =========================================================
# LOAD DATA
# =========================================================

def load_removed_data():

    if not INPUT_FILE.exists():

        raise FileNotFoundError(
            f"\nไม่พบไฟล์:\n{INPUT_FILE}\n\n"
            "ให้รัน clean_data.py ก่อน"
        )

    df = pd.read_excel(INPUT_FILE)

    if df.empty:

        raise ValueError(
            "ไฟล์ removed_products.xlsx ไม่มีข้อมูล"
        )

    return df


# =========================================================
# SPOT CHECK SAMPLING
# =========================================================

def create_spot_check(df):

    total = len(df)

    sample_size = min(
        SAMPLE_SIZE,
        total
    )

    # -----------------------------------------------------
    # ถ้ามี Source ให้พยายามสุ่มให้กระจายตาม Source
    # -----------------------------------------------------

    if "Source" in df.columns:

        sources = df["Source"].dropna().unique()

        samples = []

        # จำนวนขั้นต่ำที่พยายามเอาจากแต่ละ source
        base_per_source = sample_size // len(sources)

        remaining = sample_size

        for source in sources:

            source_df = df[
                df["Source"] == source
            ]

            n = min(
                base_per_source,
                len(source_df)
            )

            if n > 0:

                sample = source_df.sample(
                    n=n,
                    random_state=RANDOM_STATE
                )

                samples.append(sample)

                remaining -= n

        # -------------------------------------------------
        # ถ้ายังไม่ครบจำนวนที่ต้องการ
        # สุ่มจากข้อมูลที่ยังไม่ได้เลือก
        # -------------------------------------------------

        if remaining > 0:

            selected_indices = set()

            for sample in samples:
                selected_indices.update(
                    sample.index
                )

            remaining_df = df[
                ~df.index.isin(selected_indices)
            ]

            if len(remaining_df) > 0:

                extra_n = min(
                    remaining,
                    len(remaining_df)
                )

                extra = remaining_df.sample(
                    n=extra_n,
                    random_state=RANDOM_STATE
                )

                samples.append(extra)

        if samples:

            result = pd.concat(
                samples,
                ignore_index=True
            )

        else:

            result = df.sample(
                n=sample_size,
                random_state=RANDOM_STATE
            ).copy()

    else:

        # ถ้าไม่มี Source
        # สุ่มแบบปกติ
        result = df.sample(
            n=sample_size,
            random_state=RANDOM_STATE
        ).copy()

    # -----------------------------------------------------
    # Shuffle อีกครั้ง
    # -----------------------------------------------------

    result = result.sample(
        frac=1,
        random_state=RANDOM_STATE
    ).reset_index(drop=True)

    return result


# =========================================================
# PREPARE HUMAN REVIEW COLUMNS
# =========================================================

def prepare_review_columns(df):

    df = df.copy()

    # ลบคอลัมน์ชั่วคราวที่ไม่จำเป็นถ้ามี
    if "Human Check" in df.columns:
        df = df.drop(
            columns=["Human Check"]
        )

    if "Reviewer Note" in df.columns:
        df = df.drop(
            columns=["Reviewer Note"]
        )

    # -----------------------------------------------------
    # คอลัมน์สำหรับคนตรวจ
    # -----------------------------------------------------

    df["Human Check"] = ""

    df["Reviewer Note"] = ""

    return df


# =========================================================
# MAIN
# =========================================================

def main():

    print("=" * 70)
    print("SPOT CHECK - REMOVED PRODUCTS")
    print("=" * 70)

    # -----------------------------------------------------
    # Load
    # -----------------------------------------------------

    df = load_removed_data()

    print(f"\nข้อมูลที่ถูก Remove ทั้งหมด : {len(df)} รายการ")

    # -----------------------------------------------------
    # Sampling
    # -----------------------------------------------------

    sample_df = create_spot_check(df)

    # -----------------------------------------------------
    # Human review columns
    # -----------------------------------------------------

    sample_df = prepare_review_columns(
        sample_df
    )

    # -----------------------------------------------------
    # Save
    # -----------------------------------------------------

    sample_df.to_excel(
        OUTPUT_FILE,
        index=False
    )

    # -----------------------------------------------------
    # Summary
    # -----------------------------------------------------

    print(
        f"สุ่มสำหรับ Spot Check       : "
        f"{len(sample_df)} รายการ"
    )

    if "Source" in sample_df.columns:

        print("\nจำนวนที่สุ่มจากแต่ละ Source:")

        print(
            sample_df["Source"]
            .value_counts()
            .to_string()
        )

    print("\nสร้างไฟล์เรียบร้อย:")
    print(OUTPUT_FILE)

    print("\n" + "=" * 70)
    print("วิธีตรวจ")
    print("=" * 70)

    print(
        """
เปิดไฟล์ spot_check_remove.xlsx

ดู Product Name / Specification
แล้วกรอกคอลัมน์:

Human Check
    KEEP   = สินค้านี้ควรเก็บ
    REMOVE = สินค้านี้ควรถูกลบ

Reviewer Note
    เขียนเหตุผลสั้น ๆ ถ้าต้องการ
"""
    )


# =========================================================
# RUN
# =========================================================

if __name__ == "__main__":
    main()