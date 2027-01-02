# CommonMark loads entities.txt relative to its implementation package.
-keepnames class org.commonmark.internal.util.**
# Keep the package-relative compressed suffix database accessible to OkHttp.
-keepnames class okhttp3.internal.publicsuffix.**
