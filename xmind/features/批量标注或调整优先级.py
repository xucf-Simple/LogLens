# -*- coding: utf-8 -*-
"""批量标注或调整优先级 — 支持按关键词/正则批量设置、替换或清除 P1~P9 优先级图标。"""

from __future__ import annotations

import re
from pathlib import Path
from typing import Optional, Tuple

from core.xmind_io import (
    default_output_path,
    ensure_parent_dir,
    get_priorities,
    load_xmind_data,
    save_xmind_data,
    set_priority,
    walk_topics,
)


def run(
    src_path: str | Path,
    target_priority: Optional[int],
    keyword: str = "",
    use_regex: bool = False,
    only_leaves: bool = True,
    only_unlabeled: bool = False,
    match_old_priority: Optional[int] = None,
    output_path: Optional[str | Path] = None,
) -> Tuple[Path, str]:
    """
    target_priority: 1..9 表示设置为 P1..P9；None 表示清除优先级。
    match_old_priority: 若指定，则仅替换原本为该优先级的节点（如 P1 改 P2）。
    """
    pattern = re.compile(keyword) if (keyword and use_regex) else None
    data, extras, infos = load_xmind_data(src_path)
    changed = 0

    def _visit(node, path, is_leaf, depth):
        nonlocal changed
        if only_leaves and not is_leaf:
            return
        cur_prios = get_priorities(node)
        if only_unlabeled and cur_prios:
            return
        if match_old_priority is not None and f"priority-{match_old_priority}" not in cur_prios:
            return
        title = str(node.get("title", ""))
        if keyword:
            if pattern is not None:
                if not pattern.search(title):
                    return
            elif keyword not in title:
                return
        set_priority(node, target_priority)
        changed += 1

    for sheet in data:
        root = sheet.get("rootTopic")
        if isinstance(root, dict):
            walk_topics(root, _visit, include_root=False)

    suffix = f"_清除优先级" if target_priority is None else f"_标注P{target_priority}"
    dst = ensure_parent_dir(output_path or default_output_path(src_path, suffix))
    save_xmind_data(dst, data, extras=extras, infos=infos)
    action_desc = "清除优先级" if target_priority is None else f"设为 P{target_priority}"
    return dst, f"已{action_desc} {changed} 个节点：{dst.name}"
