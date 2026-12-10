"""Run a scheduled synthetic CSV feed through the same HTTPS import pipeline as a user."""
import argparse
import csv
import io
import json
import os
import secrets
import ssl
import sys
import time
from pathlib import Path
from urllib.error import HTTPError
from urllib.parse import urlsplit
from urllib.request import HTTPSHandler, HTTPRedirectHandler, Request, build_opener


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, hdrs, newurl):
        return None


class Client:
    def __init__(self, origin, ca):
        url = urlsplit(origin)
        if url.scheme != "https" or not url.hostname or url.username or url.password or url.path not in ("", "/") or url.query or url.fragment:
            raise ValueError("网关须为 HTTPS origin")
        self.origin = origin.rstrip("/") + "/api"
        self.opener = build_opener(NoRedirect(), HTTPSHandler(context=ssl.create_default_context(cafile=ca)))
        self.token = None

    def call(self, method, path, body=None, content_type="application/json"):
        if body is not None and not isinstance(body, bytes):
            body = json.dumps(body).encode()
        headers = {"Content-Type": content_type}
        if self.token:
            headers["Authorization"] = "Bearer " + self.token
        request = Request(self.origin + path, data=body, headers=headers, method=method)
        with self.opener.open(request, timeout=90) as response:
            data = response.read()
            return json.loads(data) if data else None


def upload(client, path, data, revision=None):
    boundary = "schedule-" + secrets.token_hex(20)
    separator = ("--" + boundary).encode()
    parts = [separator, b'Content-Disposition: form-data; name="file"; filename="scheduled.csv"',
             b"Content-Type: text/csv", b"", data]
    if revision is not None:
        parts += [separator, b'Content-Disposition: form-data; name="revision"', b"", str(revision).encode()]
    parts += [separator + b"--", b""]
    return client.call("POST", path, b"\r\n".join(parts), "multipart/form-data; boundary=" + boundary)


def import_csv(client, scope, data, source):
    reader = csv.DictReader(io.StringIO(data.decode("utf-8-sig"), newline=""))
    if not reader.fieldnames or reader.fieldnames.count("来源渠道") != 1 or not all(row["来源渠道"] == source for row in reader):
        raise ValueError("文件含未授权的来源")
    path = scope + "/import-batches"
    batch = upload(client, path, data)
    if batch["status"] == "COMMITTED":
        return batch["id"]
    batch_path = path + "/" + batch["id"]
    mapping = client.call("GET", batch_path + "/mapping")
    if any(not c["targetField"] or c["matchMethod"] != "SAME_NAME" for c in mapping["columns"]):
        raise ValueError("合成来源须使用同名标准表头")
    columns = [{k: c[k] for k in ("sourceIndex", "targetField")} for c in mapping["columns"]]
    saved = client.call("PUT", batch_path + "/mapping", {"revision": mapping["revision"], "columns": columns})
    preview = upload(client, batch_path + "/preview", data, saved["revision"])
    if preview["status"] == "COMMITTED":
        return preview["id"]
    if preview["status"] != "READY":
        raise ValueError("需人工核验或批次无效")
    committed = client.call("POST", batch_path + "/submit", {"revision": preview["revision"]})
    if committed["status"] != "COMMITTED":
        raise ValueError("批次未提交")
    return committed["id"]


def run(args):
    client = Client(args.origin, args.ca)
    scope = "/scopes/" + str(args.scope)
    runs = scope + "/scheduled-sources/" + str(args.source) + "/runs"
    login = {"username": os.environ["SCHEDULE_ACCOUNT"], "password": os.environ["SCHEDULE_PASSWORD"]}
    client.token = client.call("POST", "/session", login)["accessToken"]
    try:
        claim = client.call("POST", runs, {"action": "CLAIM"})
        if claim["state"] != "CLAIMED":
            return claim["state"]
        lease = claim["lease"]
        try:
            feed = json.loads(args.feed.read_text(encoding="utf-8"))
            reason = {401: "AUTH_EXPIRED", 403: "DENIED", 429: "RATE_LIMIT"}.get(feed["status"])
            if reason:
                return client.call("POST", runs, {"action": "PAUSE", "lease": lease, "reason": reason})["state"]
            if feed["status"] != 200:
                raise ValueError("合成来源暂时不可用")
            path = (args.feed.parent / feed["file"]).resolve()
            if not path.is_relative_to(args.feed.parent.resolve()) or path.suffix.lower() != ".csv":
                raise ValueError("合成 CSV 须位于来源目录")
            batch = import_csv(client, scope, path.read_bytes(), claim["source"])
        except (OSError, KeyError, ValueError, csv.Error):
            client.call("POST", runs, {"action": "FAILED", "lease": lease})
            raise
        return client.call("POST", runs, {"action": "SUCCESS", "lease": lease, "batchId": batch})["state"]
    finally:
        client.call("DELETE", "/session")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--origin", required=True)
    parser.add_argument("--ca")
    parser.add_argument("--scope", type=int, required=True)
    parser.add_argument("--source", type=int, required=True)
    parser.add_argument("--feed", type=Path, required=True)
    parser.add_argument("--once", action="store_true")
    args = parser.parse_args()
    while True:
        try:
            print(run(args), flush=True)
        except (HTTPError, OSError, ValueError, KeyError, csv.Error) as error:
            print("定期接入失败", getattr(error, "code", type(error).__name__), file=sys.stderr)
            if args.once:
                sys.exit(1)
        if args.once:
            break
        time.sleep(10)
