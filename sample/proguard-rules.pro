# Keep Android entry points; allow R8 to strip all unreferenced generated icon classes (A7, R5).
-keep class io.github.cuberwu.kubai.icons.sample.MainActivity { *; }
-keep class io.github.cuberwu.kubai.icons.sample.MinimalMainActivity { *; }
