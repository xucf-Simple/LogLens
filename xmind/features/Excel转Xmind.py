# -*- coding: utf-8 -*-
"""Excel / CSV 转 Xmind — 将表格用例反向生成 .xmind 思维导图。"""

from __future__ import annotations

import csv
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

from core.xmind_io import (
    build_minimal_sheet,
    default_output_path,
    ensure_parent_dir,
    make_topic,
    parse_priority_input,
    save_xmind_data,
)


def _read_table(src_path: Path) -> Tuple[List[str], List[List[str]]]:
    ext = src_path.suffix.lower()
    if ext == ".csv":
        with open(src_path, "r", encoding="utf-8-sig", newline="") as f:
            reader = list(csv.reader(f))
        if not reader:
            raise ValueError("CSV 文件为空")
        return [str(h).strip() for h in reader[0]], [[str(c).strip() for c in r] for r in reader[1:]]
    if ext in (".xlsx", ".xlsm"):
        try:
            import openpyxl
        except ImportError as exc:
            raise RuntimeError("缺少依赖 openpyxl，请先运行：pip install openpyxl") from exc
        wb = openpyxl.load_workbook(src_path, data_only=True)
        ws = wb.active
        all_rows = [[("" if c is None else str(c).strip()) for c in row] for row in ws.iter_rows(values_only=True)]
        if not all_rows:
            raise ValueError("Excel 文件为空")
        return all_rows[0], all_rows[1:]
    raise ValueError(f"不支持的表格格式：{ext}（请提供 .xlsx 或 .csv）")


def run(
    src_path: str | Path,
    output_path: Optional[str | Path] = None,
    add_checkbox: bool = False,
) -> Tuple[Path, str]:
    src = Path(src_path)
    headers, rows = _read_table(src)
    if not headers:
        raise ValueError("未读取到表头")

    # 识别特殊列
    sheet_col = next((i for i, h in enumerate(headers) if h in ("画布", "sheet", "Sheet")), None)
    prio_col = next((i for i, h in enumerate(headers) if "优先级" in h or h.lower() == "priority"), None)
    task_col = next((i for i, h in enumerate(headers) if "复选框" in h or "状态" in h or h.lower() == "status"), None)
    label_col = next((i for i, h in enumerate(headers) if "标签" in h or h.lower() == "labels"), None)
    note_col = next((i for i, h in enumerate(headers) if "备注" in h or h.lower() == "note"), None)
    href_col = next((i for i, h in enumerate(headers) if "链接" in h or h.lower() == "href"), None)
    title_col = next((i for i, h in enumerate(headers) if "用例" in h or "标题" in h or h.lower() == "title"), None)

    special = {c for c in (sheet_col, prio_col, task_col, label_col, note_col, href_col, title_col) if c is not None}
    module_cols = [i for i in range(len(headers)) if i not in special]
    if title_col is None and module_cols:
        title_col = module_cols.pop()

    # 按画布分组构造树
    sheets_map: Dict[str, Dict[str, Any]] = {}
    leaf_count = 0

    def _get_or_create_child(parent: Dict[str, Any], text: str) -> Dict[str, Any]:
        children = parent.setdefault("children", {}).setdefault("attached", [])
        for c in children:
            if c.get("title") == text:
                return c
        node = make_topic(text)
        children.append(node)
        return node

    for row in rows:
        if not any(row):
            continue
        def _val(col: Optional[int]) -> str:
            return row[col] if col is not None and col < len(row) else ""

        sheet_name = _val(sheet_col) or src.stem
        if sheet_name not in sheets_map:
            sheets_map[sheet_name] = build_minimal_sheet(sheet_name, sheet_name)
        cur = sheets_map[sheet_name]["rootTopic"]

        for mc in module_cols:
            part = _val(mc)
            if part:
                cur = _get_or_create_child(cur, part)

        leaf_title = _val(title_col)
        if not leaf_title:
            continue

        prio = None
        if prio_col is not None:
            raw_p = _val(prio_col)
            if raw_p:
                try:
                    prio = parse_priority_input(raw_p.split(",")[0])
                except ValueError:
                    prio = None

        task_status = None
        if task_col is not None:
            raw_t = _val(task_col).lower()
            if raw_t in ("done", "已完成", "完成"):
                task_status = "done"
            elif raw_t in ("todo", "未完成", "待办"):
                task_status = "todo"
        if task_status is None and add_checkbox:
            task_status = "todo"

        labels = [x.strip() for x in _val(label_col).replace("，", ",").split(",") if x.strip()] if label_col is not None else []
        note = _val(note_col)
        href = _val(href_col)

        leaf = make_topic(
            leaf_title,
            priority=prio,
            task_status=task_status,
            labels=labels,
            note=note,
            href=href,
        )
        cur.setdefault("children", {}).setdefault("attached", []).append(leaf)
        leaf_count += 1

    if not sheets_map:
        raise ValueError("表格中没有可转换的数据行")

    dst = ensure_parent_dir(output_path or default_output_path(src, "_转导图", ext=".xmind"))
    save_xmind_data(dst, list(sheets_map.values()))
    return dst, f"已生成 Xmind：{dst.name}（{len(sheets_map)} 个画布，{leaf_count} 条叶子用例）"
