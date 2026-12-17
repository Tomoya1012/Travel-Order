import csv
import re
from io import StringIO
from typing import Iterable, Mapping

FORMULA_PREFIX_RE = re.compile(r"^[\s\x00-\x1f]*[=+\-@]")
CONTROL_PREFIXES = ("\t", "\r")


def safe_csv_cell(value: object) -> str:
    text_value = "" if value is None else str(value)
    match = FORMULA_PREFIX_RE.match(text_value)
    if match:
        return "'" + text_value
    if text_value.startswith(CONTROL_PREFIXES):
        return "'" + text_value
    return text_value


def export_csv(headers: list[str], rows: Iterable[Mapping[str, object]]) -> str:
    output = StringIO(newline="")
    writer = csv.writer(output, lineterminator="\r\n")
    writer.writerow([safe_csv_cell(header) for header in headers])
    for row in rows:
        writer.writerow([safe_csv_cell(row.get(header)) for header in headers])
    return output.getvalue()
