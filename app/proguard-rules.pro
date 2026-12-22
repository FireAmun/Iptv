# Libraries bring their own rules (Room, OkHttp, Media3, Coil, PostHog). The app itself reads JSON
# without reflection, so it needs no keep rules of its own.

# Readable crash reports: line numbers stay, and the release's mapping file restores the names.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
