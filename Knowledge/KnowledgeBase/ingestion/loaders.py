"""入库链路的下载与解析环节：把 file_url 指向的远程文件取回并转成纯文本。

链路位置：ingest 接口 → download_file → parse_bytes → chunker。
Java 业务层把文档传到 OSS 后只把公网直链 file_url 交给本服务，文件本体不由
Python 保管，所以这里要自己发 HTTP 把文件拉下来；拉回的是字节，得按 file_type
选对应解析器。解析只产出纯文本，图片/表格结构不保留。
"""

import io
import httpx
from fastapi import HTTPException


async def download_file(url: str) -> bytes:
    """异步下载远程文件，返回原始字节。

    Args:
        url: Java 侧给的 OSS 公网直链（见 api/ingest.py 的 file_url）。
    Returns:
        文件原始字节，原样交给 parse_bytes，不落盘。
    坑：30 秒超时硬编码；非 2xx 由 raise_for_status 抛 HTTPStatusError
    交给上层处理（未被捕获则 FastAPI 500）。没有流式下载，超大文档会整份读进内存。
    """
    async with httpx.AsyncClient(timeout=30) as client:
        resp = await client.get(url)
        # 非 2xx 直接抛错，避免把错误页当成文档内容解析
        resp.raise_for_status()
        return resp.content


def parse_bytes(raw: bytes, file_type: str) -> str:
    """按文件类型把字节解析成纯文本，供切块使用。

    Args:
        raw: download_file 拿到的原始字节。
        file_type: 扩展名（pdf/docx/md/txt），大小写不敏感。
    Returns:
        纯文本；PDF 每页之间用换行拼接。
    坑：解析器用到才 import（惰性导入），避免启动即加载 pdfplumber/mammoth
    等重依赖；不支持的类型抛 HTTPException(400)，直接冒泡给 FastAPI。
    """
    ft = file_type.lower()
    if ft == "pdf":
        import pdfplumber

        parts = []
        with pdfplumber.open(io.BytesIO(raw)) as pdf:
            for page in pdf.pages:
                # 扫描页 extract_text 返回 None，补空串避免 None 混进列表
                parts.append(page.extract_text() or "")
        return "\n".join(parts)

    if ft == "docx":
        import mammoth

        # .docx 本质是 ZIP，头两字节必须是 PK；先挡一道，给明确的 400
        # 而不是让 mammoth 抛晦涩异常
        if not raw or raw[:2] != b"PK":
            raise HTTPException(
                status_code=400,
                detail=f"下载到的文件不是有效的 .docx（ZIP）格式，字节前两位为 {raw[:2]!r}",
            )
        try:
            result = mammoth.extract_raw_text(io.BytesIO(raw))
            return result.value
        except Exception as e:
            raise HTTPException(
                status_code=400, detail=f"解析 docx 失败：{e}"
            )

    if ft in ("md", "txt"):
        # 纯文本按 UTF-8 解码，坏字节忽略而非报错，保证解析链不因个别乱码中断
        return raw.decode("utf-8", errors="ignore")

    raise HTTPException(status_code=400, detail=f"不支持此文件类型:{file_type}")
