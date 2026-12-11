"""Validate the bundled portions and reproduce the dietitian's review table offline."""
import argparse
import csv
import json
from datetime import date
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
HERE = Path(__file__).parent
ALLERGENS = set("DAIRY EGG GLUTEN PEANUT TREE_NUT SOY FISH SHELLFISH SESAME".split())
MOMENTS = {"BEFORE_TRAINING", "AFTER_TRAINING", "REGULAR"}


def validate(write):
    data = json.loads((ROOT / "core/data/src/main/assets/foods.json").read_text())
    with (HERE / "usda-protein.csv").open() as f:
        sources = {int(row["fdcId"]): row for row in csv.DictReader(f)}
    foods = {row["id"]: row for row in data["foods"]}
    assert data["reviewStatus"] == "UNREVIEWED"
    assert len(foods) == len(data["foods"]) and 40 <= len(foods) <= 60
    for row in foods.values():
        assert row["grams"] > 0 and row["amountFa"] and row["nameFa"]
        assert set(row["knownAllergens"]) <= ALLERGENS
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
    validate(parser.parse_args().write)
