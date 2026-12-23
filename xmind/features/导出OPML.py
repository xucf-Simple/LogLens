# -*- coding: utf-8 -*-
"""导出 OPML（.opml）— 标准 XML 大纲格式，兼容各类思维导图/大纲软件。"""

from __future__ import annotations

import xml.etree.ElementTree as ET
from pathlib import Path
from typing import Optional, Tuple

from core.xmind_io import (
    default_output_path,
    ensure_parent_dir,
    get_attached,
    get_href,
    get_note,
    get_priorities,
    load_xmind_data,
)


def run(
    src_path: str | Path,
    output_path: Optional[str | Path] = None,
) -> Tuple[Path, str]:
    data, _, _ = load_xmind_data(src_path)
    opml = ET.Element("opml", version="2.0")
    head = ET.SubElement(opml, "head")
    title_el = ET.SubElement(head, "title")
    title_el.text = Path(src_path).stem
    body = ET.SubElement(opml, "body")
    node_count = 0

    def _build(parent_el, node):
        nonlocal node_count
        node_count += 1
        title = str(node.get("title", ""))
        ps = get_priorities(node)
        if ps:
            title = f"[{','.join('P' + p[9:] if p.startswith('priority-') else p for p in ps)}] {title}"
        attrs = {"text": title}
        note = get_note(node)
        if note:
            attrs["_note"] = note
        href = get_href(node)
        if href:
            attrs["url"] = href
        el = ET.SubElement(parent_el, "outline", attrs)
        for c in get_attached(node):
            if isinstance(c, dict):
                _build(el, c)

    for sheet in data:
        root = sheet.get("rootTopic")
        if isinstance(root, dict):
            _build(body, root)

    ET.indent(opml, space="  ")
    dst = ensure_parent_dir(output_path or default_output_path(src_path, "", ext=".opml"))
    tree = ET.ElementTree(opml)
    tree.write(dst, encoding="utf-8", xml_declaration=True)
    return dst, f"已导出 OPML：{dst.name}（共 {node_count} 个节点）"
