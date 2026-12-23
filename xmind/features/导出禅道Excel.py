# -*- coding: utf-8 -*-
"""导出禅道 / 标准测试平台 Excel（.xlsx）— 自动识别前置条件、操作步骤、预期结果、优先级、缺陷ID、测试结果。"""

from __future__ import annotations

from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

from core.xmind_io import (
    default_output_path,
    ensure_parent_dir,
    get_attached,
    get_labels,
    get_note,
    get_priorities,
    get_task_status,
    load_xmind_data,
)

_FIELD_ALIASES = {
    "前置条件": "precondition",
    "前置": "precondition",
    "操作步骤": "steps",
    "测试步骤": "steps",
    "步骤": "steps",
    "预期结果": "expected",
    "预期": "expected",
    "实际结果": "actual",
    "测试结果": "result",
    "缺陷id": "bug_id",
    "缺陷": "bug_id",
    "备注": "note",
    "优先级": "priority",
}


def _node_role(node: Dict[str, Any]) -> Optional[str]:
    for lb in get_labels(node):
        key = lb.strip().lower()
        if key in _FIELD_ALIASES:
            return _FIELD_ALIASES[key]
    title = str(node.get("title", "")).strip()
    for prefix, role in (("前置条件", "precondition"), ("操作步骤", "steps"), ("测试步骤", "steps"), ("预期结果", "expected")):
        if title.startswith(prefix + ":") or title.startswith(prefix + "："):
            return role
    return None


def _prio_num(node: Dict[str, Any]) -> str:
    ps = get_priorities(node)
    if ps:
        p = ps[0]
        return p[9:] if p.startswith("priority-") else p
    return "2"


def _status_text(node: Dict[str, Any]) -> str:
    markers = {str(m.get("markerId", "")) for m in (node.get("markers") or []) if isinstance(m, dict)}
    if markers & {"symbol-wrong", "flag-red", "tag-red"}:
        return "失败"
    ts = get_task_status(node)
    if ts == "done" or (markers & {"task-done", "symbol-right", "flag-green"}):
        return "通过"
    if ts == "todo" or (markers & {"task-start"}):
        return "待执行"
    return ""


def _collect_case_rows(src_path: str | Path) -> List[List[str]]:
    data, _, _ = load_xmind_data(src_path)
    rows: List[List[str]] = []

    def _walk(node: Dict[str, Any], trail: List[str]) -> None:
        title = str(node.get("title", "")).strip()
        children = get_attached(node)
        # Check if direct children carry structured QA labels (前置条件/操作步骤/预期结果...)
        child_roles = {c_idx: _node_role(c) for c_idx, c in enumerate(children) if isinstance(c, dict)}
        if children and any(r in ("precondition", "steps", "expected") for r in child_roles.values()):
            fields: Dict[str, List[str]] = {
                "precondition": [], "steps": [], "expected": [], "actual": [], "result": [], "bug_id": [], "note": [], "priority": []
            }
            for c_idx, c in enumerate(children):
                if not isinstance(c, dict):
                    continue
                role = child_roles.get(c_idx)
                ct = str(c.get("title", "")).strip()
                sub_texts = [str(sc.get("title", "")).strip() for sc in get_attached(c) if isinstance(sc, dict)]
                combined = "\n".join([ct] + sub_texts) if sub_texts else ct
                if role in fields:
                    fields[role].append(combined)
                else:
                    fields["steps"].append(combined)
            module = " / ".join(trail[1:]) if len(trail) > 1 else (trail[0] if trail else "")
            prio = fields["priority"][0] if fields["priority"] else _prio_num(node)
            res = fields["result"][0] if fields["result"] else _status_text(node)
            note = "\n".join(filter(None, [get_note(node)] + fields["note"]))
            rows.append([
                module,
                title,
                "\n".join(fields["precondition"]),
                "\n".join(fields["steps"]),
                "\n".join(fields["expected"]),
                prio,
                res,
                ", ".join(fields["bug_id"]),
                note,
            ])
            return

        cur = trail + [title]
        if not children:
            # Standard hierarchical mind map: parent = 用例/测试点, leaf = 预期结果 (or leaf = 用例标题)
            if len(cur) >= 3:
                module = " / ".join(cur[1:-2]) if len(cur) > 3 else cur[1]
                case_title = cur[-2]
                expected = title
                steps = cur[-2]
            else:
                module = cur[0] if cur else ""
                case_title = title
                steps = title
                expected = ""
            rows.append([
                module,
                case_title,
                "",
                steps,
                expected,
                _prio_num(node),
                _status_text(node),
                "",
                get_note(node),
            ])
            return

        for c in children:
            if isinstance(c, dict):
                _walk(c, cur)

    for sheet in data:
        root = sheet.get("rootTopic")
        if isinstance(root, dict):
            _walk(root, [])

    return rows


def run(
    src_path: str | Path,
    output_path: Optional[str | Path] = None,
) -> Tuple[Path, str]:
    import openpyxl
    from openpyxl.styles import Alignment, Font, PatternFill

    rows = _collect_case_rows(src_path)
    headers = ["所属模块", "用例标题", "前置条件", "步骤", "预期", "优先级", "执行结果", "缺陷ID", "备注"]
    dst = ensure_parent_dir(output_path or default_output_path(src_path, "_禅道用例", ext=".xlsx"))

    wb = openpyxl.Workbook()
    ws = wb.active
    ws.title = "禅道测试用例"

    header_fill = PatternFill(start_color="0F766E", end_color="0F766E", fill_type="solid")
    header_font = Font(color="FFFFFF", bold=True)
    ws.append(headers)
    for col_idx in range(1, len(headers) + 1):
        cell = ws.cell(row=1, column=col_idx)
        cell.fill = header_fill
        cell.font = header_font
        cell.alignment = Alignment(horizontal="center", vertical="center")

    res_colors = {"通过": "DCFCE7", "失败": "FEE2E2", "待执行": "FEF9C3"}
    for r_idx, row in enumerate(rows, start=2):
        ws.append(row)
        for c_idx in range(1, len(headers) + 1):
            ws.cell(row=r_idx, column=c_idx).alignment = Alignment(vertical="top", wrap_text=True)
        rv = row[6]
        if rv in res_colors:
            ws.cell(row=r_idx, column=7).fill = PatternFill(
                start_color=res_colors[rv], end_color=res_colors[rv], fill_type="solid"
            )

    ws.freeze_panes = "A2"
    ws.auto_filter.ref = ws.dimensions
    widths = [24, 34, 24, 36, 36, 10, 12, 14, 24]
    for col_idx, w in enumerate(widths, start=1):
        ws.column_dimensions[openpyxl.utils.get_column_letter(col_idx)].width = w

    wb.save(dst)
    return dst, f"已导出禅道/标准测试平台 Excel：{dst.name}（共 {len(rows)} 条用例）"
