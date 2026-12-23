# -*- coding: utf-8 -*-
"""导出测试执行报告 — 汇总通过/待测/未通过/疑问/重点风险项，生成可发群的 Markdown 测试执行日报。"""

from __future__ import annotations

from collections import Counter
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

from core.xmind_io import default_output_path, ensure_parent_dir, get_attached, get_note, get_priorities, get_task_status, load_xmind_data


def _collect_execution(src_path: str | Path) -> Dict[str, Any]:
    data, _, _ = load_xmind_data(src_path)
    passed: List[str] = []
    failed: List[str] = []
    pending: List[str] = []
    questions: List[str] = []
    risks: List[str] = []
    mod_pass: Counter[str] = Counter()
    mod_total: Counter[str] = Counter()
    total_leaves = 0

    def _walk(node: Dict[str, Any], path: List[str], sheet_name: str) -> None:
        nonlocal total_leaves
        title = str(node.get("title", "")).strip()
        cur = path + [title]
        markers = {str(m.get("markerId", "")) for m in (node.get("markers") or []) if isinstance(m, dict)}
        t_status = get_task_status(node)
        children = get_attached(node)
        full_path = " > ".join(cur[1:]) if len(cur) > 1 else title
        note = get_note(node)
        suffix = f"（备注：{note.splitlines()[0][:60]}）" if note else ""

        if "symbol-question" in markers:
            questions.append(full_path + suffix)
        if "symbol-exclam" in markers or "symbol-attention" in markers:
            risks.append(full_path + suffix)

        if not children:
            total_leaves += 1
            mod = cur[1] if len(cur) >= 2 else sheet_name
            mod_total[mod] += 1
            is_fail = bool(markers & {"symbol-wrong", "flag-red", "tag-red"})
            is_pass = (t_status == "done") or bool(markers & {"task-done", "symbol-right", "flag-green", "star-green"})
            is_todo = (t_status == "todo") or bool(markers & {"task-start", "task-pause"})
            if is_fail:
                failed.append(full_path + suffix)
            elif is_pass:
                passed.append(full_path)
                mod_pass[mod] += 1
            elif is_todo:
                pending.append(full_path)

        for c in children:
            if isinstance(c, dict):
                _walk(c, cur, sheet_name)

    for idx, sheet in enumerate(data):
        stitle = str(sheet.get("title") or f"画布 {idx + 1}")
        root = sheet.get("rootTopic")
        if isinstance(root, dict):
            _walk(root, [], stitle)

    executed = len(passed) + len(failed)
    pass_rate = (len(passed) / executed * 100.0) if executed else (len(passed) / total_leaves * 100.0 if total_leaves else 0.0)
    return {
        "fileName": Path(src_path).name,
        "totalLeaves": total_leaves,
        "passed": passed,
        "failed": failed,
        "pending": pending,
        "questions": questions,
        "risks": risks,
        "executed": executed,
        "passRate": round(pass_rate, 1),
        "modules": [
            {"name": mod, "total": tot, "passed": mod_pass[mod]}
            for mod, tot in mod_total.most_common()
        ],
    }


def run(
    src_path: str | Path,
    output_path: Optional[str | Path] = None,
) -> Tuple[Path, str]:
    info = _collect_execution(src_path)
    lines = [
        f"# 测试执行报告 · {Path(src_path).stem}",
        "",
        f"- **用例总数（叶子）**：{info['totalLeaves']}",
        f"- **已通过**：{len(info['passed'])}（执行通过率 {info['passRate']}%）",
        f"- **未通过 / 缺陷标记**：{len(info['failed'])}",
        f"- **待执行 / 进行中**：{len(info['pending'])}",
        f"- **待确认疑问（?）**：{len(info['questions'])}",
        f"- **重点风险项（⚠）**：{len(info['risks'])}",
        "",
        "## 各模块进度",
        "| 模块 | 总用例 | 已通过 | 进度 |",
        "| :--- | :---: | :---: | :---: |",
    ]
    for m in info["modules"]:
        pct = f"{(m['passed'] / m['total'] * 100):.0f}%" if m["total"] else "0%"
        lines.append(f"| {m['name']} | {m['total']} | {m['passed']} | {pct} |")

    if info["failed"]:
        lines += ["", f"## 未通过 / 阻塞项（{len(info['failed'])}）"]
        lines += [f"- ❌ {x}" for x in info["failed"]]
    if info["questions"]:
        lines += ["", f"## 待确认疑问项（{len(info['questions'])}）"]
        lines += [f"- ❓ {x}" for x in info["questions"]]
    if info["risks"]:
        lines += ["", f"## 重点与风险提醒（{len(info['risks'])}）"]
        lines += [f"- ⚠️ {x}" for x in info["risks"]]

    report_md = "\n".join(lines) + "\n"
    dst = ensure_parent_dir(output_path or default_output_path(src_path, "_执行报告", ext=".md"))
    dst.write_text(report_md, encoding="utf-8")
    summary = (
        f"已导出测试执行报告：{dst.name}（总 {info['totalLeaves']} / 通过 {len(info['passed'])} / "
        f"未通过 {len(info['failed'])} / 疑问 {len(info['questions'])} / 重点 {len(info['risks'])}）"
    )
    return dst, summary
