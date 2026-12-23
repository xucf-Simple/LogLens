# -*- coding: utf-8 -*-
"""Xmind 转 Excel（.xlsx）— 按树形层级拆分为表格列，便于导入测试平台或评审。"""

from __future__ import annotations

from pathlib import Path
from typing import List, Optional, Tuple

from core.xmind_io import default_output_path, ensure_parent_dir, iter_node_metas, load_xmind_data


def _collect_rows(
    src_path: str | Path,
    only_leaves: bool = True,
) -> Tuple[List[str], List[List[str]]]:
    data, _, _ = load_xmind_data(src_path)
    metas = [m for m in iter_node_metas(data, include_root=False) if (m.is_leaf if only_leaves else True)]

    max_module_depth = 1
    for m in metas:
        # path = [root, mod1, mod2, ..., title]; 模块层为 path[1:-1]
        mod_len = max(len(m.path) - 2, 0)
        if mod_len > max_module_depth:
            max_module_depth = mod_len

    headers = ["画布"] + [f"模块层级{i}" for i in range(1, max_module_depth + 1)] + [
        "用例标题",
        "优先级",
        "复选框状态",
        "标签",
        "备注",
        "链接",
    ]

    rows: List[List[str]] = []
    for m in metas:
        mods = m.path[1:-1]
        mods = mods + [""] * (max_module_depth - len(mods))
        task_text = {"todo": "未完成", "done": "已完成"}.get(m.task_status or "", "")
        rows.append([
            m.sheet_title,
            *mods,
            m.title,
            m.priority_text,
            task_text,
            ", ".join(m.labels),
            m.note,
            m.href,
        ])
    return headers, rows


def run(
    src_path: str | Path,
    output_path: Optional[str | Path] = None,
    only_leaves: bool = True,
) -> Tuple[Path, str]:
    try:
        import openpyxl
        from openpyxl.styles import Alignment, Font, PatternFill
    except ImportError as exc:
        raise RuntimeError("缺少依赖 openpyxl，请先运行：pip install openpyxl") from exc

    headers, rows = _collect_rows(src_path, only_leaves=only_leaves)
    dst = ensure_parent_dir(output_path or default_output_path(src_path, "_测试用例", ext=".xlsx"))

    wb = openpyxl.Workbook()
    ws = wb.active
    ws.title = "测试用例"

    header_fill = PatternFill(start_color="2563EB", end_color="2563EB", fill_type="solid")
    header_font = Font(color="FFFFFF", bold=True)
    ws.append(headers)
    for col_idx in range(1, len(headers) + 1):
        cell = ws.cell(row=1, column=col_idx)
        cell.fill = header_fill
        cell.font = header_font
        cell.alignment = Alignment(horizontal="center", vertical="center")

    prio_colors = {
        "P1": "FEE2E2",
        "P2": "FFEDD5",
        "P3": "FEF9C3",
    }
    prio_col = headers.index("优先级") + 1
    for r_idx, row in enumerate(rows, start=2):
        ws.append(row)
        p_val = row[prio_col - 1]
        if p_val in prio_colors:
            ws.cell(row=r_idx, column=prio_col).fill = PatternFill(
                start_color=prio_colors[p_val], end_color=prio_colors[p_val], fill_type="solid"
            )

    ws.freeze_panes = "A2"
    ws.auto_filter.ref = ws.dimensions

    # 合理设置列宽
    for col_idx, h in enumerate(headers, start=1):
        col_letter = openpyxl.utils.get_column_letter(col_idx)
        max_len = len(h) * 2
        for row in rows[:300]:
            val = str(row[col_idx - 1])
            width_est = sum(2 if ord(ch) > 127 else 1 for ch in val)
            if width_est > max_len:
                max_len = width_est
        ws.column_dimensions[col_letter].width = min(max(max_len + 2, 10), 60)

    wb.save(dst)
    return dst, f"已导出 Excel：{dst.name}（共 {len(rows)} 行）"
