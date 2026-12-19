#!/usr/bin/env python3
"""Car log for the PC Phone stall investigation (diagnose skill, section 7).
Writes timestamped JSON lines: every non-state pcphone event, plus status fields when they change."""
import json, subprocess, threading, time, os, datetime
DIR = "/mnt/sdcard/Android/data/com.termux/files/workspace/vc-logs"
os.makedirs(DIR, exist_ok=True)
path = os.path.join(DIR, datetime.date.today().isoformat() + "-car.jsonl")
lock = threading.Lock()
def write(kind, data):
    line = json.dumps({"t": datetime.datetime.now().isoformat(timespec="milliseconds"), "src": kind, **data})
    with lock, open(path, "a") as f:
        f.write(line + "\n")
def events():
    while True:
        p = subprocess.Popen(["pcphone", "events"], stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True)
        for l in p.stdout:
            try: d = json.loads(l)
            except Exception: continue
            if d.get("event") != "state": write("event", d)
        write("note", {"msg": "events stream ended, reconnecting"}); time.sleep(2)
FIELDS = ("car_route", "capture_input", "capture_frames", "speaking", "listening", "stalls", "capture_route_retries", "muted_by_user", "engine")
def status():
    last = {}
    while True:
        try:
            d = json.loads(subprocess.run(["pcphone", "status"], capture_output=True, text=True, timeout=10).stdout)
            cur = {k: d.get(k) for k in FIELDS}
            changed = any(cur[k] != last.get(k) for k in FIELDS if k != "capture_frames")
            reset = last and (cur["capture_frames"] or 0) < (last.get("capture_frames") or 0)
            if not last or changed or reset:
                write("status", {**cur, "frames_reset": bool(reset)})
            last = cur
        except Exception as e:
            write("note", {"msg": "status failed: %s" % e})
        time.sleep(2)
threading.Thread(target=events, daemon=True).start()
write("note", {"msg": "car log started"})
status()
