-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-keep class androidx.room.** { *; }
-keep class com.smartgallery.app.core.database.entity.** { *; }
-keep class com.smartgallery.app.core.model.** { *; }
-keep class ai.onnxruntime.** { *; }
-keep class com.microsoft.onnxruntime.** { *; }
-keep class com.google.mlkit.** { *; }
-dontwarn ai.onnxruntime.**
-keepclassmembers class * extends androidx.work.Worker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keepclassmembers class * extends androidx.work.CoroutineWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class * extends androidx.hilt.work.HiltWorkerFactory { *; }
-keep @dagger.hilt.android.lifecycle.HiltViewModel class * { *; }
-keep class dagger.hilt.** { *; }
-keep class javax.inject.** { *; }
-dontwarn org.bouncycastle.**
-keep class kotlinx.serialization.** { *; }
-keepclassmembers class * {
    @kotlinx.serialization.Serializable <fields>;
}
-keep class com.smartgallery.app.domain.vault.** { *; }

