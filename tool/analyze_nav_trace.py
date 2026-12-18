#!/usr/bin/env python3
"""Turns navigation recordings (NavigationTrace, one .jsonl per trip) into a report of
where navigation was slow, frozen or jumpy.

    python3 tool/analyze_nav_trace.py nav-*.jsonl > report.md

The report holds no coordinates: places are given as time since the trip started.
"""

import argparse
import bisect
import json
import math
import os

MOVING_MPS = 2.0            # below it GPS noise looks like movement
FIX_GAP_SECONDS = 2.5       # fixes are asked for every second
FROZEN_DRAWN_METERS = 1.0   # the puck moved less than this ...
FROZEN_CAR_METERS = 5.0     # ... while the car moved more than this
SIDEWAYS_METERS = 10.0
JUMP_METERS = 15.0          # change of the puck's offset from the raw GPS in one fix
BACKWARD_METERS = 3.0
SPIN_DEGREES = 20.0
LEAVING_ROUTE_METERS = 10.0 # raw GPS this far from the route: perhaps leaving it ...
LEFT_ROUTE_METERS = 30.0    # ... and it did leave if it then gets this far
LEFT_ROUTE_FIXES = 5        # without a reroute: for this many fixes
AFTER_SWITCH_SECONDS = 15.0 # how long to watch the car leave a route already replaced
SLOW_REROUTE_SECONDS = 6.0  # from leaving the route to driving on the new one
SLOW_FRAME_MILLIS = 100     # a main-thread hitch this long is visible on its own
MARK_BEFORE, MARK_AFTER = 8.0, 1.0  # seconds around a driver's mark


# ---------------------------------------------------------------- geometry

def meters_xy(a, b):
    """East and north metres from a to b, both (lat, lng)."""
    scale = 111_320.0
    return ((b[1] - a[1]) * scale * math.cos(math.radians(a[0])), (b[0] - a[0]) * scale)


def meters(a, b):
    return math.hypot(*meters_xy(a, b))


def turn(a, b):
    return abs((b - a + 180) % 360 - 180)


def decode_polyline(text, precision):
    points, index, lat, lng = [], 0, 0, 0
    while index < len(text):
        deltas = []
        for _ in range(2):
            shift = value = 0
            while True:
                byte = ord(text[index]) - 63
                index += 1
                value |= (byte & 0x1F) << shift
                shift += 5
                if byte < 0x20:
                    break
            deltas.append(~(value >> 1) if value & 1 else value >> 1)
        lat += deltas[0]
        lng += deltas[1]
        points.append((lat / 10 ** precision, lng / 10 ** precision))
    return points


class Line:
    """Distances to a route, for points that come in driving order."""

    NEARBY = 30  # segments

    def __init__(self, points):
        self.points = points
        self.last = 0

    def distance(self, point):
        # Near the place found last, or else anywhere.
        best = self._nearest(point, self.last - self.NEARBY, self.last + self.NEARBY)
        if best[0] > LEAVING_ROUTE_METERS:
            best = self._nearest(point, 0, len(self.points))
        self.last = best[1]
        return best[0]

    def _nearest(self, point, first, last):
        best = (math.inf, 0)
        for index in range(max(0, first), min(len(self.points) - 1, last)):
            start, end = self.points[index], self.points[index + 1]
            ex, ey = meters_xy(start, end)
            px, py = meters_xy(start, point)
            length = ex * ex + ey * ey
            along = 0.0 if length == 0 else max(0.0, min(1.0, (px * ex + py * ey) / length))
            best = min(best, (math.hypot(px - along * ex, py - along * ey), index))
        return best


# ---------------------------------------------------------------- reading

class Trip:
    def __init__(self, path):
        self.name = os.path.splitext(os.path.basename(path))[0]
        self.events = []
        self.broken = 0
        # replace: a killed app can leave half a character at the end.
        with open(path, encoding="utf-8", errors="replace") as lines:
            for line in filter(str.strip, lines):
                try:
                    event = json.loads(line)
                    event["e"], event["up"]
                except (ValueError, KeyError, TypeError):
                    self.broken += 1  # the last line of a killed app
                    continue
                self.events.append(event)
        self.events.sort(key=lambda event: event["up"])
        self.start = self.events[0]["up"] if self.events else 0
        for event in self.events:
            event["s"] = (event["up"] - self.start) / 1000.0
        self.fixes = self.of("fix")
        draws = {}
        for draw in self.of("draw"):
            draws.setdefault(draw["ft"], draw)
        for fix in self.fixes:
            fix["draw"] = draws.get(fix["ft"])
        self.fix_seconds = [fix["s"] for fix in self.fixes]
        self.background = self._background()

    def of(self, *kinds):
        return [event for event in self.events if event["e"] in kinds]

    def _background(self):
        """Stretches (from, to) the app was not on screen."""
        away, spans = None, []
        for event in self.of("app.lifecycle"):
            if event.get("state") in ("hidden", "paused", "detached"):
                away = event["s"] if away is None else away
            elif event.get("state") == "resumed" and away is not None:
                spans.append((away, event["s"]))
                away = None
        if away is not None:
            spans.append((away, self.seconds))
        return spans

    def is_moving(self, second):
        """Whether the car drove for the last seconds before `second`."""
        end = bisect.bisect_right(self.fix_seconds, second)
        near = self.fixes[max(0, end - 3):end]
        return len(near) == 3 and all(fix.get("spd", 0.0) >= MOVING_MPS for fix in near)

    def on_screen(self, start, end):
        return not any(start <= to and end >= since for since, to in self.background)

    @property
    def seconds(self):
        return self.events[-1]["s"] if self.events else 0.0


def position(event):
    return event["lat"], event["lng"]


# ---------------------------------------------------------------- findings

class Finding:
    """Something wrong from second `at` for `seconds`."""

    def __init__(self, kind, at, seconds, detail=""):
        self.kind, self.at, self.seconds, self.detail = kind, at, seconds, detail


def runs(items, test):
    """Consecutive items that pass test, as lists."""
    run = []
    for item in items:
        if test(item):
            run.append(item)
        elif run:
            yield run
            run = []
    if run:
        yield run


def gps_gaps(trip):
    # By the time of the fixes themselves: a busy main thread hands them over late.
    for previous, fix in zip(trip.fixes, trip.fixes[1:]):
        gap = (fix["ft"] - previous["ft"]) / 1000.0
        if gap > FIX_GAP_SECONDS:
            yield Finding("Mất nhịp GPS", previous["s"], gap, f"{gap:.1f} s không có fix")


def undrawn(trip):
    # A tick of the route being replaced draws nothing, on purpose.
    stale = {tick["ft"] for tick in trip.of("tick") if tick.get("stale")}
    for run in runs(trip.fixes, lambda fix: fix["draw"] is None and fix["ft"] not in stale):
        if len(run) < 2:
            continue  # the SDK may skip the first fix of a route
        yield Finding("Fix không được vẽ", run[0]["s"], run[-1]["s"] - run[0]["s"] + 1,
                      f"{len(run)} fix")


def puck_motion(trip):
    drawn = [fix for fix in trip.fixes if fix["draw"]]
    for a, b in zip(drawn, drawn[1:]):
        seconds = (b["ft"] - a["ft"]) / 1000.0
        if not 0 < seconds <= FIX_GAP_SECONDS:
            continue
        speed = b.get("spd", 0.0)
        before, after = a["draw"], b["draw"]
        east, north = meters_xy(position(before), position(after))
        moved = math.hypot(east, north)
        car = meters(position(a), position(b))
        if speed < 1.0:
            if "brg" in before and "brg" in after and turn(before["brg"], after["brg"]) > SPIN_DEGREES:
                yield Finding("Xoay khi đứng yên", b["s"], seconds)
            continue
        if speed < MOVING_MPS:
            continue
        if moved < FROZEN_DRAWN_METERS and car > FROZEN_CAR_METERS:
            yield Finding("Puck đứng", b["s"], seconds, f"xe đi {car:.0f} m")
            continue
        # How far the puck's place relative to the car shifted: needs no heading, so it
        # also sees jumps forwards and on bends.
        offset_before = meters_xy(position(a), position(before))
        offset_after = meters_xy(position(b), position(after))
        shift = math.dist(offset_before, offset_after)
        heading = b.get("brg")
        # On a bend neither heading describes the step.
        if heading is None or turn(heading, a.get("brg", heading)) > SPIN_DEGREES:
            if shift > JUMP_METERS:
                yield Finding("Puck nhảy", b["s"], seconds, f"{shift:.0f} m")
            continue
        radians = math.radians(heading)
        ahead = east * math.sin(radians) + north * math.cos(radians)
        aside = abs(east * math.cos(radians) - north * math.sin(radians))
        if ahead < -BACKWARD_METERS:
            yield Finding("Puck lùi", b["s"], seconds, f"{-ahead:.0f} m")
        elif aside > SIDEWAYS_METERS:
            yield Finding("Puck nhảy ngang", b["s"], seconds, f"{aside:.0f} m")
        elif shift > JUMP_METERS:
            yield Finding("Puck nhảy", b["s"], seconds, f"{shift:.0f} m")


def slow_frames(trip):
    for event in trip.of("frames"):
        stall = event["mainMax"] / 1000.0
        start = event["s"] - max(event["ms"] / 1000.0, stall)
        # Off screen the system stops the frames: not a hitch.
        if event["mainMax"] >= SLOW_FRAME_MILLIS and trip.on_screen(start, event["s"]):
            yield Finding("Giật giao diện", start, stall, f"luồng chính kẹt {event['mainMax']} ms")


def departures(trip):
    """(left, back) in seconds and the fixes far off, each time the car left its route."""
    routes = trip.of("route")
    for index, route in enumerate(routes):
        points = decode_polyline(route.get("geometry") or "", route.get("precision", 6))
        if len(points) < 2:
            continue
        line = Line(points)
        replaced = routes[index + 1]["s"] if index + 1 < len(routes) else math.inf
        # Past the switch too: a quick reroute replaces the route before the car is far off.
        fixes = [fix for fix in trip.fixes
                 if route["s"] <= fix["s"] < replaced + AFTER_SWITCH_SECONDS]
        distances = {id(fix): line.distance(position(fix)) for fix in fixes}
        for run in runs(fixes, lambda fix: distances[id(fix)] > LEAVING_ROUTE_METERS):
            far = sum(1 for fix in run if distances[id(fix)] > LEFT_ROUTE_METERS)
            if far and run[0]["s"] < replaced:
                yield run[0]["s"], min(run[-1]["s"], replaced), far


def reroutes(trip):
    """One dict per time the car left the route or a reroute was asked for."""
    events = trip.of("reroute")
    requests = [event for event in events if event["step"] in ("request", "otherRoute")]
    answers = [event for event in events if event["step"] in ("applied", "failed")]
    used = set()
    found = []
    for left, back, far in departures(trip):
        mine = [r for r in requests if left - 5 <= r["s"] <= back + 2 and id(r) not in used]
        used.update(id(r) for r in mine)
        if mine or far >= LEFT_ROUTE_FIXES:
            found.append({"left": left, "back": back, "requests": mine})
    for request in requests:
        if id(request) not in used:
            found.append({"left": None, "back": None, "requests": [request]})
    for item in found:
        first = item["requests"][0] if item["requests"] else None
        item["request"] = first["s"] if first else None
        item["answer"] = None
        if first and first["step"] == "otherRoute":
            item["answer"] = first  # switched to an alternative at once
        elif first:
            item["answer"] = next((answer for answer in answers if answer["s"] >= first["s"]), None)
    return sorted(found, key=lambda item: item["left"] if item["left"] is not None else item["request"])


def bad_reroutes(trip):
    for item in reroutes(trip):
        if item["left"] is None:
            yield Finding("Reroute nhầm?", item["request"], 0, "GPS không rời tuyến")
            continue
        answer = item["answer"]
        is_done = answer is not None and answer["step"] != "failed"
        until = answer["s"] if is_done else item["back"]
        seconds = until - item["left"]
        if item["request"] is None:
            yield Finding("Lệch tuyến không reroute", item["left"], seconds)
        elif not is_done or seconds > SLOW_REROUTE_SECONDS:
            yield Finding("Reroute chậm", item["left"], seconds,
                          "" if is_done else "không lấy được tuyến mới")


# ---------------------------------------------------------------- report

def percentile(values, share):
    ordered = sorted(values)
    return ordered[min(len(ordered) - 1, int(share * len(ordered)))]


def clock(seconds):
    return f"{int(seconds) // 60}:{int(seconds) % 60:02d}"


def table(out, header, rows):
    out.append("| " + " | ".join(header) + " |")
    out.append("|" + "---|" * len(header))
    out.extend("| " + " | ".join(str(cell) for cell in row) + " |" for row in rows)
    out.append("")


def stage_rows(trip):
    stages = [
        ("SDK dẫn đường → vẽ", [f["draw"]["up"] - f["up"] for f in trip.fixes if f["draw"]]),
        ("Xử lý 1 nhịp trên luồng chính", [t["ms"] for t in trip.of("tick")]),
        ("Khoảng cách giữa 2 fix", [b["ft"] - a["ft"]
                                     for a, b in zip(trip.fixes, trip.fixes[1:])]),
    ]
    for name, values in stages:
        if values:
            yield (name, f"{percentile(values, .5):.1f}", f"{percentile(values, .95):.1f}",
                   f"{max(values):.0f}")


def describe(trip, out):
    session = next(iter(trip.of("session")), {})
    distance = sum(meters(position(a), position(b)) for a, b in zip(trip.fixes, trip.fixes[1:])
                   if b.get("spd", 0) >= MOVING_MPS)
    out.append(f"## {trip.name}")
    out.append("")
    out.append(f"{clock(trip.seconds)} phút, {distance / 1000:.1f} km, {len(trip.fixes)} fix · "
               f"{session.get('device', '?')} (Android {session.get('sdk', '?')})")
    out.append("")
    if session.get("debuggable"):
        out.append("> Bản debug: số đo khung hình và thời gian xử lý chậm hơn thực tế. Chạy `--profile`.")
        out.append("")
    if session.get("simulated"):
        out.append("> Chuyến mô phỏng: GPS không phải GPS thật.")
        out.append("")
    if trip.broken:
        out.append(f"> Bỏ qua {trip.broken} dòng hỏng (app bị tắt giữa chừng).")
        out.append("")

    findings = sorted(
        (finding for detect in (gps_gaps, undrawn, puck_motion, slow_frames,
                        bad_reroutes)
         for finding in detect(trip)), key=lambda finding: finding.at)

    out.append("### Vấn đề, nhiều thời gian nhất trước")
    out.append("")
    kinds = {}
    for finding in findings:
        kinds.setdefault(finding.kind, []).append(finding)
    ranked = sorted(kinds.items(), key=lambda item: -sum(f.seconds for f in item[1]))
    if ranked:
        rows = []
        for kind, items in ranked:
            worst = max(items, key=lambda f: f.seconds)
            rows.append((kind, len(items), f"{sum(f.seconds for f in items):.0f}",
                         f"{clock(worst.at)} ({worst.seconds:.1f} s) {worst.detail}".strip()))
        table(out, ["Vấn đề", "Số lần", "Tổng (s)", "Nặng nhất"], rows)
    else:
        out.append("Không phát hiện vấn đề nào.")
        out.append("")

    marks(trip, findings, out)

    stages = list(stage_rows(trip))
    if stages:
        out.append("### Thời gian từng bước (ms)")
        out.append("")
        table(out, ["Bước", "P50", "P95", "Lớn nhất"], stages)

    reroute_table(trip, out)
    smoothness(trip, out)
    device(trip, out)


def marks(trip, findings, out):
    events = trip.of("app.mark")
    if not events:
        return
    out.append("### Chỗ người lái đánh dấu")
    out.append("")
    rows = []
    for mark in events:
        start, end = mark["s"] - MARK_BEFORE, mark["s"] + MARK_AFTER
        near = [f for f in findings if f.at < end and f.at + f.seconds > start]
        for event in trip.of("reroute", "gpsRecovery"):
            if start <= event["s"] <= end:
                near.append(Finding({"gpsRecovery": "khởi động lại GPS"}.get(
                    event["e"], f"reroute: {event.get('step')}"), event["s"], 0))
        fixes = [f for f in trip.fixes if start <= f["s"] <= end]
        speed = max((f.get("spd", 0) * 3.6 for f in fixes), default=0)
        seen = list(dict.fromkeys(f"{f.kind} {f.detail}".strip() for f in near))
        rows.append((clock(mark["s"]), mark.get("label", "?"), f"{speed:.0f}",
                     "; ".join(seen) or "log không thấy gì bất thường"))
    table(out, ["Lúc", "Đánh dấu", "km/h", f"Log thấy trong {MARK_BEFORE:.0f} s trước đó"], rows)


def reroute_table(trip, out):
    items = reroutes(trip)
    if not items:
        return
    out.append("### Rời tuyến và reroute")
    out.append("")

    def after(event_seconds, since):
        return "—" if event_seconds is None or since is None else f"{event_seconds - since:+.1f}"

    rows = []
    for item in items:
        answer = item["answer"]
        result = "không reroute" if item["request"] is None else (
            "chưa có trả lời" if answer is None else
            answer["step"] + (f" ({answer['detail']})" if "detail" in answer else ""))
        rows.append((clock(item["left"] if item["left"] is not None else item["request"]),
                     "có" if item["left"] is not None else "**không** (reroute nhầm?)",
                     after(item["request"], item["left"]),
                     after(answer["s"] if answer else None, item["request"]), result))
    table(out, ["Lúc", "GPS rời tuyến", "Yêu cầu sau (s)", "Tuyến mới sau (s)", "Kết quả"], rows)
    # API traffic gọi khi dẫn đường (không còn chặn reroute); bản ghi cũ (Route v4) không có `ms`.
    calls = [c for c in trip.of("traffic") if "ms" in c]
    if calls:
        times = [c["ms"] for c in calls]
        failed = sum(1 for c in calls if not c.get("ok"))
        out.append(f"API traffic: {len(calls)} lần gọi, {failed} lỗi, P50 {percentile(times, .5):.0f} ms, "
                   f"lớn nhất {max(times):.0f} ms.")
        out.append("")


def smoothness(trip, out):
    rows = []
    on_screen = [f for f in trip.of("frames") if trip.on_screen(f["s"] - f["ms"] / 1000.0, f["s"])]
    # Standing still the map has nothing to draw: a long frame then is not a slow one.
    moving = [f for f in on_screen if trip.is_moving(f["s"])]
    for name, frames, count, late, longest in (
            ("Luồng chính", on_screen, "main", "mainLate", "mainMax"),
            ("Bản đồ (lúc xe chạy)", moving, "map", "mapLate", "mapMax")):
        if not frames:
            continue
        total = sum(f[count] for f in frames)
        seconds = sum(f["ms"] for f in frames) / 1000.0
        rows.append((name, f"{total / max(seconds, 1):.0f}",
                     f"{sum(f[late] for f in frames) * 100 / max(total, 1):.1f}%",
                     max(f[longest] for f in frames)))
    flutter = trip.of("app.flutterFrames")
    total = sum(f["frames"] for f in flutter)
    if total:
        rows.append(("Flutter", "—", f"{sum(f['late'] for f in flutter) * 100 / total:.1f}%",
                     max(f["maxMs"] for f in flutter)))
    if rows:
        out.append("### Độ mượt")
        out.append("")
        table(out, ["", "Khung hình/s", "Khung hình trễ (> 33 ms)", "Lâu nhất (ms)"], rows)


def device(trip, out):
    samples = trip.of("device")
    if len(samples) < 2:
        return
    first, last = samples[0], samples[-1]
    hours = (last["up"] - first["up"]) / 3_600_000
    cpu = (last["cpuMs"] - first["cpuMs"]) * 100 / max(last["up"] - first["up"], 1)
    parts = [f"CPU {cpu:.0f}% của 1 nhân", f"heap tối đa {max(s['heapMb'] for s in samples)} MB",
             f"bộ nhớ native tối đa {max(s['nativeMb'] for s in samples)} MB"]
    if "tempC" in first and "tempC" in last:
        parts.append(f"pin {first['tempC']}→{last['tempC']} °C")
    if not any(s.get("charging") for s in samples) and first.get("battery", -1) >= 0 and hours > 0.1:
        parts.append(f"hao pin {(first['battery'] - last.get('battery', 0)) / hours:.0f}%/giờ")
    thermal = max((s.get("thermal") or 0 for s in samples), default=0)
    if thermal:
        parts.append(f"mức nóng cao nhất {thermal} (0–6)")
    out.append("### Thiết bị")
    out.append("")
    out.append("- " + ", ".join(parts) + ".")
    out.append("")


def report(trips):
    out = ["# Báo cáo chuyến đi", ""]
    for trip in trips:
        if trip.fixes:
            describe(trip, out)
        else:
            out += [f"## {trip.name}", "", "Không có fix nào.", ""]
    return "\n".join(out)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawTextHelpFormatter)
    parser.add_argument("traces", nargs="+")
    options = parser.parse_args()
    trips = [Trip(path) for path in options.traces]
    print(report(trips))


if __name__ == "__main__":
    main()
