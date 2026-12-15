# Keep UpdateChecker and its data classes for Gson
-keep class com.ipdial.util.UpdateChecker** { *; }
-keep class com.ipdial.util.UpdateChecker$GitHubRelease { *; }

# Keep PJSIP JNI bridge and SWIG director subclasses (including anonymous callbacks)
-keep class org.pjsip.** { *; }
-keep class * extends org.pjsip.pjsua2.** { *; }
-dontwarn org.pjsip.**
-keepclasseswithmembernames class * {
    native <methods>;
}

# Keep targeted SIP & Telecom components and their inner/anonymous callbacks
-keep class com.ipdial.service.SipEngine { *; }
-keep class com.ipdial.service.SipEngine$** { *; }
-keep class com.ipdial.service.SipAccountDelegate { *; }
-keep class com.ipdial.service.SipAccountDelegate$** { *; }
-keep class com.ipdial.service.SipCallDelegate { *; }
-keep class com.ipdial.service.SipCallDelegate$** { *; }
-keep class com.ipdial.service.SipService { *; }
-keep class com.ipdial.service.SipService$** { *; }
-keep class com.ipdial.service.SipConnectionService { *; }
-keep class com.ipdial.service.SipConnectionService$** { *; }
-keep class com.ipdial.service.SipConnection { *; }
-keep class com.ipdial.service.SipConnection$** { *; }
-keep class * extends android.telecom.Connection { *; }
-keep class * extends android.telecom.ConnectionService { *; }
-keep class * extends android.telecom.InCallService { *; }
-keep class com.ipdial.service.BootReceiver { *; }
-keep class com.ipdial.service.SipPushMessagingService { *; }
-keep class com.ipdial.service.sim.** { *; }
-keep class com.ipdial.util.DeviceUtil { *; }
-keep class com.ipdial.util.SipLogger { *; }
-keep class com.ipdial.util.SipLogger$** { *; }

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
