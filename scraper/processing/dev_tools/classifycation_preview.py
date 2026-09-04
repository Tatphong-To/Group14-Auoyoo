import sys
import pandas as pd
from pathlib import Path

sys.path.append(str(Path(__file__).resolve().parent.parent))
from classify import classify_category


# =========================================================
# PATH
# =========================================================

BASE_DIR = Path(__file__).resolve().parent.parent.parent

RAW_DIR = BASE_DIR / "data" / "raw"
PREVIEW_DIR = BASE_DIR / "data" / "preview"

# =========================================================
# INPUT FILES
# =========================================================

INPUT_FILES = {
    "Advice": RAW_DIR / "advice_products.xlsx",
    "Banana": RAW_DIR / "banana_products.xlsx",
    "JIB": RAW_DIR / "jib_products.xlsx",
}

# =========================================================
# CHECK FILES
# =========================================================

print("=" * 80)
print("CLASSIFICATION PREVIEW")
print("=" * 80)

for source, file_path in INPUT_FILES.items():

    if file_path.exists():
        print(f"[OK] {source:<10} -> {file_path}")
    else:
        print(f"[NOT FOUND] {source:<10} -> {file_path}")

# =========================================================
# LOAD RAW DATA
# =========================================================

dataframes = {}

for source, file_path in INPUT_FILES.items():

    print("\n" + "=" * 80)
    print(f"LOADING: {source}")
    print("=" * 80)

    df = pd.read_excel(file_path)

# =====================================================
# ADD SOURCE COLUMN IF MISSING
# =====================================================

    if "Source" not in df.columns:
        df.insert(0, "Source", source)

    dataframes[source] = df

    print(f"Rows    : {len(df)}")
    print(f"Columns : {len(df.columns)}")

    print("\nColumn names:")
    for column in df.columns:
        print(f" - {column}")

# =========================================================
# TEST CLASSIFICATION - ADVICE
# =========================================================

advice_df = dataframes["Advice"]

print("\n" + "=" * 80)
print("TEST CLASSIFICATION - ADVICE")
print("=" * 80)

for index, row in advice_df.head(20).iterrows():

    category = classify_category(
        row["Product Name"],
        row["Specification"],
        row["Category"]
    )

    print(
        f"{row['Product Name']:<60} -> {category}"
    )
# =========================================================
# CLASSIFY ALL PRODUCTS
# =========================================================

print("\n" + "=" * 80)
print("CLASSIFY ALL PRODUCTS")
print("=" * 80)

for source, df in dataframes.items():

    print(f"\nProcessing: {source}")

    df["New Category"] = df.apply(
        lambda row: classify_category(
            row["Product Name"],
            row["Specification"],
            row["Category"]
        ),
        axis=1
    )

    print(f"Rows processed: {len(df)}")

# =========================================================
# CLASSIFICATION SUMMARY
# =========================================================

print("\n" + "=" * 80)
print("CLASSIFICATION SUMMARY")
print("=" * 80)

for source, df in dataframes.items():

    print(f"\n[{source}]")

    print(
        df["New Category"]
        .value_counts(dropna=False)
        .to_string()
    )

# =========================================================
# PREVIEW UNKNOWN PRODUCTS
# =========================================================

for source, df in dataframes.items():

    unknown_df = df[df["New Category"].isna()]

    print("\n" + "=" * 80)
    print(f"UNKNOWN PRODUCTS - {source}")
    print(f"Total: {len(unknown_df)}")
    print("=" * 80)

    for name in unknown_df["Product Name"].head(50):
        print(name)

print("\n" + "=" * 80)
print("DIRECT CLASSIFIER TEST")
print("=" * 80)

tests = [
    "หูฟัง JBL T110",
    "เครื่องปริ้น Epson Ink Tank L3210",
    "หมึกเครื่องปริ้น Epson Ink 003BK Black",
    "NOTEBOOK ADAPTER INNERGIE T24 240W",
    "LAPTOP STAND ROBOT RT-LS04A",
    "SOUND CARD CREATIVE SOUND BLASTER",
    "LCD PANEL CORSAIR XENEON EDGE",
]

for product in tests:
    result = classify_category(product)
    print(f"{product:<70} -> {result}")