# -*- coding: utf-8 -*-
"""Xmind 转 CSV（UTF-8 BOM，零第三方依赖，Win/Mac Excel 双击打开不乱码）。"""

from __future__ import annotations

import csv
from pathlib import Path
from typing import Optional, Tuple

from core.xmind_io import default_output_path, ensure_parent_dir
from features.Xmind转Excel import _collect_rows


def run(
    src_path: str | Path,
    output_path: Optional[str | Path] = None,
    only_leaves: bool = True,
) -> Tuple[Path, str]:
    headers, rows = _collect_rows(src_path, only_leaves=only_leaves)
    dst = ensure_parent_dir(output_path or default_output_path(src_path, "_测试用例", ext=".csv"))

    with open(dst, "w", encoding="utf-8-sig", newline="") as f:
        writer = csv.writer(f)
        writer.writerow(headers)
        writer.writerows(rows)

    return dst, f"已导出 CSV：{dst.name}（共 {len(rows)} 行）"
