"""Validate the bundled portions and reproduce the dietitian's review table offline."""
import argparse
import csv
import hashlib
import io
import zipfile
import json
from datetime import date
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
HERE = Path(__file__).parent
ALLERGENS = set("DAIRY EGG GLUTEN PEANUT TREE_NUT SOY FISH SHELLFISH SESAME".split())
MOMENTS = {"BEFORE_TRAINING", "AFTER_TRAINING", "REGULAR"}


def check_usda(archive_path, sources):
    """Check the committed extract directly against the official downloaded CSV release."""
    digest = hashlib.sha256(archive_path.read_bytes()).hexdigest()
    assert digest == "b80817294b8850530aaedf2e515c02593b1824f763a0ff356e5c2081643e6fd0"
    with zipfile.ZipFile(archive_path) as archive:
        def rows(name):
            path = next(key for key in archive.namelist() if key.endswith("/" + name + ".csv"))
            with archive.open(path) as stream:
                yield from csv.DictReader(io.TextIOWrapper(stream, encoding="utf-8-sig"))
        foods = {int(r["fdc_id"]): r for r in rows("food")}
        protein = {int(r["fdc_id"]): float(r["amount"]) for r in rows("food_nutrient")
                   if r["nutrient_id"] == "1003" and r["amount"]}
        for key, row in sources.items():
            assert foods[key]["data_type"] == "sr_legacy_food" and row["dataType"] == "SR Legacy"
            assert row["description"] == foods[key]["description"]
            assert float(row["proteinPer100g"]) == protein[key]


def validate(write, archive=None):
    data = json.loads((ROOT / "core/data/src/main/assets/foods.json").read_text())
    with (HERE / "usda-protein.csv").open() as f:
        sources = {int(row["fdcId"]): row for row in csv.DictReader(f)}
    if archive:
        check_usda(archive, sources)
    foods = {row["id"]: row for row in data["foods"]}
    assert data["reviewStatus"] == "UNREVIEWED"
    assert len(foods) == len(data["foods"]) and 40 <= len(foods) <= 60
    for row in foods.values():
        assert row["grams"] > 0 and row["amountFa"] and row["nameFa"]
        assert set(row["knownAllergens"]) <= ALLERGENS
        if row["id"] in {"bread", "kashk", "doogh", "soy_sauce", "mayo", "tahini", "sausage"}:
            assert row["allergens"] is None
        if row["allergens"] is not None:
            assert set(row["allergens"]) == set(row["knownAllergens"])
        if row["source"] is None:
            assert row["proteinPer100g"] is None
            continue
        source = row["source"]
        ref = sources[source["fdcId"]]
        assert source["dataType"] == "SR Legacy"
        assert date.fromisoformat(source["retrieved"])
        assert all(ref[k] == str(v) for k, v in source.items())
        assert row["proteinPer100g"] == float(ref["proteinPer100g"])

    lines = ["# برگه بازبینی غذاها", "", "وضعیت همهٔ غذاها و مقدارها: در انتظار بازبینی متخصص تغذیه.",
             "مقدارهای خانگی تقریبی‌اند. شماره‌های منبع به رکورد پروتئین USDA FoodData Central اشاره دارند.",
             "", "| غذا | مواد و مقدار تقریبی | حساسیت‌های شناخته‌شده | ترکیب نامعلوم | پروتئین تخمینی (گرم) | شناسه‌های منبع به ترتیب مواد |",
             "|---|---|---|---|---|---|"]
    ids = set()
    for dish in data["dishes"]:
        assert dish["id"] not in ids and set(dish["moments"]) <= MOMENTS
        assert dish["group"] and dish["moments"]
        ids.add(dish["id"])
        parts = [foods[key] for key in dish["ingredients"]]
        assert parts
        total = None
        if all(p["proteinPer100g"] is not None for p in parts):
            total = round(sum(p["proteinPer100g"] * p["grams"] / 100 for p in parts), 5)
        assert total == dish["proteinGrams"]
        allergens = sorted({a for p in parts for a in p["knownAllergens"]})
        unknown = any(p["allergens"] is None for p in parts)
        portions = "، ".join(f'{p["nameFa"]}، {p["amountFa"]} ({p["grams"]} گرم)' for p in parts)
        refs = "، ".join(str(p["source"]["fdcId"]) if p["source"] else "—" for p in parts)
        cells = [dish["nameFa"], portions, ", ".join(allergens) or "—", "بله" if unknown else "خیر",
                 f"{total:.1f}" if total is not None else "—", refs]
        lines.append("| " + " | ".join(cells) + " |")
    for allergen in ALLERGENS:
        for moment in MOMENTS:
            assert sum(moment in d["moments"] and all(
                foods[k]["allergens"] is not None and allergen not in foods[k]["allergens"]
                for k in d["ingredients"]) for d in data["dishes"]) >= 4
    sheet = HERE / "review-sheet/dishes.md"
    expected = "\n".join(lines) + "\n"
    if write:
        sheet.write_text(expected)
    else:
        assert sheet.read_text() == expected, "Run tools/food/check.py --write"


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--write", action="store_true")
    parser.add_argument("--usda-zip", type=Path)
    args = parser.parse_args()
    validate(args.write, args.usda_zip)
