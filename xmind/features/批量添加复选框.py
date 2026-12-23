# -*- coding: utf-8 -*-
"""批量添加复选框 — 给叶子节点（或全部节点）添加待办复选框。"""

from __future__ import annotations

from pathlib import Path
from typing import Optional, Tuple

from core.xmind_io import (
    add_task_extension,
    default_output_path,
    ensure_parent_dir,
    load_xmind_data,
    save_xmind_data,
    walk_topics,
)


def run(
    src_path: str | Path,
    output_path: Optional[str | Path] = None,
    only_leaves: bool = True,
    status: str = "todo",
) -> Tuple[Path, str]:
    data, extras, infos = load_xmind_data(src_path)
    added = 0

    def _visit(node, path, is_leaf, depth):
        nonlocal added
        if (not only_leaves or is_leaf) and add_task_extension(node, status=status):
            added += 1

    for sheet in data:
        root = sheet.get("rootTopic")
        if isinstance(root, dict):
            walk_topics(root, _visit, include_root=False)

    dst = ensure_parent_dir(output_path or default_output_path(src_path, "_加复选框"))
    save_xmind_data(dst, data, extras=extras, infos=infos)
    return dst, f"已新增 {added} 个复选框：{dst.name}"
