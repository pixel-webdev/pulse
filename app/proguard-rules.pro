# Room uses generated code. Keep the entity names stable if you ever enable minify.
-keep class com.pixelwebdev.pulse.data.db.** { *; }
-keep class * extends androidx.room.RoomDatabase { *; }
-keep class androidx.room.** { *; }

-keep class androidx.work.** { *; }
-keep class * extends androidx.work.Worker { *; }
-keep class * extends androidx.work.ListenableWorker { *; }

-keep class com.hierynomus.** { *; }
-keep class org.bouncycastle.** { *; }
-keep class org.spongycastle.** { *; }
-dontwarn org.bouncycastle.**
-dontwarn org.slf4j.**
-dontwarn com.hierynomus.smbj.auth.SpnegoAuthenticator*
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
-dontwarn javax.el.**
-dontwarn org.ietf.jgss.**

-keep class com.pixelwebdev.pulse.PulseApp { *; }
-keep class com.pixelwebdev.pulse.data.nas.NasUploadWorker { *; }
-keep class com.pixelwebdev.pulse.data.nas.NasBootReceiver { *; }
-keep class com.pixelwebdev.pulse.data.export.DailyCsvExportWorker { *; }
