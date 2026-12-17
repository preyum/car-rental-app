"""Loopback RPC adapter. Put a TLS reverse proxy in front of this process."""
import http.client
import json
import os
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlsplit

from fleet import Fleet, RpcError


def send_message(url, phone, message):
    """Send only to an operator-provided HTTPS gateway."""
    endpoint = urlsplit(url)
    secret = os.environ.get("FLEET_SMS_TOKEN")
    if endpoint.scheme != "https" or not endpoint.hostname or not secret:
        raise RpcError("SMS delivery is not configured.", 503)
    path = endpoint.path or "/"
    if endpoint.query:
        path += "?" + endpoint.query
    payload = json.dumps({"to": phone, "message": message})
    client = http.client.HTTPSConnection(endpoint.hostname, endpoint.port, timeout=8)
    try:
        client.request("POST", path, body=payload, headers={
            "Authorization": "Bearer " + secret,
            "Content-Type": "application/json",
        })
        if not 200 <= client.getresponse().status < 300:
            raise RpcError("SMS delivery failed. Please try again later.", 503)
    except (OSError, http.client.HTTPException) as exc:
        raise RpcError("SMS delivery failed. Please try again later.", 503) from exc
    finally:
        client.close()


def deliver_sms(phone, code):
    send_message(os.environ.get("FLEET_SMS_URL", ""), phone,
                 f"Trip Log sign-in code {code}. Expires in 5 minutes.")


def notify_rider(phone):
    url = os.environ.get("FLEET_ASSIGNMENT_SMS_URL")
    if url:
        send_message(url, phone, "Trip Log has a new trip for you. Open the app to review your assignment.")


class Handler(BaseHTTPRequestHandler):
    timeout = 15

    def respond(self, status, data):
        encoded = json.dumps(data, allow_nan=False).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(encoded)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(encoded)

    def do_POST(self):
        try:
            if self.path != "/rpc":
                raise RpcError("Unknown endpoint.", 404)
            if self.headers.get_content_type() != "application/json":
                raise RpcError("Use application/json.", 415)
            length = int(self.headers.get("Content-Length", "0"))
            if not 0 < length <= 262144:
                raise RpcError("Invalid request length.", 413)
            request = json.loads(self.rfile.read(length))
            if not isinstance(request, dict):
                raise RpcError("Expected a JSON object.")
            auth = self.headers.get("Authorization", "")
            token = auth[7:] if auth.startswith("Bearer ") else ""
            result = self.server.fleet.call(request, token)
        except RpcError as exc:
            self.respond(exc.status, {"error": str(exc)})
        except (ValueError, OverflowError, RecursionError):
            self.respond(400, {"error": "Invalid request data."})
        except Exception:
            self.respond(500, {"error": "Could not process the request. Retry shortly."})
        else:
            self.respond(200, result)


if __name__ == "__main__":
    os.umask(0o077)
    with ThreadingHTTPServer(("127.0.0.1", int(os.environ.get("FLEET_PORT", "8765"))), Handler) as server:
        server.fleet = Fleet(os.environ["FLEET_DB"], deliver_sms, notify=notify_rider)
        server.serve_forever()
