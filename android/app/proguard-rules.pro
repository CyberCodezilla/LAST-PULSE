# LASTPULSE ProGuard / R8 rules
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Kotlinx Serialization
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.cybercodezilla.lastpulse.protocol.**$$serializer { *; }
-keep,includedescriptorclasses class com.cybercodezilla.lastpulse.domain.**$$serializer { *; }
-keep,includedescriptorclasses class com.cybercodezilla.lastpulse.cloud.**$$serializer { *; }

# Google Tink / Android Keystore
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
