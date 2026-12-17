# Android entry points

[AndroidManifest.xml](AndroidManifest.xml) launches [MainActivity](java/dev/triplog/MainActivity.kt) and disables automatic app backup. The app stores trip records locally.

The [Kotlin sources](java/) implement the screens and fare calculation. [App resources](res/values/app.xml) define the name and launch theme. The [launcher icon](res/drawable/ic_trip_log.xml) is a vector drawable.
