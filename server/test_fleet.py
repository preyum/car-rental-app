import http.client
import json
import os
import tempfile
import threading
import unittest
from contextlib import closing
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timezone
from pathlib import Path
from unittest.mock import patch

from fleet import Fleet, RpcError, completed_trip
from service import Handler, ThreadingHTTPServer, deliver_sms


OWNER = "+919100000001"
RIDER = "+919100000002"
OTHER = "+919100000003"
START = {"start": "2026-12-17T09:15:00+05:30", "startKm": "5000"}
FINISH = {
    **START, "end": "2026-12-17T16:30:00+05:30", "endKm": "5082", "minutes": 435,
    "km": "80", "night": True, "charges": [{"label": "Toll", "paise": 8000}, {"label": "", "paise": 5000}],
}


class FleetTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.path = str(Path(temp.name) / "fleet.db")
        self.messages = {}
        self.now = datetime(2026, 1, 31, 13, tzinfo=timezone.utc).timestamp()
        self.fleet = Fleet(self.path, self.messages.__setitem__, lambda: self.now)

    def call(self, token, action, **args):
        return self.fleet.call({"action": action, **args}, token)

    def login(self, number):
        self.assertEqual({}, self.call("", "requestOtp", phone=number))
        return self.call("", "verifyOtp", phone=number, code=self.messages[number])["token"]

    def setup_rider(self):
        self.owner = self.login(OWNER)
        self.call(self.owner, "subscribe", months=1)
        self.call(self.owner, "addRider", name="Sam", phone=RIDER)
        self.rider = self.login(RIDER)
        state = self.call(self.owner, "state")
        self.assignment = {
            "pickup": "Central", "destination": "Airport", "riderId": state["riders"][0]["id"],
            "scheduledAt": START["start"], "requestId": "example-1", "notes": "At the taxi stand",
        }
        self.call(self.owner, "assign", **self.assignment)
        self.trip = self.call(self.rider, "state")["trips"][0]["id"]

    def test_verify_is_one_time_and_limits_failures(self):
        token = self.login(OWNER)
        self.assertEqual("owner", self.call(token, "state")["role"])
        with self.assertRaises(RpcError):
            self.call("", "verifyOtp", phone=OWNER, code=self.messages[OWNER])
        with self.assertRaises(RpcError):
            self.call("", "requestOtp", phone=OWNER)
        self.call("", "requestOtp", phone=RIDER)
        for _ in range(5):
            with self.assertRaises(RpcError):
                self.call("", "verifyOtp", phone=RIDER, code="x")
        with self.assertRaises(RpcError):
            self.call("", "verifyOtp", phone=RIDER, code=self.messages[RIDER])
        self.call("", "requestOtp", phone=OTHER)
        self.now += 300
        with self.assertRaises(RpcError):
            self.call("", "verifyOtp", phone=OTHER, code=self.messages[OTHER])
        self.now += 86400 * 31
        with self.assertRaises(RpcError):
            self.call(token, "state")

    def test_no_fleet_access_without_plan(self):
        owner = self.login(OWNER)
        self.assertFalse(self.call(owner, "state")["active"])
        with self.assertRaises(RpcError):
            self.call(owner, "addRider", name="Sam", phone=RIDER)
        for invalid in (0, 2, 6, True, 1.0):
            with self.assertRaises(RpcError):
                self.call(owner, "subscribe", months=invalid)
        for months, end in [(1, "2026-02-28"), (3, "2026-05-28"), (12, "2027-05-28")]:
            self.call(owner, "subscribe", months=months)
            state = self.call(owner, "state")
            self.assertTrue(state["expiresAt"].startswith(end))
            self.assertEqual(months, state["months"])

    def test_subscription_retry_preserves_one_term_per_fleet(self):
        owner = self.login(OWNER)
        other = self.login(OTHER)
        self.call(owner, "subscribe", months=3, requestId="renewal-1")
        first = self.call(owner, "state")["expiresAt"]
        self.fleet = Fleet(self.path, self.messages.__setitem__, lambda: self.now)
        self.call(owner, "subscribe", months=3, requestId="renewal-1")
        self.assertEqual(first, self.call(owner, "state")["expiresAt"])
        with self.assertRaises(RpcError) as caught:
            self.call(owner, "subscribe", months=12, requestId="renewal-1")
        self.assertEqual(409, caught.exception.status)
        self.call(other, "subscribe", months=3, requestId="renewal-1")
        self.assertEqual(first, self.call(other, "state")["expiresAt"])
        self.call(owner, "subscribe", months=3, requestId="renewal-2")
        self.assertGreater(self.call(owner, "state")["expiresAt"], first)

    def test_authorization_and_isolation(self):
        self.setup_rider()
        other = self.login(OTHER)
        self.call(other, "subscribe", months=3)
        with self.assertRaises(RpcError):
            self.call(other, "assign", **self.assignment)
        with self.assertRaises(RpcError):
            self.call(other, "addRider", name="Stolen account", phone=RIDER)
        self.assertEqual([], self.call(other, "state")["trips"])
        for action in ("subscribe", "assign", "addRider", "setShare"):
            with self.assertRaises(RpcError) as caught:
                self.call(self.rider, action)
            self.assertEqual(403, caught.exception.status)
        with self.assertRaises(RpcError):
            self.call(self.owner, "start", tripId=self.trip, **START)
        self.call(self.owner, "addRider", name="Alex", phone="+919100000004")
        second = self.login("+919100000004")
        self.assertEqual([], self.call(second, "state")["trips"])
        self.assertEqual([], self.call(second, "state")["riders"])
        with self.assertRaises(RpcError):
            self.call(second, "start", tripId=self.trip, **START)
        with self.assertRaises(RpcError):
            self.call(self.rider, "complete", tripId=self.trip, **FINISH)

    def test_active_trip_can_complete_after_expiry(self):
        self.setup_rider()
        self.call(self.rider, "start", tripId=self.trip, **START)
        self.now += 28 * 86400
        self.assertFalse(self.call(self.rider, "state")["active"])
        self.call(self.rider, "complete", tripId=self.trip, **FINISH)
        with self.assertRaises(RpcError):
            self.call(self.owner, "assign", **dict(self.assignment, requestId="new"))
        self.assertEqual("completed", self.call(self.owner, "state")["trips"][0]["status"])

    def test_concurrent_starts_allow_one_ride(self):
        self.setup_rider()
        self.call(self.owner, "assign", **dict(self.assignment, requestId="second"))
        trips = self.call(self.rider, "state")["trips"]

        def start(trip):
            try:
                self.call(self.rider, "start", tripId=trip["id"], **START)
                return 200
            except RpcError as error:
                return error.status

        with ThreadPoolExecutor(max_workers=2) as workers:
            self.assertEqual([200, 409], sorted(workers.map(start, trips)))

    def test_identical_receipts_and_snapshot_share_across_retries_and_restart(self):
        self.setup_rider()
        self.call(self.owner, "setShare", shareBps=2050)
        self.call(self.owner, "assign", **self.assignment)
        self.assertEqual(1, len(self.call(self.owner, "state")["trips"]))
        for _ in range(2):
            self.call(self.rider, "start", tripId=self.trip, **START)
        with self.assertRaises(RpcError):
            self.call(self.rider, "complete", tripId=self.trip, **dict(FINISH, endKm="4900"))
        self.call(self.rider, "complete", tripId=self.trip, **dict(FINISH, totalPaise=1))
        self.call(self.rider, "complete", tripId=self.trip, **dict(FINISH, km="2000"))
        self.fleet = Fleet(self.path, self.messages.__setitem__, lambda: self.now)
        receipt = self.call(self.owner, "state")["trips"][0]
        self.assertEqual(receipt, self.call(self.rider, "state")["trips"][0])
        self.assertEqual((209000, 20900, 188100), tuple(receipt[k] for k in ("totalPaise", "ownerPaise", "riderPaise")))
        self.assertEqual("Extra charge", receipt["charges"][1]["label"])
        self.assertEqual("5082", receipt["endKm"])
        self.assertEqual("80", receipt["km"])

    def test_fare_and_rounding(self):
        for minutes, km, night, expected in [
            (420, "70", False, 160000), (421, "70", False, 176000),
            (540, "75", False, 192000), (360, "90", True, 212000),
            (435, "75", False, 176000), (480, "80", False, 176000),
            (60, "70.1003125", False, 160161),
        ]:
            totals = completed_trip(dict(FINISH, minutes=minutes, km=km, night=night, charges=[]), 5000)
            self.assertEqual(expected, totals["totalPaise"])
            self.assertEqual((expected + 1) // 2, totals["ownerPaise"])
            self.assertEqual(expected, totals["ownerPaise"] + totals["riderPaise"])

    def test_assignment_alert_is_optional_and_idempotent(self):
        calls = []

        def failing_gateway(phone):
            calls.append(phone)
            raise OSError("gateway down")

        self.fleet.notify = failing_gateway
        with self.assertLogs(level="WARNING"):
            self.setup_rider()
        self.call(self.owner, "assign", **self.assignment)
        self.assertEqual([RIDER], calls)
        self.assertEqual(1, len(self.call(self.rider, "state")["trips"]))

    def test_http_and_missing_sms_configuration(self):
        with patch.dict(os.environ, {}, clear=True):
            with self.assertRaises(RpcError) as caught:
                deliver_sms(OWNER, "123456")
            self.assertEqual(503, caught.exception.status)
        with ThreadingHTTPServer(("127.0.0.1", 0), Handler) as server:
            server.fleet = self.fleet
            thread = threading.Thread(target=server.serve_forever, daemon=True)
            thread.start()
            try:
                def post(data, token=""):
                    with closing(http.client.HTTPConnection(*server.server_address, timeout=5)) as client:
                        client.request("POST", "/rpc", json.dumps(data), {
                            "Content-Type": "application/json", "Authorization": "Bearer " + token,
                        })
                        result = client.getresponse()
                        return result.status, json.loads(result.read())

                self.assertEqual(401, post({"action": "state"})[0])
                self.assertEqual((200, {}), post({"action": "requestOtp", "phone": OWNER}))
                status, result = post({"action": "verifyOtp", "phone": OWNER, "code": self.messages[OWNER]})
                self.assertEqual(200, status)
                self.assertEqual("owner", post({"action": "state"}, result["token"])[1]["role"])
            finally:
                server.shutdown()
                thread.join()
