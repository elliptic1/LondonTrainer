"""Repertoire checks that need no chess library, so CI can run them on every build.

The full replay (legal moves, true explanations) is ChessTextTest and tools/audit_repertoire.py;
here: the graph shape the app relies on, and no mistake found by the 2.1 chess audit taught again.
"""
import json
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parent.parent
CANDIDATES = (ROOT / 'app/src/main/assets/repertoire.json', ROOT / 'app/src/main/assets/openings/london/repertoire.json')
REP = next((p for p in CANDIDATES if p.exists()), CANDIDATES[0])
MISTAKES = ROOT / 'tools/known_mistakes.json'


class RepertoireTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.nodes = json.loads(REP.read_text())['nodes']

    def follow(self, path):
        """The node reached by alternating White/Black uci moves, or None if the repertoire leaves that line."""
        node = 0
        for white, black in zip(path[::2], path[1::2]):
            if self.nodes[node]['u'] != white:
                return None
            node = next((r[3] for r in self.nodes[node]['b'] if r[0] == black), None)
            if node is None:
                return None
        return node

    def test_children_come_after_parents(self):
        # Repertoire() builds every position in one pass over the ids, so this must hold.
        for i, n in enumerate(self.nodes):
            for uci, _, weight, child in n['b']:
                self.assertTrue(i < child < len(self.nodes), (i, uci, child))
                self.assertGreater(weight, 0, (i, uci))
            self.assertEqual(len({r[0] for r in n['b']}), len(n['b']), f'duplicate reply at {i}')

    def test_every_node_is_reachable(self):
        seen = {0}
        for i, n in enumerate(self.nodes):
            if i in seen:
                seen.update(r[3] for r in n['b'])
        self.assertEqual(len(self.nodes), len(seen))

    def test_known_mistakes_stay_fixed(self):
        mistakes = json.loads(MISTAKES.read_text())['mistakes']
        self.assertTrue(mistakes)
        for m in mistakes:
            node = self.follow(m['path'])
            if node is None:
                continue  # that line was removed or now leaves the repertoire earlier
            n = self.nodes[node]
            self.assertNotEqual(m['bad'], n['u'], f"{m['line']}: {m['bad_san']} is taught again")
            self.assertNotIn(m['bad'], n.get('a', []), f"{m['line']}: {m['bad_san']} is called playable again")


if __name__ == '__main__':
    unittest.main()
