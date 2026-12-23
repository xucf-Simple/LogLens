# -*- coding: utf-8 -*-
"""批量移除复选框 — 删除所有 org.xmind.ui.task 扩展，保留优先级及其他内容。"""

from __future__ import annotations

from pathlib import Path
from typing import Optional, Tuple

from core.xmind_io import (
    default_output_path,
    ensure_parent_dir,
    load_xmind_data,
    remove_task_extension,
    save_xmind_data,
    walk_topics,
)


def run(
    src_path: str | Path,
    output_path: Optional[str | Path] = None,
) -> Tuple[Path, str]:
    data, extras, infos = load_xmind_data(src_path)
    removed = 0

    def _visit(node, path, is_leaf, depth):
        nonlocal removed
        removed += remove_task_extension(node)

    for sheet in data:
        root = sheet.get("rootTopic")
        if isinstance(root, dict):
            walk_topics(root, _visit, include_root=True)

    dst = ensure_parent_dir(output_path or default_output_path(src_path, "_无复选框"))
    save_xmind_data(dst, data, extras=extras, infos=infos)
    return dst, f"已移除 {removed} 个复选框：{dst.name}"
