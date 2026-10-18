import unittest
from evaluate_xy import score


class PositionScoringTest(unittest.TestCase):
    def test_error_and_failure_coverage(self):
        data=[dict(sample_id='one',true_x_m='0',true_y_m='0',estimated_x_m='3',estimated_y_m='4'),
              dict(sample_id='two',true_x_m='1',true_y_m='2',estimated_x_m='',estimated_y_m='')]
        report=score(data)
        self.assertEqual(report['positionMaeM'],5)
        self.assertEqual(report['positionRmseM'],5)
        self.assertEqual(report['coverage'],.5)
        self.assertEqual(report['noFixes'],1)

    def test_empty_ground_truth_cannot_imply_perfect_accuracy(self):
        with self.assertRaises(ValueError):score([])


if __name__=='__main__':unittest.main()
