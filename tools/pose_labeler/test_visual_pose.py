import tempfile
import unittest
from pathlib import Path

import cv2
import numpy as np

from visual_pose import localize, solve_correspondences


class PoseGeometryTest(unittest.TestCase):
    def test_known_synthetic_camera_pose_and_outlier_rejection(self):
        rng = np.random.default_rng(12)
        # Camera at (2, 3, 1.5), looking along +Y on the campus map.
        center = np.array([[2.], [3.], [1.5]])
        rotation = np.array([[1., 0., 0.], [0., 0., -1.], [0., 1., 0.]])
        rvec, _ = cv2.Rodrigues(rotation)
        tvec = -rotation @ center
        points = np.column_stack((rng.uniform(-1, 5, 40), rng.uniform(8, 15, 40), rng.uniform(.1, 3, 40)))
        camera = np.array([[800., 0, 400], [0, 800., 300], [0, 0, 1.]])
        pixels, _ = cv2.projectPoints(points, rvec, tvec, camera, None)
        pixels = pixels.reshape(-1, 2); pixels[:4] += [180., -120.]
        result = solve_correspondences(points, pixels, camera)
        for key, expected in zip(('x', 'y', 'z'), center.reshape(-1)):
            self.assertAlmostEqual(expected, result['position'][key], delta=.01)
        self.assertAlmostEqual(90., result['heading_degrees'], delta=.1)
        self.assertLessEqual(result['inliers'], 36)
        self.assertFalse(result['eligible_for_navigation'])

    def test_insufficient_points_and_bad_intrinsics_are_rejected(self):
        with self.assertRaises(ValueError): solve_correspondences(np.zeros((5, 3)), np.zeros((5, 2)), np.eye(3))
        with self.assertRaises(ValueError): solve_correspondences(np.zeros((12, 3)), np.zeros((12, 2)), np.zeros((3, 3)))

    def test_image_to_pose_pipeline_with_synthetic_reference_map(self):
        rng = np.random.default_rng(42)
        image = rng.integers(0, 256, (480, 640), dtype=np.uint8)
        keys, descriptors = cv2.ORB_create(nfeatures=2500).detectAndCompute(image, None)
        self.assertGreater(len(keys), 100)
        camera = np.array([[600., 0., 320.], [0., 600., 240.], [0., 0., 1.]])
        rotation = np.array([[1., 0., 0.], [0., 0., -1.], [0., 1., 0.]])
        center = np.array([2., 3., 1.5])
        points = []
        for i in range(100):
            u, v = keys[i].pt
            camera_ray = np.linalg.inv(camera) @ [u, v, 1.]
            xyz = center + rotation.T @ (camera_ray * rng.uniform(4., 9.))
            points.append({"xyz": xyz.tolist(), "orb_hex": bytes(descriptors[i]).hex()})
        visual_map = {"schema": "campusnav.orb-3d-map.v1", "map_id": "synthetic", "points": points}
        calibration = {"image_size": [640, 480], "camera_matrix": camera.tolist()}
        with tempfile.TemporaryDirectory() as tmp:
            image_path = Path(tmp) / 'fixture.png'
            self.assertTrue(cv2.imwrite(str(image_path), image))
            result = localize(image_path, visual_map, calibration)
        self.assertAlmostEqual(2., result['position']['x'], delta=.02)
        self.assertAlmostEqual(3., result['position']['y'], delta=.02)
        self.assertAlmostEqual(90., result['heading_degrees'], delta=.2)
        self.assertFalse(result['eligible_for_navigation'])


if __name__ == '__main__': unittest.main()
