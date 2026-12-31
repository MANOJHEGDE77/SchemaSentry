from dataclasses import dataclass
from typing import Any

import pglast
from pglast.parser import ParseError


@dataclass
class ParsedStatement:
    index: int
    node: Any
    node_type: str
    sql: str
    line_start: int
    line_end: int


@dataclass
class ParseResult:
    valid: bool
    statements: list[ParsedStatement]
    error_message: str | None = None
    error_line: int | None = None


def _offset_to_line(text: str, offset: int) -> int:
    safe_offset = max(0, min(offset, len(text)))
    return text.count("\n", 0, safe_offset) + 1


def _strip_edge_whitespace_span(full_sql: str, start: int, end: int) -> tuple[int, int]:
    while start < end and full_sql[start].isspace():
        start += 1
    while end > start and full_sql[end - 1].isspace():
        end -= 1
    return start, end


def parse_sql_statements(sql: str) -> ParseResult:
    if not sql or not sql.strip():
        return ParseResult(valid=False, statements=[], error_message="SQL content is empty.", error_line=1)

    try:
        raw_stmts = pglast.parse_sql(sql)
    except ParseError as exc:
        err_line = None
        # pglast ParseError formats cursor location in args[1] when available
        if len(exc.args) > 1 and isinstance(exc.args[1], int):
            err_line = _offset_to_line(sql, exc.args[1])
        return ParseResult(
            valid=False,
            statements=[],
            error_message=str(exc.args[0]) if exc.args else str(exc),
            error_line=err_line,
        )

    sql_bytes = sql.encode("utf-8")
    parsed: list[ParsedStatement] = []
    for idx, raw in enumerate(raw_stmts):
        stmt = raw.stmt
        if stmt is None:
            continue
        start_byte = raw.stmt_location or 0
        length_byte = raw.stmt_len or 0
        if length_byte > 0:
            end_byte = start_byte + length_byte
        else:
            end_byte = len(sql_bytes)

        # Convert UTF-8 byte offsets safely to Python char offsets
        start_char = len(sql_bytes[:start_byte].decode("utf-8", errors="ignore"))
        end_char = len(sql_bytes[:end_byte].decode("utf-8", errors="ignore"))
        start_char, end_char = _strip_edge_whitespace_span(sql, start_char, end_char)

        stmt_sql = sql[start_char:end_char].strip()
        if not stmt_sql:
            continue
        line_start = _offset_to_line(sql, start_char)
        line_end = _offset_to_line(sql, max(start_char, end_char - 1))
        parsed.append(
            ParsedStatement(
                index=idx,
                node=stmt,
                node_type=type(stmt).__name__,
                sql=stmt_sql,
                line_start=line_start,
                line_end=line_end,
            )
        )

    if not parsed:
        return ParseResult(valid=False, statements=[], error_message="No executable SQL statements found.", error_line=1)

    return ParseResult(valid=True, statements=parsed)


def format_sql(sql: str) -> str:
    return pglast.prettify(sql)
