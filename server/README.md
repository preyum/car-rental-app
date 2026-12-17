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

## Account and trip rules

- On the first successful verification, an unknown phone becomes an owner. To onboard a rider, the owner first chooses a plan and adds the rider's phone number. Each number belongs to one account in one fleet.
- A new sign-in code expires after five minutes, five failed attempts, successful use or a service restart. Requests for a phone number have a one-minute cooldown. Verified sessions last 30 days.
- Subscription choices add 1, 3, or 12 calendar months to the later of the current expiry and the current UTC time. Reuse a subscription request ID when retrying an activation. Each fleet receives one term per ID. Calls that omit the ID apply a new term each time. Plan activation records access only. Payment processing is deferred. After expiry, users can review history, owners can renew, and riders can finish active trips.
- Each rider may have several assignments and one active trip. Owners see all the fleet's trips. Riders see their own trips. Each assignment snapshots the owner's percentage, initially 10%. The service calculates the fare from billable time, distance, night choice and additional charges using the [agreed tariff](../TRIP_APP_BRIEF.md#fare-agreement). The owner's share rounds half up to a paisa and the rider receives the exact remainder. Both users see the same saved amounts.

## Verify the service

Run `python3 -B -m unittest discover -s server -v` from the project root. Tests use temporary databases, a loopback HTTP server, a controlled clock, and in-memory SMS delivery. They cover role isolation, subscription expiry, simultaneous starts, replayed requests, failed alerts, OTP limits and fare accounting.
