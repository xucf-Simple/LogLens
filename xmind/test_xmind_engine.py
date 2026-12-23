# -*- coding: utf-8 -*-
"""Comprehensive regression tests for LogLens Xmind Toolbox Engine (all 26 features + OOXML + WinZip AES-256 + legacy XML)."""

from __future__ import annotations

import json
import sys
import tempfile
import unittest
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))
sys.path.insert(0, str(ROOT / "vendor"))

import engine
from core.xmind_io import build_minimal_sheet, make_topic, save_xmind_data


def _create_sample_xmind(dst: Path, with_extra: bool = False) -> Path:
    c1 = make_topic("启动初始化", priority=1, task_status="done", labels=["前置条件"], note="冷启动验证", href="https://alidocs.dingtalk.com/doc/1")
    c2 = make_topic("展示插屏广告", priority=2, task_status="todo", labels=["预期结果"], note="ecpm>0")
    c2["markers"].append({"markerId": "symbol-exclam"})
    c3 = make_topic("异常兜底处理", priority=3, labels=["测试点"])
    c3["markers"] = [{"markerId": "symbol-wrong"}, {"markerId": "symbol-question"}]
    mod1 = make_topic("【补充】1. 广告模块", children=[c1, c2, c3])
    mod2_children = [make_topic("埋点上报 AD_M_SHOW", priority=1, task_status="done")]
    if with_extra:
        mod2_children.append(make_topic("新增回归用例", priority=2))
    mod2 = make_topic("2. 埋点校验", children=mod2_children)
    sheet = build_minimal_sheet("画布 1", "ShareGo 商业化测试", [mod1, mod2])
    save_xmind_data(dst, [sheet])

    # Inject a tiny 1x1 PNG resource into resources/ to test image embedding & extraction
    png_1x1 = (
        b"\x89PNG\r\n\x1a\n\x00\x00\x00\rIHDR\x00\x00\x00\x01\x00\x00\x00\x01"
        b"\x08\x06\x00\x00\x00\x1f\x15\xc4\x89\x00\x00\x00\nIDATx\x9cc\x00\x01"
        b"\x00\x00\x05\x00\x01\r\n-\xb4\x00\x00\x00\x00IEND\xaeB`\x82"
    )
    c1["image"] = {"src": "xap:resources/sample.png"}
    with zipfile.ZipFile(dst, "w", zipfile.ZIP_DEFLATED) as zf:
        zf.writestr("content.json", json.dumps([sheet], ensure_ascii=False).encode("utf-8"))
        zf.writestr("resources/sample.png", png_1x1)
    return dst


def _create_legacy_xml_xmind(dst: Path) -> Path:
    xml = """<?xml version="1.0" encoding="UTF-8" standalone="no"?>
<xmap-content xmlns="urn:xmind:xmap:xmlns:content:2.0" xmlns:xlink="http://www.w3.org/1999/xlink" version="2.0">
  <sheet id="s1">
    <title>旧版画布</title>
    <topic id="t0">
      <title>旧版 Xmind 8 用例</title>
      <children>
        <topics type="attached">
          <topic id="t1" xlink:href="https://example.com/spec">
            <title>全局吸底广告</title>
            <marker-refs><marker-ref marker-id="priority-1"/><marker-ref marker-id="symbol-exclam"/></marker-refs>
            <labels><label>广告位</label></labels>
            <notes><plain>来自 Xmind 8 备注</plain></notes>
          </topic>
        </topics>
      </children>
    </topic>
  </sheet>
</xmap-content>"""
    with zipfile.ZipFile(dst, "w", zipfile.ZIP_DEFLATED) as zf:
        zf.writestr("content.xml", xml.encode("utf-8"))
    return dst


class TestXmindEngine(unittest.TestCase):
    def test_ping(self):
        res = engine.dispatch({"action": "ping"})
        self.assertEqual(res["engine"], "loglens-xmind")
        self.assertEqual(res["featuresCount"], 26)

    def test_inspect_and_synergies(self):
        with tempfile.TemporaryDirectory() as td:
            tmp = Path(td)
            src = _create_sample_xmind(tmp / "case.xmind")
            preview = tmp / "preview.html"
            info = engine.dispatch({
                "action": "inspect",
                "path": str(src),
                "previewHtmlPath": str(preview),
                "dark": True,
            })
            self.assertEqual(info["leafCount"], 4)
            self.assertEqual(info["imagesCount"], 1)
            self.assertEqual(info["passedCount"], 2)
            self.assertEqual(info["failedCount"], 1)
            self.assertEqual(info["questionCount"], 1)
            self.assertEqual(info["exclamCount"], 1)
            self.assertTrue(preview.is_file())
            html = preview.read_text("utf-8")
            self.assertIn("data:image/png;base64,", html)
            self.assertIn("window.__loglensSetTheme", html)
            self.assertIn('document.body.classList.add("dark")', html)

            cl = engine.dispatch({"action": "export_checklist", "path": str(src)})
            self.assertEqual(cl["count"], 4)
            notes = engine.dispatch({"action": "export_notes", "path": str(src)})
            self.assertIn("# ShareGo 商业化测试", notes["markdown"])
            self.assertIn("alidocs.dingtalk.com", notes["markdown"])

    def test_legacy_xmind8_xml_support(self):
        with tempfile.TemporaryDirectory() as td:
            tmp = Path(td)
            legacy = _create_legacy_xml_xmind(tmp / "legacy.xmind")
            info = engine.dispatch({"action": "inspect", "path": str(legacy), "previewHtmlPath": str(tmp / "l.html")})
            self.assertTrue(info["legacyFormat"])
            self.assertEqual(info["leafCount"], 1)
            self.assertEqual(info["exclamCount"], 1)
            self.assertEqual(info["notesCount"], 1)
            self.assertEqual(len(info["links"]), 1)

    def test_all_exports_batch_and_ooxml(self):
        with tempfile.TemporaryDirectory() as td:
            tmp = Path(td)
            out = tmp / "out"
            s1 = _create_sample_xmind(tmp / "v1.xmind", with_extra=False)
            s2 = _create_sample_xmind(tmp / "v2.xmind", with_extra=True)

            # Excel, ZenTao Excel, CSV, Word, PPT, MD, OPML, HTML, Stats, ExecReport, ExtractNotes, ExtractImages
            for feat, params in [
                ("to_excel", {"onlyLeaves": True}),
                ("to_zentao", {}),
                ("to_csv", {"onlyLeaves": True}),
                ("to_word", {}),
                ("to_pptx", {"maxBullets": 10}),
                ("to_markdown", {"style": "heading"}),
                ("to_opml", {}),
                ("to_html", {}),
                ("stats", {"saveReport": True}),
                ("exec_report", {}),
                ("extract_notes", {"format": "md"}),
                ("extract_images", {}),
            ]:
                r = engine.dispatch({"action": "run_feature", "feature": feat, "path": str(s1), "outputDir": str(out), "params": params})
                p = Path(r["outputPath"])
                self.assertTrue(p.exists(), f"{feat} output missing: {p}")

            # Verify .docx & .pptx are valid XML inside ZIP
            for ooxml, inner in [(out / "v1.docx", "word/document.xml"), (out / "v1_大纲.pptx", "ppt/slides/slide1.xml")]:
                with zipfile.ZipFile(ooxml, "r") as zf:
                    ET.fromstring(zf.read(inner))

            # Round-trip Excel -> Xmind
            r_back = engine.dispatch({"action": "run_feature", "feature": "excel_to_xmind", "path": str(out / "v1_测试用例.xlsx"), "outputDir": str(out), "params": {"addCheckbox": True}})
            self.assertTrue(Path(r_back["outputPath"]).is_file())

            # All editing features
            for feat, params in [
                ("filter_priority", {"priorities": ["P1"], "labels": []}),
                ("remove_checkbox", {}),
                ("add_checkbox", {"onlyLeaves": True, "status": "todo"}),
                ("set_priority", {"targetPriority": "P1", "keyword": "插屏"}),
                ("labels", {"label": "冒烟", "mode": "add", "keyword": ""}),
                ("find_replace", {"findText": "插屏", "replaceText": "Interstitial"}),
                ("strip_prefix", {"prefixes": ["【补充】"], "stripLeadingNumbers": True}),
                ("fold", {"action": "expand", "foldMinDepth": 1}),
                ("fold", {"action": "fold", "foldMinDepth": 1}),
            ]:
                r = engine.dispatch({"action": "run_feature", "feature": feat, "path": str(s1), "outputDir": str(out), "params": params})
                self.assertTrue(Path(r["outputPath"]).is_file(), feat)

            # Merge & Diff
            r_merge = engine.dispatch({"action": "run_feature", "feature": "merge", "outputDir": str(out), "params": {"paths": [str(s1), str(s2)], "mode": "sheets"}})
            self.assertTrue(Path(r_merge["outputPath"]).is_file())
            diff = engine.dispatch({"action": "diff_data", "oldPath": str(s1), "newPath": str(s2), "outputDir": str(out), "saveReport": True})
            self.assertEqual(diff["addedCount"], 1)
            self.assertTrue(Path(diff["reportPath"]).is_file())

            # Folder batch mode
            r_batch = engine.dispatch({"action": "run_feature", "feature": "to_markdown", "path": str(tmp), "outputDir": str(out / "batch"), "batchMode": True, "recursive": False})
            self.assertGreaterEqual(len(r_batch["files"]), 2)

            # Library listing & search
            lib = engine.dispatch({"action": "list_library", "dir": str(tmp)})
            self.assertGreaterEqual(lib["count"], 2)
            srch = engine.dispatch({"action": "search_library", "dir": str(tmp), "query": "AD_M_SHOW"})
            self.assertGreaterEqual(srch["totalHits"], 2)

    def test_winzip_aes256_roundtrip_and_wrong_password(self):
        with tempfile.TemporaryDirectory() as td:
            tmp = Path(td)
            src = _create_sample_xmind(tmp / "secret.xmind")
            original_bytes = src.read_bytes()
            enc = engine.dispatch({"action": "run_feature", "feature": "encrypt", "path": str(src), "outputDir": str(tmp), "params": {"password": "LogLens@2026"}})
            enc_zip = Path(enc["outputPath"])
            self.assertTrue(enc_zip.is_file())

            # Decrypt with correct password
            dec = engine.dispatch({"action": "run_feature", "feature": "decrypt", "path": str(enc_zip), "outputDir": str(tmp / "dec"), "params": {"password": "LogLens@2026"}})
            restored = Path(dec["outputPath"]) / "secret.xmind"
            self.assertEqual(restored.read_bytes(), original_bytes)

            # Wrong password must raise
            with self.assertRaises(ValueError):
                engine.dispatch({"action": "run_feature", "feature": "decrypt", "path": str(enc_zip), "outputDir": str(tmp / "bad"), "params": {"password": "wrong"}})


if __name__ == "__main__":
    unittest.main(verbosity=2)
