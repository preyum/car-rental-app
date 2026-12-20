# Fleet Android tests

Run the fleet checks from the repository root.

```sh
./gradlew :app:testDebugUnitTest --tests 'dev.triplog.fleet.*'
```

[FleetJourneyTest](FleetJourneyTest.kt) drives both roles through the Android screens and verifies the same itemised fare and split. It also checks the customer balances during a ride, after a correction and after payment, the combined date and payment filters, and the reset on sign-out. [FleetClientTest](FleetClientTest.kt) exercises local phone verification, plan access, owner and rider permissions, and saved fare shares. [AssignmentNotificationTest](AssignmentNotificationTest.kt) checks that denied notifications can be delivered after permission is granted and that refreshing does not repeat an alert.

[InvitationTest](InvitationTest.kt) checks the dashboard actions for accepting, declining and cancelling an invitation and the switch to the rider view. The [server tests](../../../../../../../server/README.md#verify-the-service) exercise the HTTP service separately.

The deletion journey cancels once, then deletes a due trip as the assigned rider and checks both dashboards. The demo client checks for stale revisions, unauthorized assignment removal, retries and paid trips.

## Two-phone checks

Use a test trip for payment verification. Cancel **Mark as paid** once, then confirm as the assigned rider. Refresh as the owner and verify Paid, one payment event and no edit button. A draft opened before the confirmation must fail to save.

Use the [server setup and invitation walkthrough](../../../../../../../README.md#connect-two-phones) with test accounts.

1. Sign in on the rider’s phone before the owner sends an invitation. Leave the account without a plan. Invite that number from an active owner account and verify that the pending rider cannot receive assignments.
2. Test **Decline** and **Cancel invitation** with separate invitations. Refresh both phones and confirm that neither action adds a rider. Send a fresh invitation, accept it, and verify the rider is available for dispatch.
3. Assign a ride, finish it on the rider’s phone, then refresh the owner dashboard. Compare the customer fare and both shares.
4. With another invited account, activate an owner plan and verify that incoming invitations clear.
5. Sign in to the same account on two devices. Sign out on one and verify the other can still refresh. Repeat with the first phone offline and check that it returns to sign-in and warns that the server could not confirm revocation.
6. On a completed ride, open **Edit trip** on both phones. Save a customer name and distance correction from one phone, then try to save the older draft from the other. Refresh and check that both receipts agree and **Change history** shows the first correction only. The [HTTPS test](../../../../../../../integration/) automates this check with two simulated clients.
