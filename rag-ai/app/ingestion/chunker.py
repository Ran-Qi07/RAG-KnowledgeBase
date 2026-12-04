"""文档分块器。

策略（对应技术方案第 8.3 节）：
  1. 优先按解析块（段落/页/表格）边界聚合，不打断语义单元；
  2. 目标块长约 CHUNK_SIZE 字，超长块按句子切分并保留 CHUNK_OVERLAP 重叠；
  3. 每个分块携带页码与章节信息，供引用定位。
"""

import re
import uuid
from dataclasses import dataclass

from app.config import settings
from app.ingestion.parsers import ParsedBlock

# 句子边界（中文句号、问号、感叹号、分号与换行）
SENTENCE_SPLIT = re.compile(r"(?<=[。！？；\n])")


@dataclass
class Chunk:
    """一个待入库的文档分块。"""
    chunk_id: str
    chunk_index: int
    content: str
    page_no: int | None
    section: str | None


def chunk_blocks(blocks: list[ParsedBlock]) -> list[Chunk]:
    """把解析块列表切分为分块列表。"""
    chunks: list[Chunk] = []
    buffer = ""              # 当前累积文本
    buffer_page: int | None = None
    buffer_section: str | None = None

    def flush():
        """把当前缓冲区落为一个分块。"""
        nonlocal buffer, buffer_page, buffer_section
        text = buffer.strip()
        if text:
            chunks.append(Chunk(
                chunk_id=str(uuid.uuid4()),
                chunk_index=len(chunks),
                content=text,
                page_no=buffer_page,
                section=buffer_section,
            ))
        buffer = ""
        buffer_page = None
        buffer_section = None

    for block in blocks:
        text = block.text.strip()
        if not text:
            continue

        # 单块超长：先冲刷缓冲区，再按句子切分
        if len(text) > settings.chunk_size:
            flush()
            for piece in _split_long_text(text):
                chunks.append(Chunk(
                    chunk_id=str(uuid.uuid4()),
                    chunk_index=len(chunks),
                    content=piece,
                    page_no=block.page_no,
                    section=block.section,
                ))
            continue

        # 累积到目标长度：超过则冲刷
        if buffer and len(buffer) + len(text) > settings.chunk_size:
            flush()

        if not buffer:
            buffer_page = block.page_no
            buffer_section = block.section
        buffer = f"{buffer}\n{text}" if buffer else text

    flush()
    return chunks


def _split_long_text(text: str) -> list[str]:
    """把超长文本按句子聚合切分，块间保留重叠字符。"""
    sentences = [s for s in SENTENCE_SPLIT.split(text) if s.strip()]
    pieces: list[str] = []
    current = ""
    for sentence in sentences:
        if current and len(current) + len(sentence) > settings.chunk_size:
            pieces.append(current)
            # 重叠：取上一块末尾 OVERLAP 个字符接到下一块开头，保持上下文连贯
            current = current[-settings.chunk_overlap:] + sentence
        else:
            current += sentence
    if current.strip():
        pieces.append(current)
    return pieces
