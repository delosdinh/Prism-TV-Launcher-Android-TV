# Accessibility service is referenced from the manifest only.
-keep class com.prismtv.launcher.system.PrismAccessibilityService { *; }

# Shizuku: newProcess is private in API 13 and called by reflection to run `am force-stop`.
-keep class rikka.shizuku.Shizuku { *; }
-keep class rikka.shizuku.ShizukuRemoteProcess { *; }

# Settings › Storage › Clear Cache: started by Android's shell through app_process (by this name), never by Prism TV's code.
-keep class com.prismtv.launcher.system.CacheCleaner { public static void main(java.lang.String[]); }
