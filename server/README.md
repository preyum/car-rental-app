# Trip Log fleet service

The fleet Android app can connect to this service so an owner and their riders see the same assignments and completed fares across devices. A single Python process serves JSON over HTTP and stores accounts, sessions, assignments, and receipts in SQLite. It uses only the Python standard library.

## Run the service

Use Python 3.9+ and a persistent, private data directory outside the checkout. Set the following environment variables in the service manager before starting the process.

| Variable | Value |
| --- | --- |
| `FLEET_DB` | Absolute path to a SQLite file in an existing writable directory, such as `/var/lib/triplog/fleet.db`. |
| `FLEET_SMS_URL` | HTTPS webhook that delivers a sign-in text message. |
| `FLEET_SMS_TOKEN` | Secret bearer token for the operator's SMS gateway. |
| `FLEET_ASSIGNMENT_SMS_URL` | Optional HTTPS webhook on the same trusted gateway for an immediate assignment alert. Uses the same bearer token. |
| `FLEET_PORT` | Optional loopback port, default 8765. |

From the project root, run `python3 server/service.py`. Route the public HTTPS path `/rpc` to `http://127.0.0.1:8765/rpc` through a TLS reverse proxy. Preserve the Authorization header. Limit request rates at the proxy and monitor SMS quotas. Keep request bodies and authentication headers out of access logs. Back up the SQLite database using SQLite's backup API or a consistent snapshot of the database and its WAL.

The gateway accepts an HTTPS POST with a JSON object containing `to` (an international phone number starting with +) and `message` (plain text). It authenticates the bearer token and returns a 2xx response when it accepts a text. The service generates each code, delivers it through that gateway, and returns an empty JSON object to the app. Missing SMS configuration results in HTTP 503. Operators supply their own gateway and arrange any provider charges.

Assignment SMS is optional and contains a prompt to open the app. An assignment is saved before the gateway is contacted. If delivery fails, the rider still sees the trip when refreshing. Repeating an assignment's request ID preserves the original trip and sends no further texts.

## Sign in and join a fleet

These steps apply to the shared service. The [one-phone demo](../README.md#try-both-roles-on-one-phone) still adds test riders directly.

1. Send `requestOtp` with `phone`, then `verifyOtp` with `phone` and `code`. A first login creates an owner account, even when the phone has pending invitations. Send the returned token as a bearer token on subsequent calls. Codes expire after five minutes, five failed attempts, a successful verification or a service restart. Wait at least one minute between code requests to a number.
2. An owner with an active plan sends `addRider` with `name` and `phone`. The invitation appears in the owner's `state.pendingRiders` with `id`, `name` and `phone`. Tell the rider to sign in or refresh on the same server. Invitations are visible in the app and do not trigger an SMS. To correct a mistake, send `cancelInvitation` with `invitationId` and invite again.
3. The invited phone sees `state.invitations` with `id`, `ownerPhone` and `name`. Check the owner's phone number and send `acceptInvitation` or `declineInvitation` with `invitationId`. Only the invited phone can respond. An expired plan must be renewed before acceptance. The recipient can still decline and the owner can still cancel.
4. Refresh `state` after every change. On acceptance the same session switches to the rider view. The owner can now use the rider's ID from `state.riders` to assign trips. Pending invitations grant no trip access. An invitation ID cannot be used as a rider ID.

Several fleets can invite the same phone before or after its first login. Accepting one invitation clears all invitations for that phone in one transaction. Starting an owner subscription also clears all incoming invitations. Existing riders and owners who have ever activated a plan cannot join another fleet, even after the plan expires.

Sessions last up to 30 days. Send `signOut` with the current bearer token to revoke that session immediately. Other devices keep their sessions. If the server cannot be reached, clearing the token on a device alone leaves the server session valid until expiry.

The service creates the invitations table on startup. Existing rider accounts keep their memberships when upgrading from a build that added riders directly.

## Subscription and trip rules

- Subscription choices add 1, 3, or 12 calendar months to the later of the current expiry and the current UTC time. Reuse a subscription request ID when retrying an activation. Each fleet receives one term per ID. Calls that omit the ID apply a new term each time. Plan activation records access only. Payment processing is deferred. After expiry, users can review history, owners can renew, and riders can finish active trips.
- Each rider may have several assignments and one active trip. Owners see all the fleet's trips. Riders see their own trips. Each assignment snapshots the owner's percentage, initially 10%. The service calculates the fare from billable time, distance, night choice and additional charges using the [agreed tariff](../TRIP_APP_BRIEF.md#fare-agreement). The owner's share rounds half up to a paisa and the rider receives the exact remainder. Both users see the same saved amounts.

## Verify the service

Run `python3 -B -m unittest discover -s server -v` from the project root. Tests use temporary databases, a loopback HTTP server, a controlled clock, and in-memory SMS delivery. They cover competing invitations, role isolation, session revocation, subscription expiry, simultaneous starts, replayed requests, failed alerts, OTP limits and fare accounting.
