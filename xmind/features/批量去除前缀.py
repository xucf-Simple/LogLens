# -*- coding: utf-8 -*-
"""批量去除前缀 — 快捷清除【补充】、【待确认】、自定义前缀或开头的数字编号。"""

from __future__ import annotations

import re
from pathlib import Path
from typing import List, Optional, Tuple

from core.xmind_io import (
    default_output_path,
    ensure_parent_dir,
    load_xmind_data,
    save_xmind_data,
    walk_topics,
)

DEFAULT_PREFIXES = ["【补充】", "【新增】", "【待确认】", "【优化】"]


def run(
    src_path: str | Path,
    prefixes: Optional[List[str]] = None,
    strip_leading_numbers: bool = False,
    output_path: Optional[str | Path] = None,
) -> Tuple[Path, str]:
    pfxs = [p for p in (prefixes if prefixes is not None else DEFAULT_PREFIXES) if p]
    data, extras, infos = load_xmind_data(src_path)
    changed = 0

    def _visit(node, path, is_leaf, depth):
        nonlocal changed
        title = node.get("title")
        if not isinstance(title, str):
            return
        new_title = title
        for p in pfxs:
            new_title = new_title.replace(p, "")
        if strip_leading_numbers:
            new_title = re.sub(r"^\s*\d+[\.\、\-\)\s]+", "", new_title)
        new_title = new_title.strip() if new_title != title else title
        if new_title != title:
            node["title"] = new_title
            changed += 1

    for sheet in data:
        root = sheet.get("rootTopic")
        if isinstance(root, dict):
            walk_topics(root, _visit, include_root=True)

    dst = ensure_parent_dir(output_path or default_output_path(src_path, "_去前缀"))
    save_xmind_data(dst, data, extras=extras, infos=infos)
    return dst, f"已清理 {changed} 个节点的前缀：{dst.name}"
