#!/usr/bin/env python3
"""按 credits.tsv 从 Pixiv 原作页下载壁纸（仅供个人使用，版权归原作者）。

用法：python3 download.py [输出目录]
需要能访问 pixiv.net；会按原图尺寸下载第一页。请尊重画师的转载/使用声明。
"""
import csv, json, os, sys, time, urllib.request

out = sys.argv[1] if len(sys.argv) > 1 else "images"
os.makedirs(out, exist_ok=True)
H = {"User-Agent": "Mozilla/5.0", "Referer": "https://www.pixiv.net/"}
here = os.path.dirname(os.path.abspath(__file__))
with open(os.path.join(here, "credits.tsv"), encoding="utf-8") as f:
    rows = list(csv.DictReader(f, delimiter="\t"))
for i, r in enumerate(rows, 1):
    dst = os.path.join(out, r["file"])
    if os.path.exists(dst):
        continue
    try:
        meta = json.load(urllib.request.urlopen(urllib.request.Request(
            "https://www.pixiv.net/ajax/illust/%s" % r["pixiv_id"], headers=H), timeout=30))
        url = meta["body"]["urls"]["original"]
        data = urllib.request.urlopen(urllib.request.Request(url, headers=H), timeout=120).read()
        with open(dst, "wb") as fp:
            fp.write(data)
        print("[%d/%d] %s" % (i, len(rows), r["file"]))
    except Exception as e:
        print("[%d/%d] 跳过 %s：%s" % (i, len(rows), r["pixiv_id"], e))
    time.sleep(1)
