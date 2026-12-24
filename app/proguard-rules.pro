# Library rules come from each dependency. App classes named in the manifest are kept by AAPT.
# Keep line numbers so Play Console can restore stack traces with the embedded R8 map.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Release checks (.github/scripts) look these classes up by name in the DEX.
# keepnames still lets R8 remove a class that is no longer used, so the checks stay meaningful.
-keepnames class com.yosikou.hagemashi.ConnectionRepository
-keepnames class com.yosikou.hagemashi.HealthConnectSource
-keepnames class com.yosikou.hagemashi.AnswerStore
-keepnames class com.yosikou.hagemashi.SettingsStore
-keepnames class com.yosikou.hagemashi.GenerationSendGate
-keepnames class com.google.android.gms.ads.AdView
-keepnames class com.google.android.ump.UserMessagingPlatform
