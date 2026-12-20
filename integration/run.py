"""Run the Android FleetClient test against a disposable HTTPS fleet service."""
import argparse
import os
from pathlib import Path
import ssl
import subprocess
import sys
import tempfile
import threading
import time

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent
sys.dont_write_bytecode = True
sys.path.insert(0, str(ROOT / "server"))

from fleet import Fleet
from service import Handler, ThreadingHTTPServer


def local_tls(directory):
    """Generate a certificate valid for the loopback address only."""
    cert = directory / "local.pem"
    key = directory / "local.key"
    config = directory / "openssl.cnf"
    config.write_text("""[req]
distinguished_name=dn
x509_extensions=v3
prompt=no
[dn]
CN=127.0.0.1
[v3]
subjectAltName=IP:127.0.0.1
""")
    subprocess.run([
        "openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", "1",
        "-keyout", key, "-out", cert, "-config", config,
    ], check=True)
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.load_cert_chain(cert, key)
    return context


def test_fleet(directory):
    def deliver(phone, code):
        (directory / ("sms" + phone)).write_text(code)

    def notify(phone):
        with (directory / "alert").open("a") as alerts:
            print(phone, file=alerts)

    def clock():
        # Advance the service clock for OTP retries and token expiry.
        offset = int((directory / "offset").read_text())
        return time.time() + offset

    (directory / "offset").write_text("0")
    return Fleet(str(directory / "fleet.db"), deliver, clock=clock, notify=notify)


def run_test(directory, offline):
    tls = local_tls(directory)
    with ThreadingHTTPServer(("127.0.0.1", 0), Handler) as server:
        server.fleet = test_fleet(directory)
        server.socket = tls.wrap_socket(server.socket, server_side=True)
        (directory / "endpoint").write_text(f"https://127.0.0.1:{server.server_port}")
        thread = threading.Thread(target=server.serve_forever, daemon=True)
        thread.start()
        try:
            wrapper = "gradlew.bat" if os.name == "nt" else "gradlew"
            command = [str(ROOT / wrapper)]
            if offline:
                command.append("--offline")
            command.extend([
                "-I", str(HERE / "test.init.gradle"), ":app:testDebugUnitTest",
                "--tests", "dev.triplog.fleet.LocalHttpsFleetTest",
            ])
            env = dict(os.environ, TRIPLOG_HTTPS_TEMP=str(directory))
            return subprocess.run(command, cwd=ROOT, env=env).returncode
        finally:
            server.shutdown()
            thread.join()


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--offline", action="store_true", help="Use cached Gradle dependencies.")
    args = parser.parse_args()
    with tempfile.TemporaryDirectory(prefix="triplog-https-") as temp:
        sys.exit(run_test(Path(temp).resolve(), args.offline))
