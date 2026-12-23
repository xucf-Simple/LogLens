# -*- coding: utf-8 -*-
"""导出 Word（.docx）— 纯标准库 OOXML 生成（Win / Mac 零 C 扩展依赖），保留标题层级、缩进列表、优先级配色、备注与外链。"""

from __future__ import annotations

import zipfile
from pathlib import Path
from typing import List, Optional, Tuple
from xml.sax.saxutils import escape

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

_CONTENT_TYPES = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
  <Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>
</Types>"""

_ROOT_RELS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>"""

_DOC_RELS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>"""

_STYLES_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:docDefaults>
    <w:rPrDefault>
      <w:rPr>
        <w:rFonts w:ascii="Microsoft YaHei UI" w:eastAsia="Microsoft YaHei UI" w:hAnsi="Microsoft YaHei UI"/>
        <w:sz w:val="21"/>
        <w:szCs w:val="21"/>
      </w:rPr>
    </w:rPrDefault>
  </w:docDefaults>
  <w:style w:type="paragraph" w:default="1" w:styleId="Normal">
    <w:name w:val="Normal"/>
    <w:pPr><w:spacing w:after="80" w:line="276" w:lineRule="auto"/></w:pPr>
  </w:style>
  <w:style w:type="paragraph" w:styleId="Heading1">
    <w:name w:val="heading 1"/>
    <w:basedOn w:val="Normal"/>
    <w:pPr><w:spacing w:before="240" w:after="120"/><w:outlineLvl w:val="0"/></w:pPr>
    <w:rPr><w:b/><w:color w:val="1D4ED8"/><w:sz w:val="36"/></w:rPr>
  </w:style>
  <w:style w:type="paragraph" w:styleId="Heading2">
    <w:name w:val="heading 2"/>
    <w:basedOn w:val="Normal"/>
    <w:pPr><w:spacing w:before="200" w:after="100"/><w:outlineLvl w:val="1"/></w:pPr>
    <w:rPr><w:b/><w:color w:val="1E293B"/><w:sz w:val="30"/></w:rPr>
  </w:style>
  <w:style w:type="paragraph" w:styleId="Heading3">
    <w:name w:val="heading 3"/>
    <w:basedOn w:val="Normal"/>
    <w:pPr><w:spacing w:before="160" w:after="80"/><w:outlineLvl w:val="2"/></w:pPr>
    <w:rPr><w:b/><w:color w:val="334155"/><w:sz w:val="26"/></w:rPr>
  </w:style>
  <w:style w:type="paragraph" w:styleId="Heading4">
    <w:name w:val="heading 4"/>
    <w:basedOn w:val="Normal"/>
    <w:pPr><w:spacing w:before="120" w:after="60"/><w:outlineLvl w:val="3"/></w:pPr>
    <w:rPr><w:b/><w:color w:val="475569"/><w:sz w:val="23"/></w:rPr>
  </w:style>
</w:styles>"""


def _xml_text(text: str) -> str:
    # Strip illegal XML 1.0 control characters
    cleaned = "".join(ch for ch in text if ch in ("\t", "\n", "\r") or ord(ch) >= 0x20)
    return escape(cleaned)


def _prio_tag(node) -> str:
    ps = get_priorities(node)
    if not ps:
        return ""
    return "[" + ",".join(f"P{p[9:]}" if p.startswith("priority-") else p for p in ps) + "] "


def _para_xml(
    text: str,
    style: Optional[str] = None,
    left_pt: float = 0.0,
    color_hex: Optional[str] = None,
    size_pt: Optional[float] = None,
    bold: bool = False,
) -> str:
    ppr_parts: List[str] = []
    if style:
        ppr_parts.append(f'<w:pStyle w:val="{style}"/>')
    if left_pt > 0:
        twips = int(round(left_pt * 20))
        ppr_parts.append(f'<w:ind w:left="{twips}"/>')
    ppr = f"<w:pPr>{''.join(ppr_parts)}</w:pPr>" if ppr_parts else ""

    rpr_parts: List[str] = []
    if bold:
        rpr_parts.append("<w:b/>")
    if color_hex:
        rpr_parts.append(f'<w:color w:val="{color_hex}"/>')
    if size_pt:
        half_pt = int(round(size_pt * 2))
        rpr_parts.append(f'<w:sz w:val="{half_pt}"/><w:szCs w:val="{half_pt}"/>')
    rpr = f"<w:rPr>{''.join(rpr_parts)}</w:rPr>" if rpr_parts else ""

    lines = text.splitlines() or [""]
    runs = []
    for idx, line in enumerate(lines):
        if idx > 0:
            runs.append("<w:r><w:br/></w:r>")
        runs.append(f'<w:r>{rpr}<w:t xml:space="preserve">{_xml_text(line)}</w:t></w:r>')
    return f"<w:p>{ppr}{''.join(runs)}</w:p>"


def run(
    src_path: str | Path,
    output_path: Optional[str | Path] = None,
) -> Tuple[Path, str]:
    data, _, _ = load_xmind_data(src_path)
    paragraphs: List[str] = []
    node_count = 0

    def _render(node, depth: int) -> None:
        nonlocal node_count
        title = str(node.get("title", ""))
        node_count += 1
        p_tag = _prio_tag(node)
        t_status = get_task_status(node)
        t_prefix = "☑ " if t_status == "done" else ("☐ " if t_status == "todo" else "")
        labels = get_labels(node)
        lb_text = ("  " + " ".join(f"#{x}" for x in labels)) if labels else ""
        full_text = f"{t_prefix}{p_tag}{title}{lb_text}"

        attached = get_attached(node)
        if depth <= 3 and attached:
            paragraphs.append(_para_xml(full_text, style=f"Heading{min(depth + 1, 4)}"))
        elif depth == 0:
            paragraphs.append(_para_xml(full_text, style="Heading1"))
        else:
            color = "B91C1C" if "priority-1" in get_priorities(node) else None
            paragraphs.append(
                _para_xml("• " + full_text, left_pt=max(depth - 1, 0) * 14.0, color_hex=color)
            )

        note = get_note(node)
        if note:
            paragraphs.append(
                _para_xml(f"备注：{note}", left_pt=max(depth, 0) * 14.0 + 10.0, color_hex="4B5563", size_pt=9.5)
            )

        href = get_href(node)
        if href:
            paragraphs.append(
                _para_xml(f"链接：{href}", left_pt=max(depth, 0) * 14.0 + 10.0, color_hex="2563EB", size_pt=9.5)
            )

        for c in attached:
            if isinstance(c, dict):
                _render(c, depth + 1)

    for idx, sheet in enumerate(data):
        if idx > 0:
            paragraphs.append('<w:p><w:r><w:br w:type="page"/></w:r></w:p>')
        root = sheet.get("rootTopic")
        if isinstance(root, dict):
            _render(root, 0)

    document_xml = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">'
        "<w:body>"
        + "".join(paragraphs)
        + '<w:sectPr><w:pgSz w:w="11906" w:h="16838"/>'
        '<w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440"/></w:sectPr>'
        "</w:body></w:document>"
    )

    dst = ensure_parent_dir(output_path or default_output_path(src_path, "", ext=".docx"))
    with zipfile.ZipFile(dst, "w", zipfile.ZIP_DEFLATED) as zf:
        zf.writestr("[Content_Types].xml", _CONTENT_TYPES)
        zf.writestr("_rels/.rels", _ROOT_RELS)
        zf.writestr("word/_rels/document.xml.rels", _DOC_RELS)
        zf.writestr("word/styles.xml", _STYLES_XML)
        zf.writestr("word/document.xml", document_xml)

    return dst, f"已导出 Word：{dst.name}（共 {node_count} 个节点）"
