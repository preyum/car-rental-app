# Android entry points

[AndroidManifest.xml](AndroidManifest.xml) launches [MainActivity](java/dev/triplog/MainActivity.kt) and disables automatic app backup. The app stores trip records locally.

The update button uses Internet access to check GitHub and requests installation through Android. The [FileProvider paths](res/xml/update_paths.xml) limit the temporary read grant to cached updates. The provider authority includes the application ID so the standalone and fleet editions can coexist.

The [Kotlin sources](java/) implement the screens and fare calculation. [App resources](res/values/app.xml) define the name and launch theme. The [launcher icon](res/drawable/ic_trip_log.xml) is a vector drawable.
