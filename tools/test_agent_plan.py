import unittest
from pathlib import Path

import agent_plan as p


class AgentPlanTest(unittest.TestCase):
    def test_real_roles_file(self):
        roles = p.parse_roles(p.ROLES.read_text(encoding="utf-8"))
        self.assertEqual(["codex", "claude"], roles["코딩"])
        self.assertEqual(["gemini", "codex"], roles["접수"])
        self.assertEqual(["gemini", "codex", "claude"], roles["조사"])
        self.assertEqual(["claude", "codex"], roles["검수"])
        self.assertEqual(["claude"], roles["총괄"])

    def test_chain_puts_explicit_first_without_duplicates(self):
        roles = {"코딩": ["codex", "claude"]}
        self.assertEqual(["claude", "codex"], p.chain(roles, "코딩", "claude"))
        self.assertEqual(["gemini", "codex", "claude"], p.chain(roles, "코딩", "gemini"))
        self.assertEqual(["codex", "claude"], p.chain(roles, "없는종류"))

    def test_owner_edits_table(self):
        text = "| 코딩 | Gemini | Claude, Codex | x |\n| 조사 | Claude | - | y |"
        roles = p.parse_roles(text)
        self.assertEqual(["gemini", "claude", "codex"], roles["코딩"])
        self.assertEqual(["claude"], roles["조사"])

    def test_card_kind(self):
        self.assertEqual("조사", p.card_kind("종류: 조사\n내용"))
        self.assertEqual("코딩", p.card_kind("## 카드\n종류 : 코딩"))
        self.assertEqual("", p.card_kind("그냥 해줘"))


if __name__ == "__main__":
    unittest.main()
