# Keep Android entry point; allow R8 to strip all unreferenced generated icon classes (A7, R5).
-keep class io.github.cuberwu.kubai.icons.r8check.MinimalMainActivity { *; }
