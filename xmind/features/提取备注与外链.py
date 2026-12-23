# -*- coding: utf-8 -*-
"""提取备注与外链 — 汇总导出所有节点中的备注、超链接及标签为 Markdown 或 CSV。"""

from __future__ import annotations

import csv
from pathlib import Path
from typing import Optional, Tuple

from core.xmind_io import default_output_path, ensure_parent_dir, iter_node_metas, load_xmind_data


def run(
    src_path: str | Path,
    output_path: Optional[str | Path] = None,
    fmt: str = "md",  # "md" or "csv"
) -> Tuple[Path, str]:
    data, _, _ = load_xmind_data(src_path)
    items = [
        m for m in iter_node_metas(data, include_root=True)
        if m.note or m.href or m.labels
    ]

    ext = ".csv" if fmt == "csv" else ".md"
    dst = ensure_parent_dir(output_path or default_output_path(src_path, "_备注与外链", ext=ext))

    if fmt == "csv":
        with open(dst, "w", encoding="utf-8-sig", newline="") as f:
            writer = csv.writer(f)
            writer.writerow(["画布", "路径", "节点标题", "优先级", "标签", "备注", "链接"])
            for m in items:
                writer.writerow([
                    m.sheet_title,
                    " > ".join(m.path),
                    m.title,
                    m.priority_text,
                    ", ".join(m.labels),
                    m.note,
                    m.href,
                ])
    else:
        lines = [f"# {Path(src_path).stem} — 备注、外链与标签汇总", "", f"共提取 **{len(items)}** 个节点。", ""]
        for m in items:
            lines.append(f"## {m.title}")
            lines.append(f"- **路径**：`{m.sheet_title} > {' > '.join(m.path)}`")
            if m.priority_text:
                lines.append(f"- **优先级**：{m.priority_text}")
            if m.labels:
                lines.append(f"- **标签**：" + " ".join(f"`#{lb}`" for lb in m.labels))
            if m.href:
                lines.append(f"- **链接**：<{m.href}>")
            if m.note:
                lines.append(f"- **备注**：\n\n> " + m.note.replace("\n", "\n> "))
            lines.append("")
        dst.write_text("\n".join(lines), encoding="utf-8")

    return dst, f"已提取 {len(items)} 条含备注/外链/标签的节点：{dst.name}"
