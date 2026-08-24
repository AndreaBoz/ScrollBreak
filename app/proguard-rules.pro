# The accessibility service is instantiated by the system via the manifest;
# it is kept explicitly, name included, to be safe.
-keep class com.andreabozzali.scrollbreak.ScrollBreakAccessibilityService { *; }

# Compose and Kotlin need no extra rules: they ship their own.
