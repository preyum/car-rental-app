# Fleet client

[FleetApp](FleetApp.kt) connects [sign-in](FleetSignIn.kt) to dispatch and the shared trip forms. [FleetClient](FleetClient.kt) routes each request to the on-device [demo workspace](PreviewFleet.kt) or the configured [HTTPS service](../../../../../../../server/README.md). Changing the server signs the user out. Only the local demo returns a sign-in code to the UI.

[FleetDashboard](FleetDashboard.kt) presents fleet-wide dispatch and earnings to the owner. A rider sees assigned trips, one active ride at a time, and completed fares. [FleetForms](FleetForms.kt) handles plans, rider enrolment, assignment, and the owner’s percentage. Each assignment captures that percentage in basis points. Completed totals and shares are integer paise.

## Customer names and edits

[FleetAudit](FleetAudit.kt) formats each change for the shared [history view](../TripAudit.kt). Both the owner and the assigned rider see the same events, most recent first. Names are optional and limited to 160 characters. The owner can correct an unstarted assignment. Both users can edit an active pickup or a completed receipt. Completion and later corrections retain the percentage captured at assignment.

The editor sends the displayed revision and a request ID with each correction. A conflicting edit requires a refresh. See the [service guide](../../../../../../../server/README.md#customer-names-corrections-and-audit-history) for role checks and history storage. The local demo stores its own history on this phone.

The sign-in screen and dashboard use [UpdateButton](../UpdateButton.kt). The main manifest has no Fleet release yet. Install preview APKs manually from the [version table](../../../../../../../README.md#apk-versions).

## Customer fare totals

[TripHistory](../TripHistory.kt) sums the full fares of completed trips available to this account. The owner sees the entire fleet. A rider sees only their rides. Both date controls use the pickup date in the recorded time zone, including overnight trips. The Paid and Due filters narrow the completed list. Open trips and all-time earnings stay visible. Signing out clears the filters.

## Paid receipts

Both roles use [ReceiptPayment](../ReceiptPayment.kt) on completed trips. Only a confirmed action sends `markPaid` with the current trip revision. The demo and [fleet service](../../../../../../../server/README.md#record-payment) each enforce the permanent lock, preserve the fare and shares, and record the change in history.

## Unpaid trip deletion

[DeleteTrip](../DeleteTrip.kt) confirms the route, date and fare when available. [FleetDashboard](FleetDashboard.kt) submits the displayed revision. The [demo](PreviewFleet.kt) and [service](../../../../../../../server/README.md#delete-an-unpaid-trip) both reject paid trips and stale requests. They retain the original trip and record the deletion in the audit log. Refreshing removes the trip from dispatch, totals and both accounts’ visible history.

## Rider enrolment and sessions

The local demo adds a rider directly before the rider’s first sign-in. On a server, **Add rider** invites the verified phone number. A recipient can already have signed in if they have never activated their own plan. Only **Join fleet** adds the rider to the owner’s assignment list. A recipient can decline, an owner can cancel, and activating an owner plan clears incoming invitations.

Sign-out clears the local session immediately. The app requests revocation of that session’s token and warns if the server cannot confirm it. Other sessions remain active. See the [two-phone walkthrough](../../../../../../../README.md#connect-two-phones) for the user-facing flow.

## Assignment alerts

[FleetNotifications](FleetNotifications.kt) checks pending assignments for the signed-in rider. It tracks which trip IDs have already triggered an alert. Android controls background scheduling, and the user can refresh from the dashboard.

Use the [two-role walkthrough](../../../../../../../README.md#try-both-roles-on-one-phone) to compare the same fare across accounts.
