#!/usr/bin/env python3
"""docs/ROLES.md 표에서 역할별 담당·대타 순서를 읽어 자동 실행 순서를 정한다.

사용: agent_plan.py chain <종류> [먼저 쓸 담당]  → "codex,claude" 처럼 출력
      agent_plan.py kind <파일>                  → 작업 카드의 "종류:" 줄 (없으면 빈 줄)
"""
import re
import sys
from pathlib import Path

AGENTS = ("codex", "gemini", "claude")
KINDS = ("총괄", "접수", "코딩", "검수", "조사")
ROLES = Path(__file__).resolve().parent.parent / "docs" / "ROLES.md"


def names(cell: str) -> list[str]:
    found = []
    for part in re.split(r"[,/→>·\s]+", cell.lower()):
        if part in AGENTS and part not in found:
            found.append(part)
    return found


def parse_roles(text: str) -> dict[str, list[str]]:
    """{역할: [담당 첫째, 대타...]}. 표의 첫 번째 열이 역할, 둘째가 담당, 셋째가 대타 순서."""
    roles = {}
    for line in text.splitlines():
        cells = [c.strip() for c in line.strip().strip("|").split("|")]
        if len(cells) < 3 or cells[0] not in KINDS or cells[0] in roles:
            continue
        owner = names(cells[1])[:1]
        backups = [a for a in names(cells[2]) if a not in owner]
        roles[cells[0]] = owner + backups
    return roles


def chain(roles: dict[str, list[str]], kind: str, first: str | None = None) -> list[str]:
    order = list(roles.get(kind) or roles.get("코딩") or [])
    if first:
        order = [first] + [a for a in order if a != first]
    return order[:3]


def card_kind(text: str) -> str:
    m = re.search(r"종류\s*[:：]\s*(코딩|검수|조사|총괄)", text)
    return m.group(1) if m else ""


def main(argv: list[str]) -> int:
    if len(argv) >= 2 and argv[0] == "chain":
        first = argv[2].lower() if len(argv) > 2 and argv[2] else None
        if first and first not in AGENTS:
            first = None
        print(",".join(chain(parse_roles(ROLES.read_text(encoding="utf-8")), argv[1], first)))
        return 0
    if len(argv) == 2 and argv[0] == "kind":
        print(card_kind(Path(argv[1]).read_text(encoding="utf-8")))
        return 0
    print(__doc__, file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
