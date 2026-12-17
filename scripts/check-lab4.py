"""Verify the lab 4 demo or keep its local stack running for Postman."""

import argparse
from contextlib import ExitStack
import json
import os
from pathlib import Path
import secrets
import socket
import subprocess
import sys
from tempfile import TemporaryDirectory
from threading import Thread
import time
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen
from uuid import uuid4

from lab4_auth import create_issuer


ROOT = Path(__file__).resolve().parents[1]
SERVICES = ("market-data", "analyzer", "tracking", "trading", "portfolio", "gateway")
MINT = "BSBkEGZfkitKTHVaC8VvCJ37Fj5r7XjssBeesic6mjwZ"
DEMO_TOKEN_HOURS = 2


def run(command, **options):
    return subprocess.run(command, cwd=ROOT, check=True, **options)


def free_port(port=0):
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", port))
        return sock.getsockname()[1]


def wait(check, description, timeout=90):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        try:
            if check():
                return
        except (URLError, TimeoutError):
            pass
        time.sleep(0.5)
    raise RuntimeError(f"Timed out waiting for {description}")


def start_test_issuer(stack, directory):
    """Serve ephemeral JWT metadata and a public key on loopback for this test."""
    issuer, issuer_url, token = create_issuer(directory / "jwt.pem")
    stack.enter_context(issuer)
    Thread(target=issuer.serve_forever, daemon=True).start()
    stack.callback(issuer.shutdown)
    return issuer_url, token


def start_postgres(stack, project, database, password):
    container = f"{project}-{database.replace('_', '-')}"
    run(["docker", "run", "--rm", "-d", "--name", container, "-p", "127.0.0.1::5432",
         "-e", f"POSTGRES_DB={database}", "-e", f"POSTGRES_USER={database}",
         "-e", "POSTGRES_PASSWORD", "postgres:17"],
        env=dict(os.environ, POSTGRES_PASSWORD=password), stdout=subprocess.DEVNULL)
    stack.callback(subprocess.run, ["docker", "rm", "-f", container], stdout=subprocess.DEVNULL, timeout=30)
    binding = run(["docker", "port", container, "5432/tcp"], capture_output=True, text=True).stdout.strip()
    return container, f"jdbc:postgresql://{binding}/{database}"


def stop(process):
    if process.poll() is None:
        process.terminate()
        try:
            process.wait(timeout=15)
        except subprocess.TimeoutExpired:
            process.kill()
            process.wait()


def request(url, token=None, body=None, headers=None):
    request_headers = {"Accept": "application/json, application/problem+json", **(headers or {})}
    if token:
        request_headers["Authorization"] = f"Bearer {token}"
    data = None
    if body is not None:
        request_headers["Content-Type"] = "application/json"
        data = json.dumps(body).encode()
    try:
        with urlopen(Request(url, data=data, headers=request_headers), timeout=6) as response:
            return response.status, response.headers.get_content_type(), json.load(response)
    except HTTPError as error:
        with error:
            return error.code, error.headers.get_content_type(), json.load(error)


def expect_problem(response, status):
    code, content_type, body = response
    assert code == status and content_type == "application/problem+json", response
    assert body["status"] == status and body.keys() >= {"type", "title", "detail"}, body


def verify(env, market_data, trading, user):
    gateway = env["GATEWAY_URL"]
    token = env["ACCESS_TOKEN"]
    expect_problem(request(f"{gateway}/api/v1/tracking/wallets"), 401)
    analysis_url = f"{gateway}/api/v1/analysis/{MINT}"
    wait(lambda: request(analysis_url, token)[0] == 200, "analysis of the demo token")
    analysis = request(analysis_url, token)[2]
    assert analysis["mint"] == MINT and analysis["marketData"]["price"] == 0.00001234, analysis

    calls = f"{gateway}/api/v1/tracking/calls"
    headers = {"Idempotency-Key": str(uuid4())}
    body = {"mint": MINT, "text": "Lab 4 demo call"}
    status, _, created = request(calls, token, body, headers)
    assert status == 201 and created["tokenSymbol"] == "MEME", created
    assert created["priceUsdAtPublication"] == analysis["marketData"]["price"], created
    expect_problem(request(calls, token, {**body, "text": "Different call"}, headers), 409)
    expect_problem(request(calls, token, {**body, "mint": "1" * 32}, {"Idempotency-Key": str(uuid4())}), 404)

    stop(market_data)
    expect_problem(request(analysis_url, token), 503)
    status, _, replayed = request(calls, token, body, headers)
    assert status == 201 and replayed == created, replayed
    expect_problem(request(calls, token, body, {"Idempotency-Key": str(uuid4())}), 503)
    print("Analyzer → market-data and tracking → market-data verified, including outages and idempotent replay", flush=True)

    run([sys.executable, "scripts/demo-copy-saga.py"], env=env, timeout=180)
    wallet = run(["docker", "exec", trading, "psql", "-U", "trading", "-tAc",
                  "SELECT id FROM demo_wallets ORDER BY id LIMIT 1"], capture_output=True, text=True).stdout.strip()
    internal_path = f"/internal/v1/wallets/{wallet}/execution-info?userId="
    trading_url = env["TRADING_URL"] + internal_path
    assert request(gateway + internal_path + user, token)[0] == 404
    expect_problem(request(trading_url + user, token), 403)
    expect_problem(request(trading_url + str(uuid4()), env["TRADING_SERVICE_TOKEN"]), 404)
    status, _, info = request(trading_url + user, env["TRADING_SERVICE_TOKEN"])
    assert status == 200 and info["walletId"] == wallet and info["canTrade"], info
    print("Tracking → trading and internal route protection verified", flush=True)


def serve_demo(env, processes):
    gateway = env["GATEWAY_URL"]
    token = env["ACCESS_TOKEN"]
    wait(lambda: request(f"{gateway}/api/v1/analysis/{MINT}", token)[0] == 200,
         "analysis of the demo token")
    print(f"\nLab 4 demo is ready. Set these variables in Postman:\n"
          f"baseUrl = {gateway}\naccessToken = {token}\n"
          f"Demo tokens are valid for {DEMO_TOKEN_HOURS} hours from startup. "
          "Press Ctrl+C to stop the stack.\n", flush=True)
    try:
        while True:
            for name, process in processes.items():
                if process.poll() is not None:
                    raise RuntimeError(f"{name} exited with code {process.returncode}")
            time.sleep(1)
    except KeyboardInterrupt:
        print("Stopping the lab 4 demo stack…", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--skip-build", action="store_true", help="Use the existing Maven JARs")
    parser.add_argument("--serve", action="store_true", help="Keep the stack running until Ctrl+C")
    parser.add_argument("--gateway-port", type=int, default=8086, help="Gateway port in serve mode (default: 8086)")
    args = parser.parse_args()
    if args.serve:
        if not 1 <= args.gateway_port <= 65535:
            parser.error("--gateway-port must be between 1 and 65535")
        try:
            free_port(args.gateway_port)
        except OSError as error:
            parser.error(f"Gateway port {args.gateway_port} is unavailable ({error.strerror}). Choose another --gateway-port.")

    run(["docker", "info", "--format", "{{.ServerVersion}}"], stdout=subprocess.DEVNULL, timeout=20)
    if not args.skip_build:
        for service in SERVICES:
            run([f"services/{service}/mvnw", "-B", "verify", "-f", f"services/{service}/pom.xml"], timeout=300)

    project = f"hxku-lab4-{secrets.token_hex(4)}"
    password = secrets.token_urlsafe(24)
    with ExitStack() as stack:
        directory = Path(stack.enter_context(TemporaryDirectory(prefix="hxku-lab4-")))
        issuer_url, make_token = start_test_issuer(stack, directory)
        user = str(uuid4())
        kafka_port = free_port()
        token_lifetime = DEMO_TOKEN_HOURS * 3600 if args.serve else 900
        env = dict(os.environ, JWT_ISSUER_URI=issuer_url, ACCESS_TOKEN=make_token(user, lifetime=token_lifetime),
                   TRADING_SERVICE_TOKEN=make_token("tracking-service", lifetime=token_lifetime,
                                                    aud=["trading-service"], scope="trading:wallet:read"),
                   KAFKA_PORT=str(kafka_port), KAFKA_BOOTSTRAP_SERVERS=f"localhost:{kafka_port}")
        containers = {}
        for service in SERVICES[:-1]:
            database = service.replace("-", "_")
            prefix = database.upper()
            containers[database], env[f"{prefix}_DB_URL"] = start_postgres(stack, project, database, password)
            env.update({f"{prefix}_DB_USER": database, f"{prefix}_DB_PASSWORD": password})
        compose = ["docker", "compose", "-p", project, "-f", "services/docker/compose.market-data.yaml"]
        stack.callback(subprocess.run, compose + ["down", "--volumes"], cwd=ROOT, env=env, timeout=60)
        run(compose + ["up", "-d", "--wait", "--wait-timeout", "90", "kafka"], env=env, timeout=120)
        redis = f"{project}-redis"
        run(["docker", "run", "--rm", "-d", "--name", redis, "-p", "127.0.0.1::6379", "redis:7.4-alpine"],
            stdout=subprocess.DEVNULL)
        stack.callback(subprocess.run, ["docker", "rm", "-f", redis], stdout=subprocess.DEVNULL, timeout=30)
        binding = run(["docker", "port", redis, "6379/tcp"], capture_output=True, text=True).stdout.strip()
        env["REDIS_HOST"], env["REDIS_PORT"] = binding.split(":")
        ports = {service: free_port() for service in SERVICES}
        if args.serve:
            ports["gateway"] = args.gateway_port
        for service, port in ports.items():
            env[f"{service.upper().replace('-', '_')}_URL"] = f"http://127.0.0.1:{port}"

        processes = {}
        try:
            for service, port in ports.items():
                jar = ROOT / "services" / service / "target" / f"{service}-0.0.1-SNAPSHOT.jar"
                log = stack.enter_context((directory / f"{service}.log").open("w"))
                processes[service] = subprocess.Popen(["java", "-jar", jar, "--spring.profiles.active=demo",
                    f"--server.port={port}", "--server.address=127.0.0.1"], env=env, cwd=ROOT,
                    stdout=log, stderr=subprocess.STDOUT, start_new_session=args.serve)
                stack.callback(stop, processes[service])
            for service, port in ports.items():
                wait(lambda: request(f"http://127.0.0.1:{port}/actuator/health")[0] == 200, f"{service} health")
            if args.serve:
                serve_demo(env, processes)
            else:
                verify(env, processes["market-data"], containers["trading"], user)
        except Exception:
            for log in sorted(directory.glob("*.log")):
                print(f"\n--- {log.stem} ---", file=sys.stderr)
                print("\n".join(log.read_text(errors="replace").splitlines()[-24:]), file=sys.stderr)
            raise
    print("Lab 4 demo stopped" if args.serve else "Lab 4 checks passed", flush=True)


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        raise SystemExit(130) from None
