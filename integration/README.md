# Fleet HTTPS integration test

Run the Android [FleetClient](../app/src/main/java/dev/triplog/fleet/FleetClient.kt) against the [Python service](../server/) on this machine. The test uses Robolectric with Android API 34 and separate preferences for each simulated phone. It requires no emulator, SMS account or deployed service.

## Run from the repository root

Install Python 3.9+, the OpenSSL command-line tool, JDK 17 or 21 and Android SDK Platform 35. Follow the [Android build instructions](../README.md#build-and-test) to configure the SDK. The runner uses the project's Gradle wrapper.

```sh
python3 -B integration/run.py
```

The first run may download Gradle and Android test dependencies. With dependencies cached, use `python3 -B integration/run.py --offline`. Expect `LocalHttpsFleetTest` to pass and Gradle to report `BUILD SUCCESSFUL`. The server logs some 401 and 403 responses while the test checks invalid codes, permissions and revoked or expired sessions.

## What it verifies

- The owner signs in, retries a quarterly subscription and invites a rider. The rider verifies their number and accepts before the owner assigns the trip.
- Retrying the assignment triggers one simulated alert. The rider starts and completes the trip. Both clients reload the same ₹2,090 receipt with ₹209 for the owner and ₹1,881 for the rider, even after a change to the default share and a duplicate completion.
- A correction increases the fare from ₹2,090 to ₹2,250. Both accounts see the same change history and the original 10% split gives ₹225 to the owner and ₹2,025 to the rider. The server rejects the other phone's stale draft.
- Repeating payment confirmation creates one owner event. The rider sees the paid status and cannot edit or delete the locked fare. The owner then deletes a second, unpaid receipt. Both clients still see only the original paid trip.
- Signing out on one owner device revokes only that session. The other owner device and the rider stay signed in until expiry.

[run.py](run.py) binds HTTPS to an ephemeral port on `127.0.0.1`. SQLite data, simulated messages, the certificate and its key live in a temporary directory that the runner removes on exit. [LocalHttpsFleetTest.kt](LocalHttpsFleetTest.kt) trusts the certificate only in the test JVM and restores the original TLS settings afterward.

[test.init.gradle](test.init.gradle) adds this test to the Android module only during the integration run. Build output and the HTML report stay under the ignored `.tooling/https-check/build/` directory. Regular unit tests and APK builds exclude this directory's sources.
