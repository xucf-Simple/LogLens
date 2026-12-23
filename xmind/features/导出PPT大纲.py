# -*- coding: utf-8 -*-
"""导出 PPT 大纲（.pptx）— 纯标准库 OOXML 生成（Win / Mac 零 C 扩展依赖），自动拆分封面页与分支内容页。"""

from __future__ import annotations

import zipfile
from pathlib import Path
from typing import List, Optional, Tuple
from xml.sax.saxutils import escape

from core.xmind_io import (
    default_output_path,
    ensure_parent_dir,
    get_attached,
    get_priorities,
    load_xmind_data,
)


def _xml_text(text: str) -> str:
    cleaned = "".join(ch for ch in text if ch in ("\t", "\n", "\r") or ord(ch) >= 0x20)
    return escape(cleaned)


def _format_title(node) -> str:
    ps = get_priorities(node)
    p_tag = ("[" + ",".join(f"P{p[9:]}" if p.startswith("priority-") else p for p in ps) + "] ") if ps else ""
    return p_tag + str(node.get("title", "")).replace("\n", " ")


def _flatten_bullets(node, depth: int = 0) -> List[Tuple[str, int]]:
    out: List[Tuple[str, int]] = []
    for c in get_attached(node):
        if isinstance(c, dict):
            out.append((_format_title(c), depth))
            out.extend(_flatten_bullets(c, depth + 1))
    return out


_ROOT_RELS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="ppt/presentation.xml"/>
</Relationships>"""

_SLIDE_LAYOUT_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sldLayout xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
             xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"
             xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" type="blank" preserve="1">
  <p:cSld name="Blank"><p:spTree>
    <p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>
    <p:grpSpPr/>
  </p:spTree></p:cSld>
</p:sldLayout>"""

_SLIDE_LAYOUT_RELS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster" Target="../slideMasters/slideMaster1.xml"/>
</Relationships>"""

_SLIDE_MASTER_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sldMaster xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
             xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"
             xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
  <p:cSld><p:bg><p:bgPr><a:solidFill><a:srgbClr val="FFFFFF"/></a:solidFill><a:effectLst/></p:bgPr></p:bg>
    <p:spTree>
      <p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>
      <p:grpSpPr/>
    </p:spTree>
  </p:cSld>
  <p:clrMap bg1="lt1" tx1="dk1" bg2="lt2" tx2="dk2" accent1="accent1" accent2="accent2" accent3="accent3" accent4="accent4" accent5="accent5" accent6="accent6" hlink="hlink" folHlink="folHlink"/>
  <p:sldLayoutIdLst><p:sldLayoutId id="2147483649" r:id="rId1"/></p:sldLayoutIdLst>
</p:sldMaster>"""

_SLIDE_MASTER_RELS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout" Target="../slideLayouts/slideLayout1.xml"/>
  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/theme" Target="../theme/theme1.xml"/>
</Relationships>"""

_THEME_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<a:theme xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" name="LogLens">
  <a:themeElements>
    <a:clrScheme name="LogLens">
      <a:dk1><a:srgbClr val="181C25"/></a:dk1><a:lt1><a:srgbClr val="FFFFFF"/></a:lt1>
      <a:dk2><a:srgbClr val="334155"/></a:dk2><a:lt2><a:srgbClr val="F8FAFC"/></a:lt2>
      <a:accent1><a:srgbClr val="2563EB"/></a:accent1><a:accent2><a:srgbClr val="10B981"/></a:accent2>
      <a:accent3><a:srgbClr val="F59E0B"/></a:accent3><a:accent4><a:srgbClr val="EF4444"/></a:accent4>
      <a:accent5><a:srgbClr val="8B5CF6"/></a:accent5><a:accent6><a:srgbClr val="06B6D4"/></a:accent6>
      <a:hlink><a:srgbClr val="2563EB"/></a:hlink><a:folHlink><a:srgbClr val="7C3AED"/></a:folHlink>
    </a:clrScheme>
    <a:fontScheme name="LogLens">
      <a:majorFont><a:latin typeface="Microsoft YaHei UI"/><a:ea typeface="Microsoft YaHei UI"/><a:cs typeface="Microsoft YaHei UI"/></a:majorFont>
      <a:minorFont><a:latin typeface="Microsoft YaHei UI"/><a:ea typeface="Microsoft YaHei UI"/><a:cs typeface="Microsoft YaHei UI"/></a:minorFont>
    </a:fontScheme>
    <a:fmtScheme name="LogLens">
      <a:fillStyleLst><a:solidFill><a:schemeClr val="phClr"/></a:solidFill></a:fillStyleLst>
      <a:lnStyleLst><a:ln w="9525"><a:solidFill><a:schemeClr val="phClr"/></a:solidFill></a:ln></a:lnStyleLst>
      <a:effectStyleLst><a:effectStyle><a:effectLst/></a:effectStyle></a:effectStyleLst>
      <a:bgFillStyleLst><a:solidFill><a:schemeClr val="phClr"/></a:solidFill></a:bgFillStyleLst>
    </a:fmtScheme>
  </a:themeElements>
</a:theme>"""

_SLIDE_RELS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout" Target="../slideLayouts/slideLayout1.xml"/>
</Relationships>"""


def _textbox_xml(shape_id: int, name: str, x: int, y: int, cx: int, cy: int, paragraphs_xml: str) -> str:
    return (
        f'<p:sp><p:nvSpPr><p:cNvPr id="{shape_id}" name="{_xml_text(name)}"/>'
        f'<p:cNvSpPr txBox="1"/><p:nvPr/></p:nvSpPr>'
        f'<p:spPr><a:xfrm><a:off x="{x}" y="{y}"/><a:ext cx="{cx}" cy="{cy}"/></a:xfrm>'
        f'<a:prstGeom prst="rect"><a:avLst/></a:prstGeom><a:noFill/></p:spPr>'
        f'<p:txBody><a:bodyPr wrap="square" lIns="91440" tIns="45720" rIns="91440" bIns="45720"/>'
        f'<a:lstStyle/>{paragraphs_xml}</p:txBody></p:sp>'
    )


def _cover_slide_xml(title: str, subtitle: str) -> str:
    # 16:9 widescreen: 12192000 x 6858000 EMU
    p_title = (
        f'<a:p><a:pPr algn="ctr"/>'
        f'<a:r><a:rPr lang="zh-CN" sz="3600" b="1"><a:solidFill><a:srgbClr val="1E3A8A"/></a:solidFill>'
        f'<a:latin typeface="Microsoft YaHei UI"/><a:ea typeface="Microsoft YaHei UI"/></a:rPr>'
        f'<a:t>{_xml_text(title)}</a:t></a:r></a:p>'
    )
    p_sub = (
        f'<a:p><a:pPr algn="ctr"/>'
        f'<a:r><a:rPr lang="zh-CN" sz="1800"><a:solidFill><a:srgbClr val="64748B"/></a:solidFill>'
        f'<a:latin typeface="Microsoft YaHei UI"/><a:ea typeface="Microsoft YaHei UI"/></a:rPr>'
        f'<a:t>{_xml_text(subtitle)}</a:t></a:r></a:p>'
    )
    shapes = (
        _textbox_xml(2, "Title", 914400, 2100000, 10363200, 1400000, p_title)
        + _textbox_xml(3, "Subtitle", 914400, 3650000, 10363200, 800000, p_sub)
    )
    return (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<p:sld xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" '
        'xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" '
        'xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">'
        '<p:cSld><p:spTree>'
        '<p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/>'
        + shapes
        + "</p:spTree></p:cSld></p:sld>"
    )


def _content_slide_xml(title: str, bullets: List[Tuple[str, int]]) -> str:
    p_title = (
        f'<a:p><a:r><a:rPr lang="zh-CN" sz="2600" b="1"><a:solidFill><a:srgbClr val="1D4ED8"/></a:solidFill>'
        f'<a:latin typeface="Microsoft YaHei UI"/><a:ea typeface="Microsoft YaHei UI"/></a:rPr>'
        f'<a:t>{_xml_text(title)}</a:t></a:r></a:p>'
    )
    body_paras: List[str] = []
    for text, lvl in bullets:
        clamped = min(max(lvl, 0), 4)
        mar_l = 228600 + clamped * 280000
        sz = 1600 if clamped == 0 else 1350
        bullet_char = "• " if clamped == 0 else ("◦ " if clamped == 1 else "▪ ")
        color = "1E293B" if clamped == 0 else "475569"
        body_paras.append(
            f'<a:p><a:pPr lvl="{clamped}" marL="{mar_l}"><a:spcAft><a:spcPts val="400"/></a:spcAft></a:pPr>'
            f'<a:r><a:rPr lang="zh-CN" sz="{sz}"{" b=\"1\"" if clamped == 0 else ""}>'
            f'<a:solidFill><a:srgbClr val="{color}"/></a:solidFill>'
            f'<a:latin typeface="Microsoft YaHei UI"/><a:ea typeface="Microsoft YaHei UI"/></a:rPr>'
            f'<a:t>{_xml_text(bullet_char + text)}</a:t></a:r></a:p>'
        )
    if not body_paras:
        body_paras.append('<a:p><a:endParaRPr lang="zh-CN"/></a:p>')
    shapes = (
        _textbox_xml(2, "Title", 685800, 365760, 10820400, 762000, p_title)
        + _textbox_xml(3, "Body", 685800, 1250000, 10820400, 5200000, "".join(body_paras))
    )
    return (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<p:sld xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" '
        'xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" '
        'xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">'
        '<p:cSld><p:spTree>'
        '<p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/>'
        + shapes
        + "</p:spTree></p:cSld></p:sld>"
    )


def run(
    src_path: str | Path,
    output_path: Optional[str | Path] = None,
    max_bullets_per_slide: int = 12,
) -> Tuple[Path, str]:
    data, _, _ = load_xmind_data(src_path)
    slides_xml: List[str] = []

    for sheet in data:
        root = sheet.get("rootTopic")
        if not isinstance(root, dict):
            continue
        cover_title = str(root.get("title", Path(src_path).stem))
        cover_sub = f"画布：{sheet.get('title', '')}  |  由 LogLens Xmind 工具箱生成"
        slides_xml.append(_cover_slide_xml(cover_title, cover_sub))

        for top_branch in get_attached(root):
            if not isinstance(top_branch, dict):
                continue
            bullets = _flatten_bullets(top_branch, depth=0)
            if not bullets:
                slides_xml.append(_content_slide_xml(_format_title(top_branch), []))
                continue
            step = max(1, int(max_bullets_per_slide))
            chunks = [bullets[i:i + step] for i in range(0, len(bullets), step)]
            for c_idx, chunk in enumerate(chunks, start=1):
                suffix = f" ({c_idx}/{len(chunks)})" if len(chunks) > 1 else ""
                slides_xml.append(_content_slide_xml(_format_title(top_branch) + suffix, chunk))

    if not slides_xml:
        slides_xml.append(_cover_slide_xml(Path(src_path).stem, "空导图"))

    ct_overrides = [
        '<Override PartName="/ppt/presentation.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml"/>',
        '<Override PartName="/ppt/slideMasters/slideMaster1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideMaster+xml"/>',
        '<Override PartName="/ppt/slideLayouts/slideLayout1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideLayout+xml"/>',
        '<Override PartName="/ppt/theme/theme1.xml" ContentType="application/vnd.openxmlformats-officedocument.theme+xml"/>',
    ]
    pres_rels = [
        '<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster" Target="slideMasters/slideMaster1.xml"/>',
        '<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/theme" Target="theme/theme1.xml"/>',
    ]
    sld_id_lst = []
    for idx in range(1, len(slides_xml) + 1):
        ct_overrides.append(
            f'<Override PartName="/ppt/slides/slide{idx}.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slide+xml"/>'
        )
        rid = f"rId{idx + 2}"
        pres_rels.append(
            f'<Relationship Id="{rid}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="slides/slide{idx}.xml"/>'
        )
        sld_id_lst.append(f'<p:sldId id="{255 + idx}" r:id="{rid}"/>')

    content_types = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">'
        '<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>'
        '<Default Extension="xml" ContentType="application/xml"/>'
        + "".join(ct_overrides)
        + "</Types>"
    )
    presentation_xml = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<p:presentation xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" '
        'xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" '
        'xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">'
        '<p:sldMasterIdLst><p:sldMasterId id="2147483648" r:id="rId1"/></p:sldMasterIdLst>'
        f'<p:sldIdLst>{"".join(sld_id_lst)}</p:sldIdLst>'
        '<p:sldSz cx="12192000" cy="6858000" type="screen16x9"/>'
        '<p:notesSz cx="6858000" cy="9144000"/>'
        "</p:presentation>"
    )
    pres_rels_xml = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
        + "".join(pres_rels)
        + "</Relationships>"
    )

    dst = ensure_parent_dir(output_path or default_output_path(src_path, "_大纲", ext=".pptx"))
    with zipfile.ZipFile(dst, "w", zipfile.ZIP_DEFLATED) as zf:
        zf.writestr("[Content_Types].xml", content_types)
        zf.writestr("_rels/.rels", _ROOT_RELS)
        zf.writestr("ppt/presentation.xml", presentation_xml)
        zf.writestr("ppt/_rels/presentation.xml.rels", pres_rels_xml)
        zf.writestr("ppt/slideMasters/slideMaster1.xml", _SLIDE_MASTER_XML)
        zf.writestr("ppt/slideMasters/_rels/slideMaster1.xml.rels", _SLIDE_MASTER_RELS)
        zf.writestr("ppt/slideLayouts/slideLayout1.xml", _SLIDE_LAYOUT_XML)
        zf.writestr("ppt/slideLayouts/_rels/slideLayout1.xml.rels", _SLIDE_LAYOUT_RELS)
        zf.writestr("ppt/theme/theme1.xml", _THEME_XML)
        for idx, sxml in enumerate(slides_xml, start=1):
            zf.writestr(f"ppt/slides/slide{idx}.xml", sxml)
            zf.writestr(f"ppt/slides/_rels/slide{idx}.xml.rels", _SLIDE_RELS)

    return dst, f"已导出 PPT 大纲：{dst.name}（共 {len(slides_xml)} 页）"
