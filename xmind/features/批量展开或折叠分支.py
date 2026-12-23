# -*- coding: utf-8 -*-
"""批量展开或折叠分支 — 一键展开全部节点，或按层级折叠分支。"""

from __future__ import annotations

from pathlib import Path
from typing import Optional, Tuple

from core.xmind_io import (
    default_output_path,
    ensure_parent_dir,
    get_attached,
    load_xmind_data,
    save_xmind_data,
    walk_topics,
)


def run(
    src_path: str | Path,
    action: str = "expand",  # "expand" or "fold"
    fold_min_depth: int = 1,
    output_path: Optional[str | Path] = None,
) -> Tuple[Path, str]:
    data, extras, infos = load_xmind_data(src_path)
    changed = 0

    def _visit(node, path, is_leaf, depth):
        nonlocal changed
        if action == "expand":
            if node.get("branch") == "folded":
                node.pop("branch", None)
                changed += 1
        elif action == "fold":
            if depth >= fold_min_depth and get_attached(node):
                if node.get("branch") != "folded":
                    node["branch"] = "folded"
                    changed += 1
        else:
            raise ValueError(f"不支持的操作：{action}（请使用 expand 或 fold）")

    for sheet in data:
        root = sheet.get("rootTopic")
        if isinstance(root, dict):
            walk_topics(root, _visit, include_root=True)

    suffix = "_全部展开" if action == "expand" else "_全部折叠"
    dst = ensure_parent_dir(output_path or default_output_path(src_path, suffix))
    save_xmind_data(dst, data, extras=extras, infos=infos)
    label = "展开" if action == "expand" else "折叠"
    return dst, f"已{label} {changed} 个分支：{dst.name}"
