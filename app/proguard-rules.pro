# R8 保留规则
#
# 只写真正需要的：Compose、AndroidX 都自带 consumer rules，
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

# ---- Room / WorkManager（历史规则，当前依赖里没有这两个库）------------------
# 保留是因为迁移前踩过两次「release 包静默起不来」；现在项目改用 JobScheduler +
# AlarmManager，加回 Room / WorkManager 时这两条仍然适用。
# WorkManager 用 `Class.forName(...).newInstance()` 反射创建 Room 生成的
# `WorkDatabase_Impl`，Java 侧没有任何静态调用点。Room 2.2.5 自带的 consumer
# rule 只写了 `-keep class * extends androidx.room.RoomDatabase`（**不带构造器**），
# R8 full mode 于是把那个构造器当死代码删了 —— release 包一启动就在
# `androidx.startup.InitializationProvider` 里抛
# `Failed to create an instance of androidx.work.impl.WorkDatabase`，
# 应用根本进不去（debug 包不受影响，所以只在真机装 release 时才会暴露）。
# 补上 `<init>()`：类名保留由 Room 那条规则负责，这里只补构造器。
-keep class * extends androidx.room.RoomDatabase { <init>(); }

# 同一个坑的第二处：WorkManager 按类名反射创建 InputMerger，`OverwritingInputMerger`
# 是默认实现。R8 把它的无参构造器删掉后，日志里只剩
#   `WM-InputMerger: InstantiationException: Class<OverwritingInputMerger> has no zero
#    argument constructor`
# 带多个输入的任务（保活探针就是）会整条跑不起来 —— 同样不崩溃、不提示。
-keep class * extends androidx.work.InputMerger { <init>(); }

# ---- 桌面小组件 -------------------------------------------------------------
# AppWidgetProvider 由系统按类名实例化，成员方法由框架回调，保留方法名便于排查线上问题。
-keep class com.luolit.app.widget.** { *; }

# Glance 在 release 下会**静默不渲染**：`updateAll` 返回成功、没有任何异常，
# 但 `provideGlance` 一次都不进，桌面上只剩 `initialLayout` 那个转圈占位。
# debug 包正常 —— 和 Room / WorkManager 是同一类问题（反射 + R8 full mode），
# 只是这次坏得没有声音。Glance 用反射装配会话与状态定义，整套保留。
-keep class androidx.glance.** { *; }
-dontwarn androidx.glance.**

# ---- ONNX Runtime（验证码识别）---------------------------------------------
# libonnxruntime4j_jni.so 在 native 里用 FindClass/GetMethodID 按**类名**找
# OnnxTensor / TensorInfo 等类型，Java 侧没有直接调用点。R8 会把它们删掉或改名，
# native 侧拿到 null class 后直接 SIGABRT（GetMethodID 里 abort），catch 不住。
# release 包启动时自动登录一跑 OCR 就闪退，就是这条。
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**
