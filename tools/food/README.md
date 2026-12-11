The offline protein extract comes from [USDA FoodData Central, SR Legacy, April 2018 CSV](https://fdc.nal.usda.gov/fdc-datasets/FoodData_Central_sr_legacy_food_csv_2018-04.zip), retrieved 2026-12-11. Join food.csv and food_nutrient.csv by fdc_id, selecting nutrient_id 1003 (grams of protein per 100 g edible portion). Preparation and type are part of each match. Portions are approximate recipe inputs. Packaged mixed products have unknown allergens even when some ingredients are known.

Run `python3 tools/food/check.py --write` after editing recipes to regenerate the printable review table. The Gradle pre-build check compares each sourced value against the extract and recomputes the dish totals.

To independently check the extract against the original archive, run `python3 tools/food/check.py --usda-zip /path/to/FoodData_Central_sr_legacy_food_csv_2018-04.zip`. This verifies the downloaded archive digest, nutrient ID, food description, data type and reported value for each matched food.
