# SnakeYAML looks up its logger via Class.getPackage() and populates Gecko's
# configuration bean reflectively when the app supplies startup preferences.
-keepnames class org.yaml.snakeyaml.**
-keep class org.mozilla.gecko.util.DebugConfig { *; }
