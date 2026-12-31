
# the native USB audio (src/main/cpp/uac_jni.c) finds these by their names
-keepclasseswithmembernames class br.app.hxpad.Uac { native <methods>; }
-keepclassmembers class * implements br.app.hxpad.UacSink { boolean stopped(); boolean heard(float[], float[]); }
-keep interface br.app.hxpad.UacSink { *; }
