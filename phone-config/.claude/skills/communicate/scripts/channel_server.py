import http.server
import os
import json
import sys
import threading
import time
import urllib.parse

CONFIG = sys.argv[1]
FOLDER = sys.argv[2]
with open(CONFIG, encoding="utf-8") as source:
    settings = json.load(source)
BIND = settings["bind"]
PORT = int(settings.get("port", 8768))
TOKEN = settings["token"]
INBOX = FOLDER + "/inbox.jsonl"
OUTBOX = FOLDER + "/outbox.jsonl"
MAX_BYTES = 64 * 1024
MAX_WAIT_S = 60
IDLE_LIMIT_S = int(settings.get("idle_limit_s", 3600))
CLOSED_MARK = FOLDER + "/closed"
last_message_at = time.time()
changed = threading.Condition()


def append(path, sender, text):
    global last_message_at
    last_message_at = time.time()
    entry = {"t": time.strftime("%Y-%m-%dT%H:%M:%S%z"), "from": sender, "text": text}
    with changed:
        with open(path, "a", encoding="utf-8") as out:
            out.write(json.dumps(entry, ensure_ascii=False) + "\n")
        changed.notify_all()


def read_after(path, after):
    try:
        with open(path, encoding="utf-8") as source:
            lines = [line.strip() for line in source if line.strip()]
    except FileNotFoundError:
        lines = []
    return [{"n": index + 1, **json.loads(line)} for index, line in enumerate(lines) if index + 1 > after]


class Handler(http.server.BaseHTTPRequestHandler):
    def allowed(self):
        if self.headers.get("X-Token") == TOKEN:
            return True
        self.send_error(403, "wrong token")
        return False

    def read_body(self):
        length = int(self.headers.get("Content-Length", "0"))
        if length <= 0 or length > MAX_BYTES:
            self.send_error(400, "empty or too long")
            return None
        return self.rfile.read(length).decode("utf-8", "replace").strip()

    def reply(self, text, content_type="text/plain"):
        data = text.encode("utf-8")
        self.send_response(200)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_POST(self):
        if not self.allowed():
            return
        if self.path == "/to-phone":
            body = self.read_body()
            if body is not None:
                append(INBOX, "laptop", body)
                self.reply("delivered to the phone\n")
        elif self.path == "/to-laptop":
            body = self.read_body()
            if body is not None:
                append(OUTBOX, "phone", body)
                self.reply("queued for the laptop\n")
        else:
            self.send_error(404)

    def do_GET(self):
        if not self.allowed():
            return
        parsed = urllib.parse.urlparse(self.path)
        if parsed.path == "/health":
            self.reply("phone-channel\n")
        elif parsed.path == "/outbox":
            query = urllib.parse.parse_qs(parsed.query)
            after = int(query.get("after", ["0"])[0])
            wait = min(int(query.get("wait", ["0"])[0]), MAX_WAIT_S)
            deadline = time.time() + wait
            entries = read_after(OUTBOX, after)
            with changed:
                while not entries and time.time() < deadline:
                    changed.wait(deadline - time.time())
                    entries = read_after(OUTBOX, after)
            lines = "".join(json.dumps(entry, ensure_ascii=False) + "\n" for entry in entries)
            self.reply(lines, "application/x-ndjson")
        else:
            self.send_error(404)

    def log_message(self, *args):
        pass


def close_when_idle():
    while True:
        time.sleep(30)
        if time.time() - last_message_at > IDLE_LIMIT_S:
            with open(CLOSED_MARK, "w", encoding="utf-8") as out:
                out.write(time.strftime("%Y-%m-%dT%H:%M:%S%z") + " closed after %d s without messages\n" % IDLE_LIMIT_S)
            print("phone-channel closed: no messages for %d s" % IDLE_LIMIT_S, flush=True)
            os._exit(0)


if __name__ == "__main__":
    if os.path.exists(CLOSED_MARK):
        os.remove(CLOSED_MARK)
    threading.Thread(target=close_when_idle, daemon=True).start()
    server = http.server.ThreadingHTTPServer((BIND, PORT), Handler)
    print("phone-channel listening on %s:%d" % (BIND, PORT), flush=True)
    server.serve_forever()
