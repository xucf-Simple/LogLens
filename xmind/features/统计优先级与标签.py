# -*- coding: utf-8 -*-
"""统计优先级与标签 — 输出各模块 P1~P9、复选框状态、标签、备注与外链汇总报告。"""

from __future__ import annotations

from collections import Counter, defaultdict
from pathlib import Path
from typing import Dict, List, Optional, Tuple

from core.xmind_io import default_output_path, ensure_parent_dir, iter_node_metas, load_xmind_data


def run(
    src_path: str | Path,
    output_path: Optional[str | Path] = None,
    save_report: bool = True,
) -> Tuple[Optional[Path], str]:
    data, _, _ = load_xmind_data(src_path)
    all_nodes = list(iter_node_metas(data, include_root=False))
    leaves = [m for m in all_nodes if m.is_leaf]

    prio_counter: Counter[str] = Counter()
    task_counter: Counter[str] = Counter()
    label_counter: Counter[str] = Counter()
    mod_stats: Dict[str, Counter[str]] = defaultdict(Counter)
    note_count = 0
    href_count = 0

    for m in leaves:
        mod_name = m.path[1] if len(m.path) >= 2 else "(顶层)"
        if m.priorities:
            for p in m.priorities:
                label = f"P{p[9:]}" if p.startswith("priority-") else p
                prio_counter[label] += 1
                mod_stats[mod_name][label] += 1
        else:
            prio_counter["未标注"] += 1
            mod_stats[mod_name]["未标注"] += 1
        mod_stats[mod_name]["总数"] += 1

        if m.task_status == "done":
            task_counter["已完成(done)"] += 1
        elif m.task_status == "todo":
            task_counter["未完成(todo)"] += 1
        else:
            task_counter["无复选框"] += 1

    for m in all_nodes:
        for lb in m.labels:
            label_counter[lb] += 1
        if m.note:
            note_count += 1
        if m.href:
            href_count += 1

    lines: List[str] = [
        f"=== Xmind 用例统计报告：{Path(src_path).name} ===",
        f"画布数：{len(data)}",
        f"节点总数（不含根）：{len(all_nodes)}",
        f"叶子用例数：{len(leaves)}",
        f"含备注节点数：{note_count}",
        f"含外链节点数：{href_count}",
        "",
        "【叶子用例优先级分布】",
    ]
    for k in sorted(prio_counter.keys(), key=lambda x: (x == "未标注", x)):
        cnt = prio_counter[k]
        pct = (cnt / len(leaves) * 100) if leaves else 0
        lines.append(f"  {k}: {cnt} ({pct:.1f}%)")

    lines += ["", "【复选框状态分布（叶子）】"]
    for k, cnt in task_counter.items():
        lines.append(f"  {k}: {cnt}")

    lines += ["", "【各模块分布】"]
    for mod_name, c in mod_stats.items():
        parts = [f"共 {c['总数']}"]
        for k in sorted(c.keys()):
            if k != "总数":
                parts.append(f"{k}:{c[k]}")
        lines.append(f"  - {mod_name} -> " + " | ".join(parts))

    if label_counter:
        lines += ["", "【标签分布（全部节点）】"]
        for lb, cnt in label_counter.most_common():
            lines.append(f"  #{lb}: {cnt}")

    report_text = "\n".join(lines)
    dst: Optional[Path] = None
    if save_report:
        dst = ensure_parent_dir(output_path or default_output_path(src_path, "_统计报告", ext=".txt"))
        dst.write_text(report_text, encoding="utf-8")

    return dst, report_text
