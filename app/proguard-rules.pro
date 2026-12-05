# The app uses no reflection; the default Android/Compose rules are sufficient.
-dontwarn org.jetbrains.annotations.**


# BazaarUpdater talks to Bazaar through AIDL services.
-keep class com.farsitel.bazaar.** { *; }
-dontwarn com.farsitel.bazaar.**
