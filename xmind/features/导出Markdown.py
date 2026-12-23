# -*- coding: utf-8 -*-
"""导出 Markdown（.md）— 支持标题模式或缩进列表模式，保留优先级、复选框、标签、备注和外链。"""

from __future__ import annotations

from pathlib import Path
from typing import List, Optional, Tuple

from core.xmind_io import (
    default_output_path,
    ensure_parent_dir,
    get_attached,
    get_href,
    get_labels,
    get_note,
    get_priorities,
    get_task_status,
    load_xmind_data,
)


def run(
    src_path: str | Path,
    output_path: Optional[str | Path] = None,
    style: str = "heading",  # "heading"（前4层用#标题） or "bullet"（纯缩进列表）
) -> Tuple[Path, str]:
    data, _, _ = load_xmind_data(src_path)
    lines: List[str] = []
    node_count = 0

    def _render(node, depth: int):
        nonlocal node_count
        node_count += 1
        title = str(node.get("title", "")).replace("\n", " ")
        ps = get_priorities(node)
        p_tag = ("`" + ",".join(f"P{p[9:]}" if p.startswith("priority-") else p for p in ps) + "` ") if ps else ""
        t_status = get_task_status(node)
        checkbox = "[x] " if t_status == "done" else ("[ ] " if t_status == "todo" else "")
        labels = get_labels(node)
        lb_tag = (" " + " ".join(f"`#{x}`" for x in labels)) if labels else ""
        href = get_href(node)
        display_title = f"[{title}]({href})" if href else title

        if style == "heading" and depth <= 3:
            prefix = "#" * (depth + 1) + " "
            lines.append(f"{prefix}{checkbox}{p_tag}{display_title}{lb_tag}")
            lines.append("")
        else:
            indent_lvl = max(depth - 4, 0) if style == "heading" else depth
            indent = "  " * indent_lvl
            lines.append(f"{indent}- {checkbox}{p_tag}{display_title}{lb_tag}")

        note = get_note(node)
        if note:
            note_indent = "  " * (max(depth - 4, 0) + 1 if style == "heading" else depth + 1)
            for nl in note.splitlines():
                lines.append(f"{note_indent}> {nl}")

        for c in get_attached(node):
            if isinstance(c, dict):
                _render(c, depth + 1)

    for idx, sheet in enumerate(data):
        if idx > 0:
            lines += ["", "---", ""]
        root = sheet.get("rootTopic")
        if isinstance(root, dict):
            _render(root, 0)

    dst = ensure_parent_dir(output_path or default_output_path(src_path, "", ext=".md"))
    dst.write_text("\n".join(lines).rstrip() + "\n", encoding="utf-8")
    return dst, f"已导出 Markdown：{dst.name}（共 {node_count} 个节点）"
