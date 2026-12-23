# -*- coding: utf-8 -*-
"""批量添加或移除标签 — 按关键词/正则为匹配节点批量添加或移除 label。"""

from __future__ import annotations

import re
from pathlib import Path
from typing import Optional, Tuple

from core.xmind_io import (
    default_output_path,
    ensure_parent_dir,
    get_labels,
    load_xmind_data,
    save_xmind_data,
    walk_topics,
)


def run(
    src_path: str | Path,
    label: str,
    mode: str = "add",  # "add" or "remove"
    keyword: str = "",
    use_regex: bool = False,
    only_leaves: bool = True,
    output_path: Optional[str | Path] = None,
) -> Tuple[Path, str]:
    lb = (label or "").strip()
    if not lb:
        raise ValueError("标签内容不能为空")
    pattern = re.compile(keyword) if (keyword and use_regex) else None
    data, extras, infos = load_xmind_data(src_path)
    changed = 0

    def _visit(node, path, is_leaf, depth):
        nonlocal changed
        if only_leaves and not is_leaf:
            return
        title = str(node.get("title", ""))
        if keyword:
            if pattern is not None:
                if not pattern.search(title):
                    return
            elif keyword not in title:
                return
        cur = get_labels(node)
        if mode == "add":
            if lb not in cur:
                cur.append(lb)
                node["labels"] = cur
                changed += 1
        elif mode == "remove":
            if lb in cur:
                new_cur = [x for x in cur if x != lb]
                if new_cur:
                    node["labels"] = new_cur
                else:
                    node.pop("labels", None)
                changed += 1
        else:
            raise ValueError(f"不支持的模式：{mode}")

    for sheet in data:
        root = sheet.get("rootTopic")
        if isinstance(root, dict):
            walk_topics(root, _visit, include_root=False)

    suffix = f"_加标签_{lb}" if mode == "add" else f"_去标签_{lb}"
    dst = ensure_parent_dir(output_path or default_output_path(src_path, suffix))
    save_xmind_data(dst, data, extras=extras, infos=infos)
    verb = "添加" if mode == "add" else "移除"
    return dst, f"已为 {changed} 个节点{verb}标签「{lb}」：{dst.name}"
