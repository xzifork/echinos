# The app's own R8 rules, besides those the libraries bring.

# Names stay as in the source: crash reports show the real classes and methods without a mapping file, and what older
# versions stored by class name (WorkManager's queue) is still found after an update. Only the line numbers are R8's; for
# those of the source, build the same commit again and run `retrace` with its mapping.txt.
-dontobfuscate

# ML Kit creates its registrars, listed in the manifest, through reflection. The rule firebase-components brings keeps
# the classes but not their constructors; without those, neither the scanner nor text recognition works.
-keepclassmembers class * implements com.google.firebase.components.ComponentRegistrar {
    <init>();
}
