# -*- coding: utf-8 -*-
"""按优先级筛选导出 — 保留匹配优先级/标签的分支路径，生成精简版 .xmind（如 P1 冒烟集）。"""

from __future__ import annotations

import copy
from pathlib import Path
from typing import Any, Dict, List, Optional, Set, Tuple

from core.xmind_io import (
    default_output_path,
    ensure_parent_dir,
    get_attached,
    get_labels,
    get_priorities,
    load_xmind_data,
    save_xmind_data,
)


def _node_matches(node: Dict[str, Any], prio_set: Set[str], label_set: Set[str]) -> bool:
    prio_ok = True if not prio_set else bool(set(get_priorities(node)) & prio_set)
    label_ok = True if not label_set else bool(set(get_labels(node)) & label_set)
    return prio_ok and label_ok


def _filter_subtree(
    node: Dict[str, Any],
    prio_set: Set[str],
    label_set: Set[str],
) -> Tuple[Optional[Dict[str, Any]], int]:
    attached = get_attached(node)
    kept_children: List[Dict[str, Any]] = []
    matched_count = 0

    for child in attached:
        filtered_child, c_cnt = _filter_subtree(child, prio_set, label_set)
        if filtered_child is not None:
            kept_children.append(filtered_child)
            matched_count += c_cnt

    self_match = _node_matches(node, prio_set, label_set) and (not attached)
    if self_match or kept_children:
        new_node = copy.deepcopy(node)
        if kept_children:
            new_node.setdefault("children", {})["attached"] = kept_children
        elif "children" in new_node and isinstance(new_node["children"], dict):
            new_node["children"].pop("attached", None)
            if not new_node["children"]:
                new_node.pop("children", None)
        return new_node, matched_count + (1 if self_match else 0)
    return None, 0


def run(
    src_path: str | Path,
    priorities: Optional[List[int]] = None,
    labels: Optional[List[str]] = None,
    output_path: Optional[str | Path] = None,
) -> Tuple[Path, str]:
    prio_set = {f"priority-{p}" for p in (priorities or []) if 1 <= p <= 9}
    label_set = {x.strip() for x in (labels or []) if x.strip()}
    if not prio_set and not label_set:
        raise ValueError("请至少指定一个优先级（如 P1）或标签")

    data, extras, infos = load_xmind_data(src_path)
    new_sheets: List[Dict[str, Any]] = []
    total_matched = 0

    for sheet in data:
        root = sheet.get("rootTopic")
        if not isinstance(root, dict):
            continue
        filtered_root, cnt = _filter_subtree(root, prio_set, label_set)
        if filtered_root is None:
            # 保留空根防止空画布异常
            continue
        new_sheet = copy.deepcopy(sheet)
        new_sheet["rootTopic"] = filtered_root
        new_sheets.append(new_sheet)
        total_matched += cnt

    if not new_sheets:
        raise ValueError("没有找到符合筛选条件的节点，未生成文件")

    tag_parts = [f"P{p}" for p in sorted(priorities or [])] + sorted(label_set)
    suffix = "_" + "_".join(tag_parts[:4]) + "筛选"
    dst = ensure_parent_dir(output_path or default_output_path(src_path, suffix, ext=".xmind"))
    save_xmind_data(dst, new_sheets, extras=extras, infos=infos)
    return dst, f"已筛选导出：{dst.name}（命中 {total_matched} 条叶子用例）"
