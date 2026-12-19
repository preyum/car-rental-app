# Android entry points

[AndroidManifest.xml](AndroidManifest.xml) launches [MainActivity](java/dev/triplog/MainActivity.kt) and disables automatic app backup. The offline trip log and local demo keep their records on the phone. The [fleet client](java/dev/triplog/fleet/) uses the configured HTTPS service for shared trips and registers a background job for assignment alerts.

The update button uses Internet access to check GitHub and requests installation through Android. The [FileProvider paths](res/xml/update_paths.xml) limit the temporary read grant to cached updates. The provider authority includes the application ID so the standalone and fleet editions can coexist.

The [Kotlin sources](java/) implement the screens and fare calculation. [App resources](res/values/app.xml) define the name and launch theme. The [launcher icon](res/drawable/ic_trip_log.xml) is a vector drawable.
