"""Build offline semantic results for the two image files produced by generate_local_samples.py."""
import argparse
import hashlib
import json
from pathlib import Path


def ref(n):
    return f"@{n}" if n is not None else None


def dish(name, *, category=None, mode="fixed", prices=(), combo=(), options=(), uncertainties=()):
    return {
        "name_region_ids": [ref(name)],
        "category_region_id": ref(category),
        "sales_hint": mode,
        "price_candidates": [
            {"region_id": ref(price), "role": role, "spec_region_ids": [ref(spec)] if spec else []}
            for price, role, spec in prices
        ],
        "combo_components": [
            {"name_region_ids": [ref(n)], "quantity_region_id": ref(q),
             "extra_region_id": ref(e), "replaces_region_id": ref(r)}
            for n, q, e, r in combo
        ],
        "option_groups": [
            {"name_region_ids": [ref(n)], "selection_region_ids": [ref(s) for s in selection],
             "options": [{"name_region_ids": [ref(o)], "extra_region_id": ref(e)} for o, e in entries]}
            for n, selection, entries in options
        ],
        "uncertainties": list(uncertainties),
    }


def document(items):
    return {"contract_version": "menu-semantic-v0.1", "items": items, "unassigned_region_ids": [ref(1)]}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--samples", type=Path, default=Path(".deps/paddleocr-local-v01/samples"))
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--failure", action="store_true")
    config = parser.parse_args()
    # Ordinals match the archived PaddleOCR medium result for the two synthetic images.
    cases = {
        "01-two-columns.png": document([
            dish(4, category=2, prices=[(5, "sale", None)]),
            dish(6, category=3, prices=[(7, "sale", None)]),
            dish(8, category=2, prices=[(9, "sale", None)]),
            dish(10, category=3, prices=[(11, "sale", None)]),
            dish(12, category=2, uncertainties=["price_unclear"]),
        ]),
        "02-options-exif6.jpg": document([
            dish(3, category=2, mode="measured", prices=[(4, "weight", None)],
                 options=[(5, [], [(5, 5)])], uncertainties=["relation_unclear"]),
            dish(6, category=2, mode="variant", prices=[(8, "sale", 7), (10, "sale", 9)]),
            dish(11, category=2, mode="combo", prices=[(12, "sale", None)],
                 combo=[(13, None, None, None)], uncertainties=["relation_unclear"]),
        ]),
    }
    if config.failure:
        cases = {"01-two-columns.png": {"error": "synthetic"}}
    output = {hashlib.sha256((config.samples / name).read_bytes()).hexdigest(): response
              for name, response in cases.items()}
    config.output.parent.mkdir(parents=True, exist_ok=True)
    config.output.write_text(json.dumps(output, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
