# -*- coding: utf-8 -*-
"""批量查找替换 — 支持普通文本或正则表达式批量替换节点标题（可选含备注）。"""

from __future__ import annotations

import re
from pathlib import Path
from typing import Optional, Tuple

from core.xmind_io import (
    default_output_path,
    ensure_parent_dir,
    load_xmind_data,
    save_xmind_data,
    walk_topics,
)


def run(
    src_path: str | Path,
    find_text: str,
    replace_text: str = "",
    use_regex: bool = False,
    include_notes: bool = False,
    output_path: Optional[str | Path] = None,
) -> Tuple[Path, str]:
    if not find_text:
        raise ValueError("查找内容不能为空")
    pattern = re.compile(find_text) if use_regex else None
    data, extras, infos = load_xmind_data(src_path)
    total_hits = 0

    def _replace_str(s: str) -> Tuple[str, int]:
        if pattern is not None:
            return pattern.subn(replace_text, s)
        cnt = s.count(find_text)
        return (s.replace(find_text, replace_text) if cnt else s), cnt

    def _visit(node, path, is_leaf, depth):
        nonlocal total_hits
        title = node.get("title")
        if isinstance(title, str):
            new_title, cnt = _replace_str(title)
            if cnt:
                node["title"] = new_title
                total_hits += cnt
        if include_notes and isinstance(node.get("notes"), dict):
            plain = node["notes"].get("plain")
            if isinstance(plain, dict) and isinstance(plain.get("content"), str):
                new_note, cnt = _replace_str(plain["content"])
                if cnt:
                    plain["content"] = new_note
                    total_hits += cnt

    for sheet in data:
        root = sheet.get("rootTopic")
        if isinstance(root, dict):
            walk_topics(root, _visit, include_root=True)

    dst = ensure_parent_dir(output_path or default_output_path(src_path, "_已替换"))
    save_xmind_data(dst, data, extras=extras, infos=infos)
    return dst, f"共替换 {total_hits} 处：{dst.name}"
