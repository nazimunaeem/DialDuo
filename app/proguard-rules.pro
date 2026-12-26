# Keep UpdateChecker and its data classes for Gson
-keep class com.ipdial.util.UpdateChecker** { *; }
-keep class com.ipdial.util.UpdateChecker$GitHubRelease { *; }

# Keep PJSIP JNI bridge and SWIG director subclasses (Endpoint, Account, Call, LogWriter, AudioMediaPlayer)
-keep class org.pjsip.** { *; }
-keep class * extends org.pjsip.pjsua2.** { *; }
-keepclassmembers class * extends org.pjsip.pjsua2.** { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}

# Keep targeted SIP components, delegates, inner classes, & callbacks
-keep class com.ipdial.service.SipEngine** { *; }
-keep class com.ipdial.service.SipAccountDelegate** { *; }
-keep class com.ipdial.service.SipCallDelegate** { *; }
-keep class com.ipdial.service.SipService** { *; }
-keep class com.ipdial.service.SipConnectionService** { *; }
-keep class com.ipdial.service.SipConnection** { *; }
-keep class com.ipdial.service.SipIncomingCallHandler** { *; }
-keep class com.ipdial.service.SipAudioController** { *; }
-keep class com.ipdial.service.SipAudioRouter** { *; }
-keep class com.ipdial.service.BootReceiver { *; }
-keep class com.ipdial.service.SipKeepAliveReceiver { *; }
-keep class com.ipdial.service.SipKeepAliveWorker { *; }
-keep class com.ipdial.service.sim.** { *; }
-keep class com.ipdial.service.sms.** { *; }

# Keep data models & Room entities for Gson / Room
-keep class com.ipdial.data.model.** { *; }
-keep class com.ipdial.data.local.** { *; }
-keep class com.ipdial.data.backup.** { *; }
-keep class com.ipdial.data.scheduler.** { *; }
-keep class com.ipdial.data.cirkle.** { *; }
-keep class com.ipdial.data.gp.** { *; }
-keep class com.ipdial.data.mybl.** { *; }
-keep class com.ipdial.data.robi.** { *; }
-keep class com.ipdial.data.teletalk.** { *; }
-keep class com.ipdial.data.truename.** { *; }
-keep class com.ipdial.widget.** { *; }

# Room
-keep class androidx.room.** { *; }
-dontwarn androidx.room.**
-keep class * extends androidx.room.RoomDatabase
-keep class * implements androidx.room.RoomOpenHelper$Delegate

# Coroutines
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepnames class kotlinx.coroutines.android.AndroidExceptionPreHandler {}
-keepnames class kotlinx.coroutines.android.AndroidDispatcherFactory {}
-keepclassmembernames class kotlinx.** {
    volatile <fields>;
}

# Gson
-keepattributes Signature
-keepattributes *Annotation*
-dontwarn sun.misc.**
-keep class com.google.gson.** { *; }
-keep class * implements com.google.gson.TypeAdapterFactory
-keep class * implements com.google.gson.JsonSerializer
-keep class * implements com.google.gson.JsonDeserializer

# Compose
-dontwarn androidx.compose.**
-keep class androidx.compose.material.ripple.** { *; }
-keep class androidx.compose.material3.ripple.** { *; }
-keep interface androidx.compose.foundation.IndicationNodeFactory { *; }
