"""Provide a local JWT issuer for the lab 4 demonstrations."""

import base64
from hashlib import sha256
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
from pathlib import Path
import subprocess
import sys
import time
from uuid import uuid4


STATE = Path("/var/lib/lab4-auth")
ISSUER_URL = "http://demo-issuer:8080"


def base64url(data):
    return base64.urlsafe_b64encode(data).decode().rstrip("=")


def openssl(*command, input=None):
    return subprocess.run(["openssl", *command], input=input, capture_output=True, check=True).stdout


def public_key(private_key):
    if not private_key.exists():
        openssl("genrsa", "-out", private_key, "2048")
        private_key.chmod(0o600)
    modulus = openssl("rsa", "-in", private_key, "-noout", "-modulus").decode().strip().split("=", 1)[1]
    modulus_bytes = bytes.fromhex(modulus)
    return {"kid": sha256(modulus_bytes).hexdigest()[:16], "kty": "RSA", "alg": "RS256",
            "n": base64url(modulus_bytes), "e": "AQAB"}


def issue_token(private_key, issuer_url, key_id, subject, *, lifetime=900, **claims):
    now = int(time.time())
    header = base64url(json.dumps({"kid": key_id, "alg": "RS256"}).encode())
    payload = base64url(json.dumps({"iss": issuer_url, "sub": subject, "iat": now,
                                   "exp": now + lifetime, **claims}).encode())
    unsigned = f"{header}.{payload}"
    signature = openssl("dgst", "-sha256", "-sign", private_key, input=unsigned.encode())
    return f"{unsigned}.{base64url(signature)}"


def create_issuer(private_key, address=("127.0.0.1", 0), issuer_url=None):
    jwk = public_key(private_key)

    class IssuerHandler(BaseHTTPRequestHandler):
        def do_GET(self):
            if self.path == "/.well-known/openid-configuration":
                document = {"issuer": issuer_url, "jwks_uri": f"{issuer_url}/jwks"}
            elif self.path == "/jwks":
                document = {"keys": [jwk]}
            else:
                self.send_error(404)
                return
            data = json.dumps(document).encode()
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

        def log_message(self, *_):
            pass

    issuer = ThreadingHTTPServer(address, IssuerHandler)
    issuer_url = issuer_url or f"http://127.0.0.1:{issuer.server_port}"

    def token(subject, **claims):
        return issue_token(private_key, issuer_url, jwk["kid"], subject, **claims)

    return issuer, issuer_url, token


def main():
    key = STATE / "jwt.pem"
    user_file = STATE / "user-id"
    if sys.argv[1:] == ["token"]:
        subject = user_file.read_text().strip()
        print(issue_token(key, ISSUER_URL, public_key(key)["kid"], subject, lifetime=7200))
        return

    STATE.mkdir(parents=True, exist_ok=True)
    if not user_file.exists():
        user_file.write_text(str(uuid4()))
    server, _, token = create_issuer(key, ("0.0.0.0", 8080), ISSUER_URL)
    with server:
        credentials = Path("/run/lab4-credentials")
        credentials.mkdir(parents=True, exist_ok=True)
        temporary = credentials / ".service-token"
        temporary.write_text(token("tracking-service", lifetime=86400, aud=["trading-service"],
                                   scope="trading:wallet:read"))
        temporary.replace(credentials / "tracking.trading-service-token")
        server.serve_forever()


if __name__ == "__main__":
    main()
