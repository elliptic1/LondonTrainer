"""Regression tests for resumable engine analysis and plan-move scoring."""
import importlib.util
from pathlib import Path
import tempfile
import unittest
from unittest.mock import MagicMock, patch
import chess
import chess.engine

spec = importlib.util.spec_from_file_location('generator', Path(__file__).with_name('gen_repertoire.py'))
gen = importlib.util.module_from_spec(spec)
spec.loader.exec_module(gen)


class GeneratorTest(unittest.TestCase):
    def test_analysis_survives_an_engine_restart_and_separates_restricted_searches(self):
        board = chess.Board()
        move = chess.Move.from_uci('d2d4')
        engine = MagicMock()
        engine.id = {'name': 'test-engine'}
        engine.analyse.return_value = [{'pv': [move], 'score': chess.engine.PovScore(chess.engine.Cp(20), chess.WHITE)}]
        with tempfile.TemporaryDirectory() as directory, patch.object(chess.engine.SimpleEngine, 'popen_uci', return_value=engine):
            cache = str(Path(directory) / 'cache.sqlite')
            first = gen.Sf(60000, cache)
            expected = first.top(board, 1)
            first.close()
            resumed = gen.Sf(60000, cache)
            self.assertEqual(expected, resumed.top(board, 1))
            self.assertEqual(0, resumed.calls)
            self.assertEqual(1, resumed.hits)
            resumed.top(board, 1, [move])
            self.assertEqual(1, resumed.calls)
            resumed.close()
            self.assertEqual(2, engine.analyse.call_count)

    def test_missing_plan_candidates_are_analyzed_together(self):
        board = chess.Board()
        board.push_uci('d2d4'); board.push_uci('d7d5')
        engine = MagicMock()
        best = chess.Move.from_uci('b1c3')
        def top(position, n, root_moves=None):
            if root_moves is None: return [(best, 200, [best])]
            return [(m, 180, [m]) for m in root_moves]
        engine.top.side_effect = top
        engine.threat.return_value = None
        move, tag, *_ = gen.choose_white(board, engine)
        self.assertEqual('c1f4', move.uci())
        self.assertEqual('plan', tag)
        restricted = [call for call in engine.top.call_args_list if len(call.args) == 3]
        self.assertEqual(1, len(restricted))
        self.assertGreaterEqual(len(restricted[0].args[2]), 3)

    def test_practical_setup_tolerance_keeps_near_equal_moves_but_rejects_real_losses(self):
        self.assertTrue(gen.sound(65, -40))
        self.assertFalse(gen.sound(90, -40))
        self.assertFalse(gen.sound(140, -10))
        self.assertFalse(gen.sound(90, -100))

    def test_required_opening_is_kept_below_the_frequency_cutoff(self):
        board = chess.Board(); board.push_uci('d2d4')
        with patch.object(gen, 'real_replies', return_value=[(chess.Move.from_uci('d7d5'), 90)]):
            replies = gen.black_replies(board, MagicMock(), 1, required={'c7c5'})
        self.assertTrue(any(m.uci() == 'c7c5' and weight > 0 for m, weight in replies))

    def test_reactive_retreat_records_a_wrong_plan_punishment(self):
        board = chess.Board()
        for u in ['d2d4', 'g8f6', 'c1f4', 'f6h5']: board.push_uci(u)
        retreat = chess.Move.from_uci('f4g3'); take = chess.Move.from_uci('h5f4')
        engine = MagicMock()
        def top(position, n, root_moves=None):
            if root_moves is None: return [(retreat, 20, [retreat])]
            return [(m, -200, [m, take]) for m in root_moves]
        engine.top.side_effect = top
        engine.threat.return_value = ('Nxf4', 'h5f4')
        move, tag, why, lines, rejected, threat = gen.choose_white(board, engine)
        self.assertEqual('f4g3', move.uci())
        self.assertEqual('react', tag)
        self.assertEqual('h5f4', rejected['g1f3'][2])


class ExplanationTruthTest(unittest.TestCase):
    """2.1 chess audit: wording must match the board."""
    def board(self, san):
        b = chess.Board()
        for m in san.split():
            b.push_san(m)
        return b

    def test_plan_moves_need_the_plan_piece(self):
        b = self.board('d4 c5 c3 Nc6 Bf4 cxd4 cxd4 Qb6 Qc1 Qxd4 Nf3 Qf6 Bg3 d5')
        self.assertFalse(gen.plan_ok(b, 'c1f4'))  # that's the queen
        self.assertTrue(gen.plan_ok(self.board('d4 d5'), 'c1f4'))

    def test_no_recapture_wording_after_a_pawn_push(self):
        b = self.board('d4 d5 Bf4 Nf6 e3 e6 Nf3 Bd6 Bg3 Bxg3 hxg3 Nc6 c3 O-O Nbd2 Qd6 Bd3 e5')
        move = chess.Move.from_uci('f3e5')
        pv = [move, chess.Move.from_uci('c6e5'), chess.Move.from_uci('d4e5'), chess.Move.from_uci('d6e5')]
        why, tag = gen.explain_engine(b, move, {}, None, pv)
        self.assertNotEqual('recapture', tag)
        self.assertFalse(why.startswith('Recapture'))

    def test_castling_only_completes_a_complete_setup(self):
        done = self.board('d4 d5 Bf4 Nf6 e3 e6 Nf3 Be7 c3 O-O Nbd2 c5 Bd3 Nc6')
        self.assertIn('setup is complete', gen.plan_why(done, 'e1g1'))
        early = self.board('d4 d5 Bf4 Nf6 e3 e6 Nf3 Be7 Be2 O-O')
        self.assertNotIn('setup is complete', gen.plan_why(early, 'e1g1'))

    def test_no_d4_support_without_a_d4_pawn(self):
        b = self.board('d4 e5 dxe5 Nc6 Bf4')
        b.push_san('Qe7')
        self.assertFalse(gen.plan_why(b, 'e2e3').startswith('Support d4'))

    def test_qb3_wording_drops_axb6_without_an_a7_pawn(self):
        b = self.board('d4 f5 Bf4 d6 e3 c5 Nf3 a6 c3 Qb6')
        why = dict(gen.reactive(b))['d1b3']
        self.assertIn('axb3', why)
        self.assertNotIn('axb6', why)

    def test_taking_back_after_an_in_between_trade_is_a_recapture_not_a_win(self):
        b = self.board('d4 d5 Bf4 Bf5 e3 a6 Nf3 c5 Nbd2 Qb6 Bd3 Bxd3 dxc5 Qxc5')
        move = chess.Move.from_uci('c2d3')
        pv = [move, chess.Move.from_uci('e7e6')]
        self.assertEqual(0, gen.gain(b, pv))
        why, tag = gen.explain_engine(b, move, {}, None, pv)
        self.assertEqual(('recapture', 'Recapture with cxd3. Take back first, then return to the plan.'), (tag, why))

    def test_material_won_counts_traded_pawns_once(self):
        # 6.exd5 Nxd5 was a pawn for a pawn, so a line where 7.Nxf7 keeps the f7 pawn nets exactly one pawn.
        b = self.board('d4 d5 Bf4 Bg4 Nf3 c5 Ne5 Bd7 e4 Nf6 exd5 Nxd5')
        self.assertEqual(1, gen.gain(b, [chess.Move.from_uci('e5f7')]))
        # Black's capture elsewhere doesn't undo White's earlier pawn grab: it is just owed back.
        b = self.board('d4 d5 Bf4 Bg4 Nf3 Nc6 e3 e6 Bd3 Bxf3')
        self.assertEqual(0, gen.gain(b, [chess.Move.from_uci('g2f3')]))

    def test_a_punished_non_plan_move_is_not_called_the_plan_move(self):
        # A replaced old answer (here 3.d5?) can be punished, but it was never "the next plan move".
        b = self.board('d4 c5 c3 Nc6')
        move = chess.Move.from_uci('g1f3')
        why, _ = gen.explain_engine(b, move, {'d4d5': ['Ne5', 120, 'c6e5']}, None, [move])
        self.assertNotIn('plan move, d5', why)
        why, _ = gen.explain_engine(b, move, {'d4d5': ['Ne5', 120, 'c6e5'], 'c1f4': ['Qb6', 150, 'd8b6']}, None, [move])
        self.assertIn('The next plan move, Bf4, runs into ...Qb6', why)


if __name__ == '__main__': unittest.main()
