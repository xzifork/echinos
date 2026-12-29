# The app's own R8 rules, besides those the libraries bring.

# Names stay as in the source, because some are stored on the phone and must be found again after an update (the open
# screens in the saved state, WorkManager's queue). A crash report is mostly readable too, but R8 still moves code into
# other classes and changes the line numbers; for the real ones, build the same commit again and run `retrace` with its
# mapping.txt.
-dontobfuscate

# ML Kit creates its registrars, listed in the manifest, through reflection. The rule firebase-components brings keeps
# the classes but not their constructors; without those, neither the scanner nor text recognition works.
-keepclassmembers class * implements com.google.firebase.components.ComponentRegistrar {
    <init>();
}
