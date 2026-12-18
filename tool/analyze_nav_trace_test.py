#!/usr/bin/env python3
"""python3 tool/analyze_nav_trace_test.py"""

import json
import math
import os
import tempfile
import unittest

import analyze_nav_trace as analyze

METERS_PER_DEGREE = 111_320.0


def encode(points):
    text, previous = "", (0, 0)
    for point in points:
        current = tuple(round(value * 1e6) for value in point)
        for now, before in zip(current, previous):
            value = (now - before) << 1
            value = ~value if value < 0 else value
            while value >= 0x20:
                text += chr((0x20 | (value & 0x1F)) + 63)
                value >>= 5
            text += chr(value + 63)
        previous = current
    return text


class AnalyzeTest(unittest.TestCase):
    """A car driving north at 10 m/s, one fix a second, along a straight route."""

    def setUp(self):
        self.lines = [
            {"e": "session", "t": 0, "up": 0, "device": "test", "sdk": 34, "debuggable": False},
            {"e": "route", "t": 0, "up": 0, "why": "start", "precision": 6,
             "geometry": encode([(0.0, 0.0), (0.02, 0.0)])},
        ]

    def fix(self, second, aside=0.0, drawn=None, drawn_aside=None, **more):
        """Car `aside` metres east; puck drawn at `drawn` metres north (None: same as the car)."""
        north = second * 10.0
        lat, lng = north / METERS_PER_DEGREE, aside / METERS_PER_DEGREE
        up = second * 1000
        line = {"e": "fix", "t": up, "up": up, "ft": up, "lat": lat, "lng": lng, "brg": 0.0, "spd": 10.0,
                "acc": 5.0}
        line.update(more)
        self.lines.append(line)
        self.lines.append({
            "e": "draw", "t": up + 20, "up": up + 20, "ft": up, "brg": 0.0,
            "lat": (north if drawn is None else drawn) / METERS_PER_DEGREE,
            "lng": (aside if drawn_aside is None else drawn_aside) / METERS_PER_DEGREE,
        })

    def trip(self):
        with tempfile.TemporaryDirectory() as folder:
            path = os.path.join(folder, "nav-test.jsonl")
            with open(path, "w", encoding="utf-8") as out:
                out.write("\n".join(json.dumps(line) for line in self.lines) + '\n{"e":"fix","t":1')
            return analyze.Trip(path)

    def test_a_clean_trip_has_no_findings(self):
        for second in range(20):
            self.fix(second)
        trip = self.trip()
        self.assertEqual(1, trip.broken)
        self.assertEqual([], list(analyze.gps_gaps(trip)) + list(analyze.undrawn(trip))
                         + list(analyze.puck_motion(trip)) + list(analyze.bad_reroutes(trip)))
        self.assertIn("Không phát hiện vấn đề nào", analyze.report([trip]))

    def test_gps_gap(self):
        for second in [0, 1, 2, 7, 8]:
            self.fix(second)
        found, = analyze.gps_gaps(self.trip())
        self.assertEqual(5.0, found.seconds)

    def test_puck_frozen_sideways_and_backward(self):
        self.fix(0)
        self.fix(1)
        self.fix(2, drawn=10.0)
        self.fix(3)
        self.fix(4, drawn_aside=20.0)
        self.fix(5, drawn_aside=20.0)
        self.fix(6, drawn=30.0, drawn_aside=20.0)
        kinds = [found.kind for found in analyze.puck_motion(self.trip())]
        self.assertEqual(["Puck đứng", "Puck nhảy ngang", "Puck lùi"], kinds)

    def test_leaving_the_route_until_the_new_one(self):
        for second in range(20):
            self.fix(second, aside=0.0 if second < 5 else 60.0)
        for at, step in [(8, "request"), (9, "response"), (10, "applied")]:
            self.lines.append({"e": "reroute", "t": at * 1000, "up": at * 1000 + 100, "step": step})
        self.lines.append({"e": "route", "t": 10_000, "up": 10_050, "why": "switch", "precision": 6,
                           "geometry": encode([(0.0, 60 / METERS_PER_DEGREE), (0.02, 60 / METERS_PER_DEGREE)])})
        item, = analyze.reroutes(self.trip())
        self.assertEqual(5.0, item["left"])
        self.assertAlmostEqual(8.1, item["request"])
        self.assertEqual("applied", item["answer"]["step"])
        self.assertEqual([], list(analyze.bad_reroutes(self.trip())), "5 s is not slow")

    def test_a_car_that_leaves_for_good_without_a_reroute(self):
        for second in range(20):
            self.fix(second, aside=0.0 if second < 5 else 60.0)
        found, = analyze.bad_reroutes(self.trip())
        self.assertEqual(("Lệch tuyến không reroute", 14.0), (found.kind, found.seconds))

    def test_a_quick_reroute_is_neither_slow_nor_suspect(self):
        # Turning off at 10 m/s: the new route arrives before the car is 30 m away.
        for second in range(20):
            self.fix(second, aside=max(0.0, (second - 5) * 10.0))
        for up, step in [(7_100, "request"), (8_400, "applied")]:
            self.lines.append({"e": "reroute", "t": up, "up": up, "step": step})
        self.lines.append({"e": "route", "t": 8_390, "up": 8_390, "why": "switch", "precision": 6,
                           "geometry": encode([(80 / METERS_PER_DEGREE, 30 / METERS_PER_DEGREE),
                                               (200 / METERS_PER_DEGREE, 150 / METERS_PER_DEGREE)])})
        item, = analyze.reroutes(self.trip())
        self.assertIsNotNone(item["left"])
        self.assertEqual([], list(analyze.bad_reroutes(self.trip())))

    def test_a_main_thread_stall_is_not_a_gps_gap(self):
        for second in range(10):
            self.fix(second)
        for line in self.lines:
            if line["e"] in ("fix", "draw") and 3_000 <= line["ft"] < 7_000:
                line["up"] = 7_000
        self.assertEqual([], list(analyze.gps_gaps(self.trip())))

    def test_jumps_forwards_and_on_a_bend(self):
        for second in range(6):
            self.fix(second, drawn=second * 10.0 + (80.0 if second >= 3 else 0.0),
                     drawn_aside=60.0 if second >= 5 else 0.0, brg=0.0 if second < 5 else 60.0)
        self.assertEqual([("Puck nhảy", 3.0), ("Puck nhảy", 5.0)],
                         [(found.kind, found.at) for found in analyze.puck_motion(self.trip())])

    def test_frames_while_off_screen_are_not_hitches(self):
        for second in range(10):
            self.fix(second)
        frame = {"e": "frames", "t": 0, "main": 60, "mainLate": 1, "map": 60, "mapLate": 0, "mapMax": 20}
        self.lines += [{**frame, "up": 2_000, "ms": 1000, "mainMax": 150},
                       {**frame, "up": 8_000, "ms": 4000, "mainMax": 4000},
                       {"e": "app.lifecycle", "t": 0, "up": 4_000, "state": "paused"},
                       {"e": "app.lifecycle", "t": 0, "up": 7_900, "state": "resumed"}]
        found, = analyze.slow_frames(self.trip())
        self.assertEqual(0.15, found.seconds)

    def test_a_reroute_on_the_route_is_reported_as_suspect(self):
        for second in range(20):
            self.fix(second)
        self.lines.append({"e": "reroute", "t": 0, "up": 8_100, "step": "request"})
        self.assertIn("reroute nhầm?", analyze.report([self.trip()]))

    def test_the_report_holds_no_coordinates(self):
        for second in range(20):
            self.fix(second, aside=60.0)
        self.lines.append({"e": "app.mark", "t": 0, "up": 9_000, "label": "Giật"})
        text = analyze.report([self.trip()])
        self.assertIn("Giật", text)
        for line in self.lines:
            if line.get("lat"):
                self.assertNotIn(str(line["lat"])[:8], text)

    def test_a_file_cut_inside_a_character_is_still_read(self):
        with tempfile.TemporaryDirectory() as folder:
            path = os.path.join(folder, "nav-test.jsonl")
            with open(path, "wb") as out:
                out.write(b'{"e":"session","up":0}\n\n' + '{"e":"mark","up":1,"label":"Giật'.encode()[:-1])
            trip = analyze.Trip(path)
        self.assertEqual((1, 1), (len(trip.events), trip.broken))

    def test_polyline_round_trip(self):
        points = [(10.5, 106.25), (10.500123, 106.249), (-3.25, 0.5)]
        for expected, actual in zip(points, analyze.decode_polyline(encode(points), 6)):
            self.assertTrue(all(math.isclose(a, b, abs_tol=1e-6) for a, b in zip(expected, actual)))


if __name__ == "__main__":
    unittest.main()
