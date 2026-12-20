# R8 / ProGuard rules for DAWRI POSTE (Java/XML release build)

# Keep Room entities & database constructors
-keep class tn.dawri.poste.data.local.entity.** { *; }
-keep class * extends androidx.room.RoomDatabase { *; }

# Keep Gson DTOs and domain models serialized over JSON / Firestore
-keepattributes Signature
-keepattributes *Annotation*
-keep class tn.dawri.poste.data.remote.dto.** { *; }
-keep class tn.dawri.poste.domain.model.** { *; }
-keepclassmembers class * {
    @com.google.gson.annotations.SerializedName <fields>;
}

# Keep OkHttp / Gson optional warnings quiet
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**

# OSMDroid
-keep class org.osmdroid.** { *; }
-dontwarn org.osmdroid.**

# ML Kit barcode scanning
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.** { *; }
-dontwarn com.google.mlkit.**

# Firebase
-keep class com.google.firebase.** { *; }
-dontwarn com.google.firebase.**

# ZXing core
-keep class com.google.zxing.** { *; }
