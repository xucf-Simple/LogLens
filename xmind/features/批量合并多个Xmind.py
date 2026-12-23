# -*- coding: utf-8 -*-
"""批量合并多个 Xmind — 可按「多画布（Sheet）」合并，或合并到「同一中心主题」下。"""

from __future__ import annotations

from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

from core.xmind_io import (
    build_minimal_sheet,
    clone_topic_with_new_ids,
    ensure_parent_dir,
    load_xmind_data,
    new_id,
    save_xmind_data,
)


def run(
    src_paths: List[str | Path],
    output_path: Optional[str | Path] = None,
    mode: str = "sheets",  # "sheets"（保留独立画布） or "single_root"（合并到一个中心主题下）
    merged_root_title: str = "合并导图汇总",
) -> Tuple[Path, str]:
    paths = [Path(p) for p in src_paths if Path(p).exists()]
    if len(paths) < 2:
        raise ValueError("请至少选择 2 个有效的 .xmind 文件进行合并")

    if mode == "sheets":
        merged_sheets: List[Dict[str, Any]] = []
        used_titles = set()
        for p in paths:
            data, _, _ = load_xmind_data(p)
            for idx, sheet in enumerate(data):
                s = clone_topic_with_new_ids(sheet)
                s["id"] = new_id()
                base_title = sheet.get("title") or f"画布{idx + 1}"
                title = f"{p.stem}-{base_title}" if len(data) > 1 else p.stem
                final_title = title
                n = 2
                while final_title in used_titles:
                    final_title = f"{title}_{n}"
                    n += 1
                used_titles.add(final_title)
                s["title"] = final_title
                merged_sheets.append(s)
        total_units = len(merged_sheets)
    elif mode == "single_root":
        attached: List[Dict[str, Any]] = []
        for p in paths:
            data, _, _ = load_xmind_data(p)
            for sheet in data:
                root = sheet.get("rootTopic")
                if isinstance(root, dict):
                    cloned_root = clone_topic_with_new_ids(root)
                    cloned_root.pop("structureClass", None)
                    cloned_root.pop("class", None)
                    attached.append(cloned_root)
        merged_sheets = [build_minimal_sheet("合并汇总", merged_root_title, attached)]
        total_units = len(attached)
    else:
        raise ValueError(f"不支持的合并模式：{mode}")

    dst = ensure_parent_dir(output_path or (paths[0].parent / "合并汇总.xmind"))
    save_xmind_data(dst, merged_sheets)
    mode_desc = "多画布" if mode == "sheets" else "单中心主题"
    return dst, f"已按「{mode_desc}」合并 {len(paths)} 个文件（共 {total_units} 个分支/画布）：{dst.name}"
