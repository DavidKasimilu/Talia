# Methods called from web pages
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Keep file names and line numbers in crash reports
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
