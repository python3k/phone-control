#!/usr/bin/env python3
"""Car log for the PC Phone stall investigation (diagnose skill, section 7).
Writes timestamped JSON lines: every non-state pcphone event, plus status fields when they change."""
import json, subprocess, threading, time, os, datetime, re
DIR = "/mnt/sdcard/Android/data/com.termux/files/workspace/vc-logs"
KEEP_DAYS = 14
KEPT_UNTIL_SOLVED = ("2026-12-18", "2026-12-19", "2026-12-20")  # evidence for the open microphone fault
PICTURE_FIELDS = ("png", "jpeg")
os.makedirs(DIR, exist_ok=True)
def expired(names, today):
    oldest_kept = (today - datetime.timedelta(days=KEEP_DAYS)).isoformat()
    dated = [(re.match(r"(\d{4}-\d{2}-\d{2})-car.*\.jsonl$", n), n) for n in names]
    return [n for m, n in dated if m and m[1] < oldest_kept and m[1] not in KEPT_UNTIL_SOLVED]
for name in expired(os.listdir(DIR), datetime.date.today()):
    os.remove(os.path.join(DIR, name))
path = os.path.join(DIR, datetime.date.today().isoformat() + "-car.jsonl")
lock = threading.Lock()
def write(kind, data):
    data = {k: v for k, v in data.items() if k not in PICTURE_FIELDS}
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
