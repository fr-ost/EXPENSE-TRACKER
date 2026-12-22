# Crash reports stay readable: keep line numbers, hide file names.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
# And Hisab's own names: a report says where in Hisab it stopped (phone/CrashLog.kt), and with a class called "iq" it couldn't.
-keep,allowshrinking,allowoptimization class io.github.fr_ost.hisab.** { *; }

# Records are saved as JSON with kotlinx.serialization: keep what it generates.
-keepattributes *Annotation*, InnerClasses
-keep,includedescriptorclasses class io.github.fr_ost.hisab.core.**$$serializer { *; }
-keepclassmembers class io.github.fr_ost.hisab.core.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
