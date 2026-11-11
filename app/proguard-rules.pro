# R8 保留规则
#
# 只写真正需要的：Compose、AndroidX、ZXing 都自带 consumer rules，
# 这里补的是本项目里「编译期看不到调用点」的部分。

# ---- kotlinx.serialization -------------------------------------------------
# 序列化器由编译器生成，通过伴生对象/静态方法访问；开启 R8 后必须保留入口，
# 否则 Snapshot 落盘/读盘会在 release 包里抛 SerializationException。
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keep,includedescriptorclasses class com.luolit.app.**$$serializer { *; }
-keepclassmembers class com.luolit.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.luolit.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# ---- 桌面小组件 -------------------------------------------------------------
# AppWidgetProvider 由系统按类名实例化，成员方法由框架回调，保留方法名便于排查线上问题。
-keep class com.luolit.app.widget.** { *; }
