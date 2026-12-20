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

    def invite(self, owner, phone=RIDER, name="Sam"):
        self.call(owner, "addRider", name=name, phone=phone)
        pending = self.call(owner, "state")["pendingRiders"]
        return next(item["id"] for item in pending if item["phone"] == phone)

    def setup_rider(self):
        self.owner = self.login(OWNER)
        self.call(self.owner, "subscribe", months=1)
        invitation_id = self.invite(self.owner)
        self.rider = self.login(RIDER)
        self.call(self.rider, "acceptInvitation", invitationId=invitation_id)
        state = self.call(self.owner, "state")
        self.assignment = {
            "pickup": "Central", "destination": "Airport", "riderId": state["riders"][0]["id"],
            "scheduledAt": START["start"], "requestId": "example-1", "notes": "At the taxi stand",
            "customerName": "  Anu  ",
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

    def test_invitation_needs_verified_consent_and_excludes_unrelated_fleets(self):
        owner = self.login(OWNER)
        self.call(owner, "subscribe", months=1)
        invitation = self.invite(owner)
        self.assertEqual(invitation, self.invite(owner))
        with self.assertRaises(RpcError):
            self.invite(owner, name="Alex")
        state = self.call(owner, "state")
        self.assertEqual([], state["riders"])
        self.assertEqual([{"id": invitation, "name": "Sam", "phone": RIDER}], state["pendingRiders"])
        with self.assertRaises(RpcError) as caught:
            self.call(owner, "assign", riderId=invitation, requestId="early")
        self.assertEqual(404, caught.exception.status)
        rider = self.login(RIDER)
        inbox = self.call(rider, "state")
        self.assertEqual("owner", inbox["role"])
        self.assertEqual([{"id": invitation, "ownerPhone": OWNER, "name": "Sam"}], inbox["invitations"])
        self.assertEqual([], inbox["trips"])
        other = self.login(OTHER)
        for action in ("cancelInvitation", "declineInvitation", "acceptInvitation"):
            with self.assertRaises(RpcError) as caught:
                self.call(other, action, invitationId=invitation)
            self.assertEqual(404, caught.exception.status)
        self.call(other, "subscribe", months=3)
        second = self.invite(other, name="Alex")
        self.fleet = Fleet(self.path, self.messages.__setitem__, lambda: self.now)
        self.assertEqual([invitation, second], [i["id"] for i in self.call(rider, "state")["invitations"]])
        self.call(rider, "acceptInvitation", invitationId=second)
        state = self.call(rider, "state")
        self.assertEqual(("rider", "Alex", 3), (state["role"], state["name"], state["months"]))
        for key in ("invitations", "pendingRiders", "riders"):
            self.assertEqual([], state[key])
        for token in (owner, other):
            self.assertEqual([], self.call(token, "state")["pendingRiders"])
        self.assertEqual([], self.call(owner, "state")["riders"])
        self.assertEqual(RIDER, self.call(other, "state")["riders"][0]["phone"])
        with self.assertRaises(RpcError):
            self.call(rider, "acceptInvitation", invitationId=invitation)

    def test_invitee_can_decline_and_inviter_can_cancel(self):
        owner = self.login(OWNER)
        rider = self.login(RIDER)
        self.call(owner, "subscribe", months=1)
        first = self.invite(owner)
        self.call(rider, "declineInvitation", invitationId=first)
        self.assertEqual([], self.call(owner, "state")["pendingRiders"])
        second = self.invite(owner)
        self.assertNotEqual(first, second)
        self.now += 28 * 86400
        with self.assertRaises(RpcError) as caught:
            self.call(rider, "acceptInvitation", invitationId=second)
        self.assertEqual(403, caught.exception.status)
        self.call(owner, "cancelInvitation", invitationId=second)
        for stale in (first, second):
            with self.assertRaises(RpcError) as caught:
                self.call(rider, "acceptInvitation", invitationId=stale)
            self.assertEqual(404, caught.exception.status)
        self.assertEqual([], self.call(rider, "state")["invitations"])
        self.assertEqual("owner", self.call(rider, "state")["role"])

    def test_subscription_clears_incoming_invitations_and_protects_expired_fleets(self):
        owner = self.login(OWNER)
        other = self.login(OTHER)
        self.call(owner, "subscribe", months=12)
        invitation = self.invite(owner, OTHER)
        self.call(other, "subscribe", months=1)
        self.assertEqual([], self.call(owner, "state")["pendingRiders"])
        self.assertEqual([], self.call(other, "state")["invitations"])
        for elapsed in (0, 28 * 86400):
            self.now += elapsed
            with self.assertRaises(RpcError):
                self.call(other, "acceptInvitation", invitationId=invitation)
            with self.assertRaises(RpcError) as caught:
                self.invite(owner, OTHER)
            self.assertEqual(409, caught.exception.status)
        self.assertEqual("owner", self.call(other, "state")["role"])

    def test_concurrent_acceptance_selects_one_fleet(self):
        owners = [self.login(OWNER), self.login(OTHER)]
        rider = self.login(RIDER)
        invitations = []
        for owner in owners:
            self.call(owner, "subscribe", months=1)
            invitations.append(self.invite(owner))

        def accept(invitation):
            try:
                self.call(rider, "acceptInvitation", invitationId=invitation)
                return 200
            except RpcError as error:
                return error.status

        with ThreadPoolExecutor(max_workers=2) as workers:
            results = list(workers.map(accept, invitations))
        self.assertEqual([200, 403], sorted(results))
        for owner, status in zip(owners, results):
            state = self.call(owner, "state")
            self.assertEqual([], state["pendingRiders"])
            self.assertEqual(1 if status == 200 else 0, len(state["riders"]))

    def test_sign_out_revokes_only_the_requesting_session(self):
        self.setup_rider()
        self.now += 60
        second_session = self.login(RIDER)
        self.assertEqual({}, self.call(self.rider, "signOut"))
        self.fleet = Fleet(self.path, self.messages.__setitem__, lambda: self.now)
        with self.assertRaises(RpcError) as caught:
            self.call(self.rider, "state")
        self.assertEqual(401, caught.exception.status)
        self.assertEqual("rider", self.call(second_session, "state")["role"])
        self.assertEqual("owner", self.call(self.owner, "state")["role"])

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
        for action in ("subscribe", "assign", "addRider", "setShare",
                       "acceptInvitation", "declineInvitation", "cancelInvitation"):
            with self.assertRaises(RpcError) as caught:
                self.call(self.rider, action)
            self.assertEqual(403, caught.exception.status)
        with self.assertRaises(RpcError):
            self.call(self.owner, "start", tripId=self.trip, **START)
        invitation = self.invite(self.owner, "+919100000004", "Alex")
        second = self.login("+919100000004")
        self.call(second, "acceptInvitation", invitationId=invitation)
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
        self.call(self.owner, "editTrip", tripId=self.trip, revision=2, requestId="pickup",
                  customerName="Anu Das", **START)
        self.call(self.rider, "complete", tripId=self.trip, **FINISH)
        with self.assertRaises(RpcError) as caught:
            self.call(self.owner, "editTrip", tripId=self.trip, revision=4, requestId="late", **FINISH)
        self.assertEqual(403, caught.exception.status)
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
        self.assertEqual("Anu", receipt["customerName"])
        self.assertEqual(["assign", "start", "complete"], [e["action"] for e in receipt["audit"]])

    def test_payment_is_final_and_repeated_taps_do_not_duplicate_history(self):
        self.setup_rider()
        with self.assertRaises(RpcError):
            self.call(self.owner, "markPaid", tripId=self.trip, revision=1)
        self.call(self.rider, "start", tripId=self.trip, **START)
        with self.assertRaises(RpcError):
            self.call(self.rider, "markPaid", tripId=self.trip, revision=2)
        self.call(self.rider, "complete", tripId=self.trip, paid=True, **FINISH)
        receipt = self.call(self.owner, "state")["trips"][0]
        self.assertFalse(receipt["paid"])
        other = self.login(OTHER)
        with self.assertRaises(RpcError):
            self.call(other, "markPaid", tripId=self.trip, revision=3)
        with self.assertRaises(RpcError):
            self.call(self.owner, "markPaid", tripId=self.trip, revision=2)
        self.call(self.rider, "markPaid", tripId=self.trip, revision=3, totalPaise=0)
        self.call(self.owner, "markPaid", tripId=self.trip, revision=3)
        self.fleet = Fleet(self.path, self.messages.__setitem__, lambda: self.now)
        for account in (self.rider, self.owner):
            with self.assertRaisesRegex(RpcError, "Paid trips cannot be edited"):
                self.call(account, "editTrip", tripId=self.trip, revision=4, requestId="edit-paid",
                          paid=False, **dict(FINISH, km="102"))
            with self.assertRaisesRegex(RpcError, "Paid trips cannot be deleted"):
                self.call(account, "deleteTrip", tripId=self.trip, revision=4, paid=False)
            locked = self.call(account, "state")["trips"][0]
            self.assertEqual(receipt["totalPaise"], locked["totalPaise"])
            self.assertTrue(locked["paid"])
            self.assertEqual(4, locked["revision"])
            event = locked["audit"][-1]
            self.assertEqual(("markPaid", "rider"), (event["action"], event["role"]))
            self.assertEqual({"paid": False}, event["before"])
            self.assertEqual({"paid": True}, event["after"])

    def test_deletion_is_audited_and_cannot_be_replayed_as_a_new_trip(self):
        self.setup_rider()
        with self.assertRaises(RpcError):
            self.call(self.rider, "deleteTrip", tripId=self.trip, revision=1)
        self.call(self.rider, "start", tripId=self.trip, **START)
        self.call(self.rider, "complete", tripId=self.trip, **FINISH)
        with self.assertRaises(RpcError):
            self.call(self.login(OTHER), "deleteTrip", tripId=self.trip, revision=3)
        with self.assertRaises(RpcError):
            self.call(self.owner, "deleteTrip", tripId=self.trip, revision=2)
        with patch("fleet.audit_trip", side_effect=RuntimeError("storage failure")):
            with self.assertRaises(RuntimeError):
                self.call(self.owner, "deleteTrip", tripId=self.trip, revision=3)
        self.call(self.rider, "deleteTrip", tripId=self.trip, revision=3)
        self.fleet = Fleet(self.path, self.messages.__setitem__, lambda: self.now)
        self.call(self.owner, "assign", **self.assignment)
        for account in (self.rider, self.owner):
            self.assertEqual([], self.call(account, "state")["trips"])
            for action in ("editTrip", "markPaid", "deleteTrip", "start", "complete"):
                with self.assertRaises(RpcError):
                    self.call(account, action, tripId=self.trip, revision=4, **FINISH)
        with closing(self.fleet.connect()) as db:
            events = db.execute("SELECT event FROM trip_audit WHERE trip=? ORDER BY id", (self.trip,)).fetchall()
            self.assertEqual(4, len(events))
            event = json.loads(events[-1]["event"])
            self.assertEqual(("deleteTrip", "rider", {"status": "deleted"}),
                             (event["action"], event["role"], event["after"]))

    def test_deleting_open_trips_frees_active_slot(self):
        self.setup_rider()
        self.call(self.owner, "deleteTrip", tripId=self.trip, revision=1)
        for request in ("next", "last"):
            self.call(self.owner, "assign", **dict(self.assignment, requestId=request))
            trip, = self.call(self.rider, "state")["trips"]
            self.call(self.rider, "start", tripId=trip["id"], **START)
            self.call(self.owner, "deleteTrip", tripId=trip["id"], revision=2)
        self.assertEqual([], self.call(self.owner, "state")["trips"])

    def test_payment_and_deletion_cannot_both_succeed(self):
        self.setup_rider()
        self.call(self.rider, "start", tripId=self.trip, **START)
        self.call(self.rider, "complete", tripId=self.trip, **FINISH)

        def save(action):
            try:
                self.call(self.owner if action == "deleteTrip" else self.rider, action, tripId=self.trip, revision=3)
                return action
            except RpcError:
                return None

        with ThreadPoolExecutor(max_workers=2) as workers:
            results = list(workers.map(save, ("deleteTrip", "markPaid")))
        self.assertEqual(1, results.count(None))
        trips = self.call(self.rider, "state")["trips"]
        if "markPaid" in results:
            self.assertTrue(trips[0]["paid"])
        else:
            self.assertEqual([], trips)

    def test_payment_and_edit_cannot_both_commit_on_the_same_revision(self):
        self.setup_rider()
        self.call(self.rider, "start", tripId=self.trip, **START)
        self.call(self.rider, "complete", tripId=self.trip, **FINISH)

        def save(payment):
            try:
                if payment:
                    self.call(self.owner, "markPaid", tripId=self.trip, revision=3)
                else:
                    self.call(self.rider, "editTrip", tripId=self.trip, revision=3, requestId="correct",
                              **dict(FINISH, km="100"))
                return 200
            except RpcError as exc:
                return exc.status

        with ThreadPoolExecutor(max_workers=2) as workers:
            self.assertEqual([200, 409], sorted(workers.map(save, (True, False))))
        saved = self.call(self.owner, "state")["trips"][0]
        self.assertEqual(4, saved["revision"])
        self.assertEqual("80" if saved["paid"] else "100", saved["km"])

    def test_edited_trip_preserves_actor_names_history_and_original_share(self):
        self.setup_rider()
        change = dict(self.assignment, tripId=self.trip, revision=1, requestId="route",
                      riderId="different", pickup="Gate A", customerName="Anu Das")
        with self.assertRaises(RpcError) as caught:
            self.call(self.rider, "editTrip", **change)
        self.assertEqual(403, caught.exception.status)
        self.call(self.owner, "editTrip", **change)
        with self.assertRaises(RpcError) as caught:
            self.call(self.rider, "start", tripId=self.trip, revision=1, **START)
        self.assertEqual(409, caught.exception.status)
        self.call(self.rider, "start", tripId=self.trip, revision=2, **START)
        self.call(self.owner, "editTrip", tripId=self.trip, requestId="pickup", revision=3,
                  **dict(START, startKm="5001"))
        with self.assertRaises(RpcError) as caught:
            self.call(self.rider, "complete", tripId=self.trip, revision=3, **FINISH)
        self.assertEqual(409, caught.exception.status)
        self.call(self.rider, "complete", tripId=self.trip, revision=4, **FINISH)
        self.call(self.owner, "setShare", shareBps=5000)
        self.now += 120
        edit = dict(FINISH, tripId=self.trip, requestId="edit", revision=5, km="90", customerName="Anu D.",
                    actor="False actor", role="owner", audit=[], totalPaise=1, shareBps=5000)
        self.call(self.rider, "editTrip", **edit)
        self.fleet = Fleet(self.path, self.messages.__setitem__, lambda: self.now)
        self.call(self.rider, "editTrip", **edit)
        with self.assertRaises(RpcError) as caught:
            self.call(self.rider, "editTrip", **dict(edit, km="100"))
        self.assertEqual(409, caught.exception.status)
        self.call(self.owner, "editTrip", **dict(edit, requestId="no-op", revision=6))
        trip = self.call(self.owner, "state")["trips"][0]
        self.assertEqual(trip, self.call(self.rider, "state")["trips"][0])
        self.assertEqual(self.assignment["riderId"], trip["riderId"])
        self.assertEqual("Anu D.", trip["customerName"])
        self.assertEqual((225000, 22500, 202500), tuple(trip[k] for k in ("totalPaise", "ownerPaise", "riderPaise")))
        self.assertEqual(6, trip["revision"])
        self.assertEqual(6, len(trip["audit"]))
        assignment, route, pickup, correction, completion, edit_event = trip["audit"]
        self.assertEqual({}, assignment["before"])
        self.assertEqual("Anu", assignment["after"]["customerName"])
        self.assertEqual({"customerName": "Anu Das", "pickup": "Gate A"}, route["after"])
        self.assertEqual("assigned", pickup["before"]["status"])
        self.assertEqual("owner", correction["role"])
        self.assertEqual("5001", completion["before"]["startKm"])
        self.assertEqual("5000", completion["after"]["startKm"])
        self.assertEqual("editTrip", edit_event["action"])
        self.assertEqual(("rider", "Sam"), (edit_event["role"], edit_event["actor"]))
        self.assertEqual(self.now, datetime.fromisoformat(edit_event["at"]).timestamp())
        self.assertEqual(209000, edit_event["before"]["totalPaise"])
        self.assertEqual(225000, edit_event["after"]["totalPaise"])
        self.assertNotIn("charges", edit_event["after"])

    def test_edit_and_audit_access_is_limited_to_owner_and_assigned_rider(self):
        self.setup_rider()
        self.call(self.rider, "start", tripId=self.trip, **START)
        other_owner = self.login(OTHER)
        self.call(other_owner, "subscribe", months=3)
        invitation = self.invite(self.owner, "+919100000004", "Alex")
        second = self.login("+919100000004")
        self.call(second, "acceptInvitation", invitationId=invitation)
        for account in (other_owner, second):
            self.assertEqual([], self.call(account, "state")["trips"])
            with self.assertRaises(RpcError) as caught:
                self.call(account, "editTrip", tripId=self.trip, requestId="edit", revision=2, **START)
            self.assertEqual(404, caught.exception.status)

    def test_invalid_edits_and_failed_audit_leave_trip_unchanged(self):
        self.setup_rider()
        self.call(self.rider, "start", tripId=self.trip, **START)
        self.call(self.rider, "complete", tripId=self.trip, **FINISH)
        original = self.call(self.owner, "state")["trips"][0]
        edit = dict(FINISH, tripId=self.trip, revision=3, requestId="update", customerName="")
        for invalid in ({"endKm": "20"}, {"customerName": "a" * 161}, {"revision": True},
                        {"customerName": None}, {"requestId": ""}):
            with self.assertRaises(RpcError):
                self.call(self.owner, "editTrip", **dict(edit, **invalid))
        with patch("fleet.audit_trip", side_effect=RuntimeError("storage failure")):
            with self.assertRaises(RuntimeError):
                self.call(self.owner, "editTrip", **edit)
        self.assertEqual(original, self.call(self.rider, "state")["trips"][0])
        self.call(self.owner, "editTrip", **edit)
        self.assertEqual("", self.call(self.rider, "state")["trips"][0]["customerName"])

    def test_old_trips_start_with_empty_history_and_retain_receipt(self):
        self.setup_rider()
        self.call(self.rider, "start", tripId=self.trip, **START)
        self.call(self.rider, "complete", tripId=self.trip, **FINISH)
        with closing(self.fleet.connect()) as db, db:
            db.execute("DROP TABLE trip_audit")
            details = json.loads(db.execute("SELECT details FROM trips").fetchone()[0])
            del details["customerName"]
            db.execute("UPDATE trips SET details=?", (json.dumps(details),))
        self.fleet = Fleet(self.path, self.messages.__setitem__, lambda: self.now)
        old = self.call(self.rider, "state")["trips"][0]
        self.assertEqual(("", 0, []), (old["customerName"], old["revision"], old["audit"]))
        self.call(self.owner, "editTrip", tripId=self.trip, requestId="name", revision=0,
                  customerName="Anu", **FINISH)
        new = self.call(self.rider, "state")["trips"][0]
        self.assertEqual(old["totalPaise"], new["totalPaise"])
        self.assertEqual({"customerName": ""}, new["audit"][0]["before"])

    def test_concurrent_edits_apply_one_revision(self):
        self.setup_rider()
        self.call(self.rider, "start", tripId=self.trip, **START)

        def edit(pair):
            account, name = pair
            try:
                self.call(account, "editTrip", tripId=self.trip, revision=2, requestId=name,
                          customerName=name, **START)
                return 200
            except RpcError as error:
                return error.status

        with ThreadPoolExecutor(max_workers=2) as workers:
            results = list(workers.map(edit, [(self.owner, "Priya"), (self.rider, "Aman")]))
        self.assertEqual([200, 409], sorted(results))
        saved = self.call(self.owner, "state")["trips"][0]
        self.assertEqual(3, saved["revision"])
        self.assertEqual(saved["customerName"], saved["audit"][-1]["after"]["customerName"])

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
                self.assertEqual((200, {}), post({"action": "signOut"}, result["token"]))
                self.assertEqual(401, post({"action": "state"}, result["token"])[0])
            finally:
                server.shutdown()
                thread.join()
