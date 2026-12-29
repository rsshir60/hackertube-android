# HackerTube release R8 rules
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.tools.**
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn jdk.dynalink.**
-dontwarn javax.annotation.**
-dontwarn org.jsoup.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-keepclassmembers class org.hackertube.data.remote.** { *; }
-keepclassmembers class org.hackertube.data.backup.** { *; }
-keepclassmembers class org.hackertube.sponsorblock.** { *; }
-keep class org.schabi.newpipe.extractor.services.youtube.protos.** { *; }
