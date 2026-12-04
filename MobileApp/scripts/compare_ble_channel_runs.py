#!/usr/bin/env python3
"""Summarize isolated, single-process debug captures without printing peer or document data."""

import argparse
import math
import re
from pathlib import Path


def percentile(samples, fraction):
    if not samples:
        return "unavailable"
    return str(sorted(samples)[math.ceil(fraction * len(samples)) - 1])


def report(path):
    trials = set()
    sockets = set()
    first = None
    last = None
    reset = False
    peak_pending = None
    preview_waits = []
    edit_waits = []
    with path.open(errors="replace") as stream:
        for line in stream:
            trial = re.search(r"\bhuddle_channel trial=(baseline|candidate)\b", line)
            socket = re.search(r"\bhuddle_channel encrypted=(gatt|l2cap)\b", line)
            if trial:
                trials.add(trial.group(1))
            if socket:
                sockets.add(socket.group(1))
            if "HuddleNearby" not in line:
                continue
            frame = re.search(r"\btransport t_ms=(\d+) total_bytes=(\d+)\b", line)
            if frame:
                point = tuple(map(int, frame.groups()))
                if last and (point[0] < last[0] or point[1] < last[1]):
                    reset = True
                if first is None:
                    first = point
                last = point
            pending = re.search(r"\bqueued_messages=(\d+)\b", line)
            if pending:
                peak_pending = max(peak_pending or 0, int(pending.group(1)))
            delay = re.search(r"\bwait_ms=(\d+)\b", line)
            if delay and "stage=dispatch " in line:
                if "packet=CanvasPreview" in line:
                    preview_waits.append(int(delay.group(1)))
                elif "packet=CanvasOperationRequest " in line:
                    edit_waits.append(int(delay.group(1)))

    rate = "unavailable"
    if first and last and not reset and last[0] > first[0]:
        rate = f"{1000 * (last[1] - first[1]) / (last[0] - first[0]):.0f}"
    print(f"{path.name}: trial={','.join(sorted(trials)) or 'unknown'} encrypted={','.join(sorted(sockets)) or 'unknown'}")
    print(f"  terminal frame bytes/s: {rate}; sampled peak pending: {peak_pending if peak_pending is not None else 'unavailable'}")
    for label, samples in (("preview", preview_waits), ("edit", edit_waits)):
        print(f"  {label} dispatch wait ms: n={len(samples)} p50={percentile(samples, .5)} p95={percentile(samples, .95)}")


def first_paints(path, stages):
    paints = {}
    with path.open(errors="replace") as stream:
        for line in stream:
            if "HuddleNearby" not in line:
                continue
            match = re.search(r"stage=(\w+) stroke=([0-9a-f]+) wall_ms=(\d+)", line)
            if match and match[1] in stages:
                stroke, at = match[2], int(match[3])
                paints[stroke] = min(at, paints.get(stroke, at))
    return paints


def paint_latency(label, writer, remote):
    matches = [remote[key] - down for key, down in writer.items() if key in remote]
    print(f"  {label} matched: {len(matches)}/{len(writer)}")
    if any(delta < 0 for delta in matches):
        print("  invalid timing: negative cross-device delay; verify synchronized clocks and trial boundaries")
    elif matches:
        print(f"  {label} ms (synchronized clocks required): p50={percentile(matches, .5)} "
              f"p95={percentile(matches, .95)}")


def compare_paints(writer, observer):
    starts = first_paints(writer, {"local_first_draw"})
    lifts = first_paints(writer, {"local_pen_up"})
    visible = first_paints(observer, {"object_first_draw", "remote_first_draw"})
    canonical = first_paints(observer, {"object_first_draw"})
    paint_latency("first visible", starts, visible)
    paint_latency("first canonical draw", starts, canonical)
    # Very short taps can finish between two render frames. Pen-up still records every completed gesture.
    gestures = lifts or starts
    ordinals = {stroke: i for i, stroke in enumerate(sorted(gestures, key=gestures.get), 1)}
    print(f"  remote visible / canonical for writer gestures: "
          f"{len(gestures.keys() & visible.keys())}/{len(gestures)} / "
          f"{len(gestures.keys() & canonical.keys())}/{len(gestures)}")
    # First paints in the same millisecond are indistinguishable. Keep the writer order for ties.
    observed = sorted(gestures.keys() & visible.keys(), key=lambda stroke: (visible[stroke], ordinals[stroke]))
    latest = 0
    overtaken = []
    for stroke in observed:
        if ordinals[stroke] < latest:
            overtaken.append(ordinals[stroke])
        latest = max(latest, ordinals[stroke])
    print(f"  earlier strokes first seen after later ones (writer ordinals): {overtaken}")
    if not lifts or not starts.keys() <= lifts.keys() or not lifts.keys() <= canonical.keys():
        print("  catch-up after final lift: unavailable (incomplete lift or canonical capture)")
    else:
        delay = max(canonical[s] for s in lifts) - max(lifts.values())
        print(f"  caught up after final lift ms (synchronized clocks required): {max(0, delay)}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("capture", type=Path, nargs="+", help="One fresh app process per log")
    parser.add_argument("--writer", type=Path, help="Optional writer log for the same isolated trial with synchronized clocks")
    args = parser.parse_args()
    for capture in args.capture:
        report(capture)
        if args.writer:
            compare_paints(args.writer, capture)
