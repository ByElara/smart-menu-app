"""Read newly generated Android JVM test artifacts. Never reads historical samples."""
from hashlib import sha256
from pathlib import Path, PurePosixPath
from tempfile import TemporaryDirectory
from zipfile import ZipFile
import sys
import openpyxl

root = Path(__file__).resolve().parent / "a09-current"
expected = ["商品信息", "SKU规格", "套餐组成", "口味与加料", "商品分类", "图片索引", "待处理清单"]

def digest(path):
    return sha256(path.read_bytes()).hexdigest()

def verify(directory, name):
    xlsx, images = directory / "平台适配参考表.xlsx", directory / "商品图片.zip"
    book = openpyxl.load_workbook(xlsx)
    assert book.sheetnames == expected
    for sheet in book:
        assert name in sheet["A1"].value and "非官方模板" in sheet["A1"].value
        assert sheet["A2"].value and all(c.data_type != "f" for row in sheet for c in row)
    products, skus, combos, options, categories, photos, issues = [
        list(sheet.iter_rows(min_row=3, values_only=True)) for sheet in book]
    ids = {r[1]: r[0] for r in products}
    assert len(ids) == len(products) == 4 and "=米饭<&>🍚" in ids
    assert products[-1][6] == "依赖引用"
    keys = set(ids.values())
    assert all(r[0] in keys for rows in [skus, combos, options, categories, photos, issues] for r in rows)
    sku = {r[2]: r for r in skus}
    assert len(skus) == len({r[1] for r in skus}) == 8 and len(sku) == 7
    assert sku["小杯"][5:7] == (0, 1) and "已确认零元" in sku["小杯"][7]
    assert sku["大杯"][5:7] == (16, 17) and sku["大杯"][3] == "是"
    assert sku["缺价"][5:7] == (None, None) and "草稿" in sku["草稿"][7]
    assert "价格待确认" in sku["待确认"][7] and "SKU 未确认" in sku["未确认"][7]
    assert {r[3] for r in combos} == {"fixed", "optional"}
    assert all((r[6], r[7]) in {(s[0], s[1]) for s in skus} for r in combos[:2])
    assert combos[2][7] is None and "不可解析" in combos[2][-1]
    assert {r[7] for r in options} == {"辣", "蛋"}
    assert len(categories) == 8 and {r[2] for r in categories} == {"热菜", "招牌"}
    assert all(r[3] == ("饮料" if r[0] == ids["茶"] else None) for r in categories)
    assert {r[1] for r in issues} == {"草稿", "套餐"}
    assert [r[2] for r in photos] == ["主图", "附图", "主图"] and photos[-1][-1] == "旧商品图"
    assert [r[5] for r in photos] == (directory / "source.sha256").read_text().splitlines()
    with ZipFile(images) as archive, TemporaryDirectory(dir=root) as dest:
        assert archive.testzip() is None and archive.namelist() == [r[4] for r in photos]
        assert len(set(archive.namelist())) == 3
        for row in photos:
            path = PurePosixPath(row[4])
            assert not path.is_absolute() and ".." not in path.parts and "\\" not in row[4]
            assert path.parts[:2] == ("images", row[0]) and path.stem == row[1]
            assert digest(Path(archive.extract(row[4], dest))) == row[5]
    book.close()
    print(name, directory.name, "PASS", digest(xlsx), digest(images))

for slug, name in [("meituan","美团外卖"), ("taobao","淘宝闪购"), ("jd","京东秒送")]:
    folder = max((root / slug).iterdir(), key=lambda p:p.stat().st_mtime_ns)
    if len(sys.argv) > 1:
        assert folder.stat().st_mtime >= Path(sys.argv[1]).stat().st_mtime
    verify(folder, name)
