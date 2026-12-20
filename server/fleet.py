"""Fleet RPC domain, persistence and accounting. All monetary amounts are paise."""
import calendar
import hashlib
import hmac
import json
import logging
import re
import secrets
import sqlite3
import time
from contextlib import closing
from datetime import datetime, timezone
from decimal import Decimal, ROUND_HALF_UP, localcontext


class RpcError(Exception):
    def __init__(self, message, status=400):
        super().__init__(message)
        self.status = status


def string(data, key, limit=160, optional=False):
    value = data.get(key, "" if optional else None)
    if not isinstance(value, str) or len(value) > limit or (not optional and not value.strip()):
        raise RpcError(f"Invalid {key}.")
    return value.strip()


def integer(data, key, maximum):
    value = data.get(key)
    if type(value) is not int or not 0 <= value <= maximum:
        raise RpcError(f"Invalid {key}.")
    return value


def phone_number(data):
    phone = string(data, "phone")
    if not re.fullmatch(r"\+[1-9][0-9]{6,14}", phone):
        raise RpcError("Enter a number with its country code, starting with +.")
    return phone


def timestamp(data, key):
    raw = string(data, key)
    try:
        value = datetime.fromisoformat(raw.replace("Z", "+00:00"))
    except ValueError as exc:
        raise RpcError(f"Invalid {key} date and time.") from exc
    if value.tzinfo is None:
        raise RpcError(f"Include a time zone offset for {key}.")
    return value


def distance(data, key):
    raw = string(data, key, 48)
    if not re.fullmatch(r"(?:[0-9]+(?:\.[0-9]*)?|\.[0-9]+)", raw):
        raise RpcError(f"Invalid {key} distance.")
    return Decimal(raw)


def assignment_fields(data):
    return {
        "pickup": string(data, "pickup", 512),
        "destination": string(data, "destination", 512),
        "scheduledAt": timestamp(data, "scheduledAt").isoformat(),
        "notes": string(data, "notes", 4096, optional=True),
    }


def pickup_fields(data):
    return {
        "start": timestamp(data, "start").isoformat(),
        "startKm": format(distance(data, "startKm"), "f"),
    }


def completed_trip(data, share_bps):
    start, end = timestamp(data, "start"), timestamp(data, "end")
    start_km, end_km = distance(data, "startKm"), distance(data, "endKm")
    if end < start:
        raise RpcError("Drop-off must be at or after pickup.")
    if end_km < start_km:
        raise RpcError("The ending odometer must be at least the starting reading.")
    minutes = integer(data, "minutes", 2 ** 63 - 1)
    km = distance(data, "km")
    night = data.get("night")
    if type(night) is not bool or not isinstance(data.get("charges"), list):
        raise RpcError("Check the night charge and additional charges.")
    charges = []
    for line in data["charges"]:
        if not isinstance(line, dict):
            raise RpcError("Invalid additional charge.")
        charges.append({
            "label": string(line, "label", 1024, optional=True) or "Extra charge",
            "paise": integer(line, "paise", 2 ** 63 - 1),
        })

    with localcontext() as context:
        context.prec = 64
        distance_extra = int((max(Decimal(0), km - 70) * 1600).to_integral_value(rounding=ROUND_HALF_UP))
    time_extra = ((max(0, minutes - 420) + 59) // 60) * 16000
    total = 160000 + max(time_extra, distance_extra) + (20000 if night else 0)
    total += sum(line["paise"] for line in charges)
    if total > 2 ** 63 - 1:
        raise RpcError("Fare exceeds the supported range.")
    owner = (total * share_bps + 5000) // 10000
    return {
        "start": start.isoformat(), "end": end.isoformat(),
        "startKm": format(start_km, "f"), "endKm": format(end_km, "f"),
        "minutes": minutes, "km": format(km, "f"), "night": night,
        "charges": charges, "totalPaise": total, "ownerPaise": owner, "riderPaise": total - owner,
    }


def renew_until(current, months):
    start = datetime.fromtimestamp(current, timezone.utc)
    year, index = divmod(start.year * 12 + start.month - 1 + months, 12)
    last = calendar.monthrange(year, index + 1)[1]
    return int(start.replace(year=year, month=index + 1, day=min(last, start.day)).timestamp())


def audit_trip(db, trip_id, user, action, now, before, after, request_id=None, request_hash=None):
    changed = [key for key in after if key not in before or before[key] != after[key]]
    if not changed:
        return
    entry = {
        "action": action, "actor": user["name"], "role": "owner" if user["id"] == user["fleet"] else "rider",
        "at": datetime.fromtimestamp(now, timezone.utc).isoformat(),
        "before": {key: before[key] for key in changed if key in before},
        "after": {key: after[key] for key in changed},
    }
    db.execute("INSERT INTO trip_audit(trip,account,request_id,request_hash,event) VALUES (?,?,?,?,?)",
               (trip_id, user["id"], request_id, request_hash, json.dumps(entry)))


SCHEMA = """
PRAGMA journal_mode=WAL;
CREATE TABLE IF NOT EXISTS challenges (
    phone TEXT PRIMARY KEY, digest TEXT, sent INTEGER, attempts INTEGER
);
CREATE TABLE IF NOT EXISTS plans (
    id TEXT PRIMARY KEY, months INTEGER DEFAULT 0, expires INTEGER DEFAULT 0, share INTEGER DEFAULT 1000
);
CREATE TABLE IF NOT EXISTS renewals (
    fleet TEXT REFERENCES plans(id), request_id TEXT, months INTEGER, PRIMARY KEY(fleet, request_id)
);
CREATE TABLE IF NOT EXISTS accounts (
    id TEXT PRIMARY KEY, fleet TEXT REFERENCES plans(id), phone TEXT UNIQUE, name TEXT
);
CREATE TABLE IF NOT EXISTS invitations (
    id TEXT PRIMARY KEY, fleet TEXT NOT NULL REFERENCES plans(id), phone TEXT NOT NULL,
    name TEXT NOT NULL, UNIQUE(fleet, phone)
);
CREATE TABLE IF NOT EXISTS sessions (
    digest TEXT PRIMARY KEY, account TEXT REFERENCES accounts(id), expires INTEGER
);
CREATE TABLE IF NOT EXISTS trips (
    id TEXT PRIMARY KEY, fleet TEXT REFERENCES plans(id), rider TEXT REFERENCES accounts(id),
    request_id TEXT, status TEXT, details TEXT, UNIQUE(fleet, request_id)
);
CREATE TABLE IF NOT EXISTS trip_audit (
    id INTEGER PRIMARY KEY, trip TEXT NOT NULL REFERENCES trips(id),
    account TEXT NOT NULL REFERENCES accounts(id), request_id TEXT, request_hash TEXT,
    event TEXT NOT NULL, UNIQUE(trip, account, request_id)
);
CREATE UNIQUE INDEX IF NOT EXISTS one_active ON trips(rider) WHERE status='active';
CREATE INDEX IF NOT EXISTS fleet_trips ON trips(fleet);
CREATE INDEX IF NOT EXISTS rider_trips ON trips(rider);
CREATE INDEX IF NOT EXISTS fleet_accounts ON accounts(fleet);
CREATE INDEX IF NOT EXISTS incoming_invitations ON invitations(phone);
"""


class Fleet:
    def __init__(self, path, deliver, clock=time.time, notify=None):
        self.path = path
        self.deliver = deliver
        self.notify = notify
        self.clock = clock
        # Short-lived challenge hashes expire across process restarts.
        self.otp_key = secrets.token_bytes(32)
        with closing(self.connect()) as db:
            db.executescript(SCHEMA)

    def connect(self):
        db = sqlite3.connect(self.path, timeout=10)
        db.row_factory = sqlite3.Row
        db.execute("PRAGMA foreign_keys=ON")
        return db

    def otp_digest(self, phone, code):
        return hmac.new(self.otp_key, (phone + ":" + code).encode(), hashlib.sha256).hexdigest()

    def request_otp(self, db, data, now):
        phone = phone_number(data)
        row = db.execute("SELECT sent FROM challenges WHERE phone=?", (phone,)).fetchone()
        if row and now - row["sent"] < 60:
            raise RpcError("Wait a minute before requesting another code.", 429)
        code = f"{secrets.randbelow(1000000):06d}"
        digest = self.otp_digest(phone, code)
        db.execute("DELETE FROM challenges WHERE sent<=?", (now - 300,))
        db.execute("INSERT OR REPLACE INTO challenges VALUES (?, ?, ?, 0)", (phone, digest, now))
        db.commit()  # Release the writer while waiting on the SMS gateway.
        try:
            self.deliver(phone, code)
        except Exception:
            db.execute("DELETE FROM challenges WHERE phone=? AND digest=?", (phone, digest))
            db.commit()
            raise
        return {}

    def verify_otp(self, db, data, now):
        phone = phone_number(data)
        code = string(data, "code", 6)
        row = db.execute("SELECT * FROM challenges WHERE phone=?", (phone,)).fetchone()
        if not row or now - row["sent"] >= 300 or row["attempts"] >= 5 or not row["digest"]:
            raise RpcError("Request a fresh sign-in code.", 401)
        if not hmac.compare_digest(row["digest"], self.otp_digest(phone, code)):
            db.execute("UPDATE challenges SET attempts=attempts+1 WHERE phone=?", (phone,))
            db.commit()  # Failed attempts must survive rejection of this request.
            raise RpcError("Incorrect sign-in code.", 401)
        db.execute("UPDATE challenges SET digest=NULL WHERE phone=?", (phone,))
        account = db.execute("SELECT id FROM accounts WHERE phone=?", (phone,)).fetchone()
        if account:
            account_id = account["id"]
        else:
            account_id = secrets.token_hex(16)
            db.execute("INSERT INTO plans(id) VALUES (?)", (account_id,))
            db.execute("INSERT INTO accounts VALUES (?,?,?,?)", (account_id, account_id, phone, "Fleet owner"))
        token = secrets.token_urlsafe(32)
        db.execute("DELETE FROM sessions WHERE expires<=?", (now,))
        db.execute("INSERT INTO sessions VALUES (?,?,?)",
                   (hashlib.sha256(token.encode()).hexdigest(), account_id, now + 30 * 86400))
        return {"token": token}

    def call(self, data, token=""):
        action = string(data, "action")
        now = int(self.clock())
        with closing(self.connect()) as db, db:
            db.execute("BEGIN" if action == "state" else "BEGIN IMMEDIATE")
            if action == "requestOtp":
                return self.request_otp(db, data, now)
            if action == "verifyOtp":
                return self.verify_otp(db, data, now)
            digest = hashlib.sha256(token.encode()).hexdigest()
            user = db.execute("""
                SELECT a.*, p.months, p.expires, p.share FROM sessions s
                JOIN accounts a ON s.account=a.id JOIN plans p ON a.fleet=p.id
                WHERE s.digest=? AND s.expires>?
            """, (digest, now)).fetchone()
            if not user:
                raise RpcError("Please sign in again.", 401)
            if action == "signOut":
                db.execute("DELETE FROM sessions WHERE digest=?", (digest,))
                return {}
            active = user["expires"] > now
            if action == "state":
                return self.state(db, user, active)
            if action in ("start", "complete", "editTrip", "markPaid", "deleteTrip"):
                return self.ride(db, user, action, data, active, now)
            if user["id"] != user["fleet"]:
                raise RpcError("Only an owner can manage this fleet.", 403)
            if action == "subscribe":
                months = integer(data, "months", 12)
                if months not in (1, 3, 12):
                    raise RpcError("Choose a monthly, quarterly, or yearly plan.")
                if "requestId" in data:
                    request_id = string(data, "requestId")
                    previous = db.execute(
                        "SELECT months FROM renewals WHERE fleet=? AND request_id=?",
                        (user["fleet"], request_id),
                    ).fetchone()
                    if previous:
                        if previous["months"] != months:
                            raise RpcError("This request ID was used for a different plan.", 409)
                        return {}
                    db.execute("INSERT INTO renewals VALUES (?,?,?)", (user["fleet"], request_id, months))
                until = renew_until(max(user["expires"], now), months)
                db.execute("UPDATE plans SET months=?,expires=? WHERE id=?", (months, until, user["fleet"]))
                db.execute("DELETE FROM invitations WHERE phone=?", (user["phone"],))
            elif action == "setShare":
                bps = integer(data, "shareBps", 10000)
                db.execute("UPDATE plans SET share=? WHERE id=?", (bps, user["fleet"]))
            elif action == "addRider":
                require_plan(active)
                self.invite(db, user["fleet"], data)
            elif action in ("acceptInvitation", "declineInvitation", "cancelInvitation"):
                self.resolve_invitation(db, user, action, string(data, "invitationId"), now)
            elif action == "assign":
                phone = self.assign(db, user, data, active, now)
                if phone and self.notify:
                    # A failed optional alert must never roll back an assignment.
                    db.commit()
                    try:
                        self.notify(phone)
                    except Exception:
                        logging.warning("Assignment saved. Could not deliver the SMS alert.")
            else:
                raise RpcError("Unknown action.")
            return {}

    @staticmethod
    def invite(db, fleet, data):
        name, phone = string(data, "name"), phone_number(data)
        unavailable = db.execute("""
            SELECT 1 FROM accounts a JOIN plans p ON a.fleet=p.id
            WHERE a.phone=? AND (a.id<>a.fleet OR p.months<>0)
        """, (phone,)).fetchone()
        if unavailable:
            raise RpcError("That number already belongs to a fleet.", 409)
        pending = db.execute("SELECT name FROM invitations WHERE fleet=? AND phone=?", (fleet, phone)).fetchone()
        if pending:
            if pending["name"] != name:
                raise RpcError("Cancel the pending invitation before changing the name.", 409)
            return
        db.execute("INSERT INTO invitations VALUES (?,?,?,?)", (secrets.token_hex(16), fleet, phone, name))

    @staticmethod
    def resolve_invitation(db, user, action, invitation_id, now):
        if action == "cancelInvitation":
            deleted = db.execute("DELETE FROM invitations WHERE id=? AND fleet=?", (invitation_id, user["fleet"]))
            if not deleted.rowcount:
                raise RpcError("No such pending invitation.", 404)
            return
        invitation = db.execute("""
            SELECT i.fleet, i.name, p.expires FROM invitations i JOIN plans p ON i.fleet=p.id
            WHERE i.id=? AND i.phone=?
        """, (invitation_id, user["phone"])).fetchone()
        if not invitation:
            raise RpcError("No such pending invitation.", 404)
        if action == "declineInvitation":
            db.execute("DELETE FROM invitations WHERE id=?", (invitation_id,))
            return
        if user["months"] != 0:
            raise RpcError("A fleet with a subscription history cannot become a rider.", 409)
        if invitation["expires"] <= now:
            raise RpcError("Ask the inviting owner to renew their plan before joining.", 403)
        # The account ID and its sessions survive the switch. The unused owner plan has no fleet data.
        db.execute("UPDATE accounts SET fleet=?,name=? WHERE id=?",
                   (invitation["fleet"], invitation["name"], user["id"]))
        db.execute("DELETE FROM invitations WHERE phone=?", (user["phone"],))
        db.execute("DELETE FROM plans WHERE id=?", (user["fleet"],))

    @staticmethod
    def assign(db, user, data, active, now):
        request_id = string(data, "requestId")
        fleet = user["fleet"]
        if db.execute("SELECT 1 FROM trips WHERE fleet=? AND request_id=?", (fleet, request_id)).fetchone():
            return
        require_plan(active)
        rider_id = string(data, "riderId")
        rider = db.execute("SELECT name, phone FROM accounts WHERE id=? AND fleet=? AND id<>fleet",
                           (rider_id, fleet)).fetchone()
        if not rider:
            raise RpcError("Choose a rider in your fleet.", 404)
        trip_id = secrets.token_hex(16)
        details = {
            **assignment_fields(data), "riderName": rider["name"], "shareBps": user["share"],
            "customerName": string(data, "customerName", optional=True),
        }
        db.execute("INSERT INTO trips VALUES (?,?,?,?,?,?)",
                   (trip_id, fleet, rider_id, request_id, "assigned", json.dumps(details)))
        audit_trip(db, trip_id, user, "assign", now, {}, dict(details, status="assigned"))
        return rider["phone"]

    @staticmethod
    def ride(db, user, action, data, active, now):
        trip_id = string(data, "tripId")
        owner = user["id"] == user["fleet"]
        row = db.execute("SELECT * FROM trips WHERE id=? AND fleet=?", (trip_id, user["fleet"])).fetchone()
        if not row or row["status"] == "deleted" or (
            row["rider"] != user["id"] and not (owner and action in ("editTrip", "markPaid", "deleteTrip"))
        ):
            raise RpcError("No such trip assigned to this account.", 404)
        status = row["status"]
        if action == "complete" and status == "completed":
            return {}
        details = json.loads(row["details"])
        if details.get("paid"):
            if action == "deleteTrip":
                raise RpcError("Paid trips cannot be deleted.", 409)
            if action == "markPaid":
                return {}
            raise RpcError("Paid trips cannot be edited.", 409)
        if action == "markPaid" and status != "completed":
            raise RpcError("Complete the trip before recording payment.", 409)

        request_id = request_hash = None
        if action in ("editTrip", "deleteTrip"):
            if status == "assigned" and not owner:
                raise RpcError("Only the owner can change an assignment.", 403)
        if action == "editTrip":
            request_id = string(data, "requestId")
            request_hash = hashlib.sha256(json.dumps(data, sort_keys=True).encode()).hexdigest()
            previous = db.execute(
                "SELECT request_hash FROM trip_audit WHERE trip=? AND account=? AND request_id=?",
                (trip_id, user["id"], request_id),
            ).fetchone()
            if previous:
                if previous["request_hash"] != request_hash:
                    raise RpcError("This request ID was used for a different edit.", 409)
                return {}
            if status != "active":
                require_plan(active)

        # Hold the same write transaction throughout the revision check, trip update and audit insert.
        revision = db.execute("SELECT COUNT(*) FROM trip_audit WHERE trip=?", (trip_id,)).fetchone()[0]
        if action in ("editTrip", "markPaid", "deleteTrip") or "revision" in data:
            if integer(data, "revision", 2 ** 31 - 1) != revision:
                raise RpcError("Trip changed. Refresh and try again.", 409)
        if action == "deleteTrip":
            # Retain the audit chain and assignment request ID so retries cannot recreate the ride.
            db.execute("UPDATE trips SET status='deleted' WHERE id=?", (trip_id,))
            audit_trip(db, trip_id, user, action, now, {"status": status}, {"status": "deleted"})
            return {}
        if action == "markPaid":
            # Lock the stored fare without allowing any other submitted values to replace it.
            details["paid"] = True
            db.execute("UPDATE trips SET details=? WHERE id=?", (json.dumps(details), trip_id))
            audit_trip(db, trip_id, user, action, now, {"paid": False}, {"paid": True})
            return {}
        details.setdefault("customerName", "")
        before = dict(details, status=status)
        if action == "start":
            if status == "active":
                return {}
            if status != "assigned":
                raise RpcError("This trip is already complete.", 409)
            require_plan(active)
            if db.execute("SELECT 1 FROM trips WHERE rider=? AND status='active'", (user["id"],)).fetchone():
                raise RpcError("Finish your current trip first.", 409)
            status = "active"
        elif action == "complete":
            if status != "active":
                raise RpcError("Start the trip first.", 409)
            status = "completed"

        if "customerName" in data:
            details["customerName"] = string(data, "customerName", optional=True)
        if status == "assigned":
            details.update(assignment_fields(data))
        elif status == "active":
            details.update(pickup_fields(data))
        else:
            details.update(completed_trip(data, details["shareBps"]))
        db.execute("UPDATE trips SET status=?, details=? WHERE id=?", (status, json.dumps(details), trip_id))
        audit_trip(db, trip_id, user, action, now, before, dict(details, status=status), request_id, request_hash)
        return {}

    @staticmethod
    def state(db, user, active):
        owner = user["id"] == user["fleet"]
        riders = []
        invitations = []
        pending = []
        if owner:
            invitations = [dict(row) for row in db.execute("""
                SELECT i.id, a.phone AS ownerPhone, i.name FROM invitations i JOIN accounts a ON a.id=i.fleet
                WHERE i.phone=? ORDER BY i.rowid
            """, (user["phone"],))]
            pending = [dict(row) for row in db.execute(
                "SELECT id,name,phone FROM invitations WHERE fleet=? ORDER BY name", (user["fleet"],)
            )]
            riders = [dict(row) for row in db.execute(
                "SELECT id,name,phone FROM accounts WHERE fleet=? AND id<>fleet ORDER BY name", (user["fleet"],)
            )]
        scope = (user["fleet"], owner, user["id"])
        rows = db.execute("""
            SELECT * FROM trips WHERE fleet=? AND (? OR rider=?) AND status!='deleted' ORDER BY rowid DESC
        """, scope)
        trips = {
            row["id"]: {
                "id": row["id"], "riderId": row["rider"], "status": row["status"],
                "customerName": "", "paid": False, **json.loads(row["details"]), "audit": [],
            } for row in rows
        }
        for item in db.execute("""
            SELECT a.trip, a.event FROM trip_audit a JOIN trips t ON t.id=a.trip
            WHERE t.fleet=? AND (? OR t.rider=?) AND t.status!='deleted' ORDER BY a.id
        """, scope):
            trips[item["trip"]]["audit"].append(json.loads(item["event"]))
        for trip in trips.values():
            trip["revision"] = len(trip["audit"])
        return {
            "role": "owner" if owner else "rider", "name": user["name"], "phone": user["phone"],
            "shareBps": user["share"], "months": user["months"], "active": active,
            "expiresAt": datetime.fromtimestamp(user["expires"], timezone.utc).isoformat() if user["expires"] else None,
            "invitations": invitations, "pendingRiders": pending,
            "riders": riders, "trips": list(trips.values()),
        }


def require_plan(active):
    if not active:
        raise RpcError("An active owner subscription is required.", 403)
