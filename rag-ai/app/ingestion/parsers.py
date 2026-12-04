"""文档解析器：按格式抽取文本与位置信息。

返回统一的 ParsedBlock 列表（文本 + 页码 + 章节），供分块器使用。
扫描件 PDF（无文本层）暂不支持 OCR，解析结果为空时会明确报错，
后续可在此接入 PaddleOCR。
"""

import logging
import re
from dataclasses import dataclass
from pathlib import Path

logger = logging.getLogger(__name__)


@dataclass
class ParsedBlock:
    """一段解析出的文本及其位置信息。"""
    text: str
    page_no: int | None = None
    section: str | None = None


def parse_document(file_path: str, file_type: str) -> list[ParsedBlock]:
    """按文件类型分发到对应解析器。"""
    parsers = {
        "pdf": parse_pdf,
        "docx": parse_docx,
        "xlsx": parse_xlsx,
        "pptx": parse_pptx,
        "txt": parse_text,
        "md": parse_text,
        "html": parse_html,
        "htm": parse_html,
    }
    parser = parsers.get(file_type.lower())
    if parser is None:
        raise ValueError(f"不支持的文件类型: {file_type}")
    blocks = parser(file_path)
    if not blocks:
        raise ValueError("未能从文档中提取到文本内容（扫描件请先 OCR）")
    return blocks


def parse_pdf(file_path: str) -> list[ParsedBlock]:
    """PDF 解析：逐页提取文本，记录页码。"""
    from pypdf import PdfReader

    reader = PdfReader(file_path)
    blocks = []
    for page_index, page in enumerate(reader.pages):
        text = (page.extract_text() or "").strip()
        if text:
            blocks.append(ParsedBlock(text=text, page_no=page_index + 1))
    return blocks


def parse_docx(file_path: str) -> list[ParsedBlock]:
    """Word 解析：按段落提取；标题样式的段落作为后续段落的章节名。"""
    from docx import Document as DocxDocument

    doc = DocxDocument(file_path)
    blocks = []
    current_section = None
    for para in doc.paragraphs:
        text = para.text.strip()
        if not text:
            continue
        # Heading 1~6 视为章节标题
        if para.style.name.startswith("Heading") or para.style.name.startswith("标题"):
            current_section = text
            continue
        blocks.append(ParsedBlock(text=text, section=current_section))
    # 表格转 Markdown 追加
    for table in doc.tables:
        rows = ["| " + " | ".join(cell.text.strip() for cell in row.cells) + " |"
                for row in table.rows]
        if rows:
            blocks.append(ParsedBlock(text="\n".join(rows), section=current_section))
    return blocks


def parse_xlsx(file_path: str) -> list[ParsedBlock]:
    """Excel 解析：每个 sheet 转为 Markdown 表格文本。"""
    from openpyxl import load_workbook

    workbook = load_workbook(file_path, read_only=True, data_only=True)
    blocks = []
    for sheet in workbook.worksheets:
        rows = []
        for row in sheet.iter_rows(values_only=True):
            cells = ["" if c is None else str(c) for c in row]
            if any(cells):
                rows.append("| " + " | ".join(cells) + " |")
        if rows:
            blocks.append(ParsedBlock(text="\n".join(rows), section=f"工作表:{sheet.title}"))
    workbook.close()
    return blocks


def parse_pptx(file_path: str) -> list[ParsedBlock]:
    """PPT 解析：逐页提取文本框内容，页码=幻灯片序号。"""
    from pptx import Presentation

    presentation = Presentation(file_path)
    blocks = []
    for slide_index, slide in enumerate(presentation.slides):
        texts = []
        for shape in slide.shapes:
            if shape.has_text_frame:
                text = shape.text_frame.text.strip()
                if text:
                    texts.append(text)
        if texts:
            blocks.append(ParsedBlock(text="\n".join(texts), page_no=slide_index + 1))
    return blocks


def parse_text(file_path: str) -> list[ParsedBlock]:
    """纯文本 / Markdown：整体读取（按空行分段在分块器里做）。"""
    content = Path(file_path).read_text(encoding="utf-8", errors="ignore").strip()
    return [ParsedBlock(text=content)] if content else []


def parse_html(file_path: str) -> list[ParsedBlock]:
    """HTML 解析：去标签取正文文本。"""
    from bs4 import BeautifulSoup

    html = Path(file_path).read_text(encoding="utf-8", errors="ignore")
    soup = BeautifulSoup(html, "html.parser")
    # 移除脚本与样式
    for tag in soup(["script", "style"]):
        tag.decompose()
    text = re.sub(r"\n{3,}", "\n\n", soup.get_text("\n")).strip()
    return [ParsedBlock(text=text)] if text else []
