# Keep AndroidX & ViewBinding essentials
-keepattributes *Annotation*
-keepclassmembers class * implements androidx.viewbinding.ViewBinding {
    public static *** bind(android.view.View);
    public static *** inflate(android.view.LayoutInflater);
}

# Preserve Parcelable / model classes if referenced via reflection
-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}

# Suppress noisy warnings from optional platform APIs
-dontwarn java.lang.invoke.StringConcatFactory
