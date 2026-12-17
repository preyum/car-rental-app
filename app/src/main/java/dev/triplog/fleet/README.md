# Fleet client

[FleetApp](FleetApp.kt) connects [sign-in](FleetSignIn.kt) to dispatch and the shared trip forms. [FleetClient](FleetClient.kt) routes each request to the on-device [demo workspace](PreviewFleet.kt) or the configured [HTTPS service](../../../../../../../server/README.md). Changing the server signs the user out. Only the local demo returns a sign-in code to the UI.

[FleetDashboard](FleetDashboard.kt) presents fleet-wide dispatch and earnings to the owner. A rider sees assigned trips, one active ride at a time, and completed fares. [FleetForms](FleetForms.kt) handles plans, rider enrolment, assignment, and the owner’s percentage. Each assignment captures that percentage in basis points. Completed totals and shares are integer paise.

## Rider enrolment and sessions

The local demo adds a rider directly before the rider’s first sign-in. On a server, **Add rider** invites the verified phone number. A recipient can already have signed in if they have never activated their own plan. Only **Join fleet** adds the rider to the owner’s assignment list. A recipient can decline, an owner can cancel, and activating an owner plan clears incoming invitations.

Sign-out clears the local session immediately. The app requests revocation of that session’s token and warns if the server cannot confirm it. Other sessions remain active. See the [two-phone walkthrough](../../../../../../../README.md#connect-two-phones) for the user-facing flow.

## Assignment alerts

[FleetNotifications](FleetNotifications.kt) checks pending assignments for the signed-in rider. It tracks which trip IDs have already triggered an alert. Android controls background scheduling, and the user can refresh from the dashboard.

Use the [two-role walkthrough](../../../../../../../README.md#try-both-roles-on-one-phone) to compare the same fare across accounts.
