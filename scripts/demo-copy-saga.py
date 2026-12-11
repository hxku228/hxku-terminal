"""Exercise the copy-trade scenarios against the running demo services."""

import json
import os
from datetime import datetime, timedelta, timezone
from pathlib import Path
import subprocess
import time
from urllib.error import HTTPError
from urllib.request import Request, urlopen
from uuid import uuid4

ROOT = Path(__file__).resolve().parents[1]
DOCKER = ROOT / "services/docker"
TRACKING = os.getenv("TRACKING_URL", "http://localhost:8083")
TRADING = os.getenv("TRADING_URL", "http://localhost:8084")
PORTFOLIO = os.getenv("PORTFOLIO_URL", "http://localhost:8085")
MINTS = {
    "success": "BSBkEGZfkitKTHVaC8VvCJ37Fj5r7XjssBeesic6mjwZ",
    "failed": "Fjyq3ffGsQjb3YEvdPjQAZiCGCh1hYftWvhReL9f9BzT",
    "pending": "8P5BGPTwLDJC55Tua37C7yQiVM6WVXJw3LDetTjeAaxa",
}
WALLETS = {
    "success": "9AuDJoa2bDgcN2fisM9nBWdunvdNiyDiZo2dFCkArq2T",
    "failed": MINTS["failed"],
    "pending": MINTS["pending"],
}
TOKEN = os.environ["ACCESS_TOKEN"]


def request(url, method="GET", body=None, headers=None, expected=200):
    data = None if body is None else json.dumps(body).encode()
    req = Request(url, data=data, method=method, headers={
        "Authorization": f"Bearer {TOKEN}", "Content-Type": "application/json", **(headers or {})
    })
    try:
        with urlopen(req, timeout=5) as res:
            status, raw = res.status, res.read()
    except HTTPError as error:
        status, raw = error.code, error.read()
    if status != expected:
        raise RuntimeError(f"{method} {url}: expected {expected}, got {status}: {raw.decode()}")
    return json.loads(raw) if raw else None


def wait(check, description, timeout=45):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        try:
            result = check()
        except RuntimeError as error:
            if "got 404:" not in str(error):
                raise
        else:
            if result:
                return result
        time.sleep(0.4)
    raise RuntimeError(f"Timed out: {description}")


def use_wallet(case):
    key = str(uuid4())
    response = request(TRACKING + "/api/v1/tracking/wallets", "POST", {
        "walletAddress": WALLETS[case], "label": f"Demo {case}", "notificationsEnabled": True,
    }, {"Idempotency-Key": key}, expected=201)
    return response["id"]


def trigger(case, wallet_id, instruction=0, signature=None):
    # "1" through "9" are valid base58 characters.
    signature = signature or "".join(str(byte % 9 + 1) for byte in uuid4().bytes * 5)
    swap = {"trackedWalletId": wallet_id, "mint": MINTS[case],
            "signature": signature, "instructionIndex": instruction}
    result = request(TRACKING + "/internal/demo/swaps", "POST", swap, expected=202)
    assert request(TRACKING + "/internal/demo/swaps", "POST", swap, expected=202) == result
    return result


def saga(intent):
    return request(TRACKING + f"/internal/demo/sagas/{intent}")


def order(intent):
    return request(TRADING + f"/internal/demo/orders/{intent}")


def positions(wallet):
    return request(PORTFOLIO + f"/api/v1/positions?walletId={wallet}")["content"]


def watch_saga(intent, *fields):
    def check():
        state = saga(intent)
        return state if all(state[field] == expected for field, expected in fields) else None
    return wait(check, str(fields))


def publish_price(mint, price, age=0):
    now = datetime.now(timezone.utc)
    envelope = {
        "eventId": str(uuid4()), "eventType": "md.price.tick", "schemaVersion": 1,
        "occurredAt": now.isoformat(), "correlationId": str(uuid4()),
        "payload": {"mint": mint, "priceUsd": price, "observedAt": (now - timedelta(seconds=age)).isoformat()},
    }
    compose = ["docker", "compose"]
    env_file = DOCKER / ".env"
    if env_file.exists():
        compose += ["--env-file", str(env_file)]
    if os.getenv("DEMO_COMPOSE_PROJECT"):
        compose += ["-p", os.environ["DEMO_COMPOSE_PROJECT"]]
    compose += ["-f", str(DOCKER / "compose.market-data.yaml"), "exec", "-T", "kafka",
                "/opt/kafka/bin/kafka-console-producer.sh", "--bootstrap-server", "kafka:29092",
                "--topic", "md.price.tick", "--property", "parse.key=true"]
    subprocess.run(compose, input=f"{mint}\t{json.dumps(envelope)}\n",
                   text=True, check=True, timeout=20, cwd=DOCKER)


def main():
    wallets = {}
    try:
        for case in MINTS:
            wallets[case] = use_wallet(case)
        bought = trigger("success", wallets["success"])
        intent = bought["intentId"]
        account = bought["tradingWalletId"]
        opened = watch_saga(intent, ("status", "EXECUTED"), ("positionState", "OPEN"))
        assert opened["reservedSol"] == 0 and opened["spentSol"] == 0.1
        assert positions(account)[0]["id"] == opened["positionId"]
        publish_price(MINTS["success"], 0.20, age=20)
        assert saga(intent)["positionState"] == "OPEN"
        publish_price(MINTS["success"], 0.20)
        publish_price(MINTS["success"], 0.22)
        watch_saga(intent, ("positionState", "CLOSED"))
        closed = positions(account)
        assert len(closed) == 1 and closed[0]["status"] == "CLOSED"
        assert closed[0]["remainingQuantity"] == "0" and closed[0]["pnlUsd"] > 0
        print(f"BUY and take-profit SELL executed, position {opened['positionId']} closed", flush=True)

        failed = trigger("failed", wallets["failed"])
        status = watch_saga(failed["intentId"], ("status", "FAILED"))
        assert status["reservedSol"] == 0 and status["spentSol"] == 0
        assert order(failed["intentId"])["result"]["networkFeeLamports"] == 105000
        wait(lambda: not positions(failed["tradingWalletId"]), "no position after failure")
        print("Confirmed failure released the reserve and created no position", flush=True)

        delayed = trigger("pending", wallets["pending"])
        intent = delayed["intentId"]
        pending_order = wait(lambda: order(intent), "order stored")
        assert pending_order["status"] == "PENDING" and pending_order["result"] is None
        signature = pending_order["signature"]
        assert signature
        assert saga(intent)["reservedSol"] == 0.1
        # A different purchase cannot consume the same budget during an ambiguous RPC response.
        assert trigger("success", wallets["pending"], instruction=1)["intentId"] is None
        final = watch_saga(intent, ("status", "FAILED"))
        assert final["reservedSol"] == 0 and final["spentSol"] == 0
        confirmed = order(intent)
        assert confirmed["signature"] == signature and confirmed["statusChecks"] > 1
        wait(lambda: not positions(delayed["tradingWalletId"]), "no position after delayed failure")
        assert trigger("success", wallets["pending"], instruction=2)["intentId"] is not None
        print("RPC timeout kept the reserve until final failure. A new purchase could then reserve it.", flush=True)
    finally:
        for wallet in wallets.values():
            request(TRACKING + f"/api/v1/tracking/wallets/{wallet}", "DELETE", expected=204)


if __name__ == "__main__":
    main()
