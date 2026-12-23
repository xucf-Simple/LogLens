# -*- coding: utf-8 -*-
"""版本对比 Diff — 对比两个 .xmind 文件，输出新增、删除、修改节点报告（.txt）。"""

from __future__ import annotations

from collections import defaultdict
from pathlib import Path
from typing import Dict, List, Optional, Tuple

from core.xmind_io import NodeMeta, default_output_path, ensure_parent_dir, iter_node_metas, load_xmind_data


def _index_file(path: str | Path) -> Dict[str, List[NodeMeta]]:
    data, _, _ = load_xmind_data(path)
    idx: Dict[str, List[NodeMeta]] = defaultdict(list)
    for m in iter_node_metas(data, include_root=False):
        if m.is_leaf:
            key = f"{m.sheet_title} > " + " > ".join(m.path[1:])
            idx[key].append(m)
    return idx


def run(
    old_path: str | Path,
    new_path: str | Path,
    output_path: Optional[str | Path] = None,
) -> Tuple[Path, str]:
    old_idx = _index_file(old_path)
    new_idx = _index_file(new_path)

    old_keys = set(old_idx.keys())
    new_keys = set(new_idx.keys())

    added = sorted(new_keys - old_keys)
    removed = sorted(old_keys - new_keys)
    modified: List[str] = []

    for k in sorted(old_keys & new_keys):
        o = old_idx[k][0]
        n = new_idx[k][0]
        diffs: List[str] = []
        if o.priority_text != n.priority_text:
            diffs.append(f"优先级 {o.priority_text or '无'} → {n.priority_text or '无'}")
        if (o.task_status or "") != (n.task_status or ""):
            diffs.append(f"复选框 {o.task_status or '无'} → {n.task_status or '无'}")
        if o.labels != n.labels:
            diffs.append(f"标签 {o.labels} → {n.labels}")
        if o.note != n.note:
            diffs.append("备注已变更")
        if o.href != n.href:
            diffs.append(f"链接 {o.href or '无'} → {n.href or '无'}")
        if len(old_idx[k]) != len(new_idx[k]):
            diffs.append(f"同名数量 {len(old_idx[k])} → {len(new_idx[k])}")
        if diffs:
            modified.append(f"{k}  [" + "；".join(diffs) + "]")

    lines = [
        "=== Xmind 版本对比报告（Diff） ===",
        f"旧版本：{Path(old_path).name}",
        f"新版本：{Path(new_path).name}",
        f"新增叶子用例：{len(added)} | 删除：{len(removed)} | 属性变更：{len(modified)}",
        "",
        f"【新增（+{len(added)}）】",
    ]
    lines += [f"  + {k}" for k in added] or ["  （无）"]
    lines += ["", f"【删除（-{len(removed)}）】"]
    lines += [f"  - {k}" for k in removed] or ["  （无）"]
    lines += ["", f"【变更（~{len(modified)}）】"]
    lines += [f"  ~ {m}" for m in modified] or ["  （无）"]

    dst = ensure_parent_dir(
        output_path or default_output_path(new_path, f"_对比_{Path(old_path).stem}", ext=".txt")
    )
    dst.write_text("\n".join(lines), encoding="utf-8")
    summary = f"对比完成：新增 {len(added)} / 删除 {len(removed)} / 变更 {len(modified)}（已保存 {dst.name}）"
    return dst, summary
