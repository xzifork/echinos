#!/usr/bin/env bash
# Trial only: break.sh NAME breaks one thing the end-to-end tests must notice.
set -euo pipefail
J=app/src/main/java/io/github/xzifork/echinos
sub() { python3 - "$@" <<'P'
import sys
path, old, new = sys.argv[1:]
text = open(path).read()
assert text.count(old) == 1, (path, old, text.count(old))
open(path, "w").write(text.replace(old, new))
P
}
case "$1" in
  read-total) sub $J/data/extraction/TotalRule.kt '        val result = read(rows, repaired)
' '        val result = Result(rows, emptyList(), false, false)
' ;;
  saved-copy) sub $J/data/GallerySaver.kt '                    out.write(buffer, 0, read)
' '                    if (total == 0L) buffer[read - 1] = (buffer[read - 1].toInt() xor 1).toByte()
                    out.write(buffer, 0, read)
' ;;
  shared-image) sub $J/ui/detail/ShareRequest.kt '        intent.flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
' '        intent.clipData = null
        intent.flags = 0
' ;;
  import-note) sub $J/data/archive/ArchiveImporter.kt 'note = archive.note?.let(StoredValues::note)' 'note = null' ;;
  import-pages) sub $J/data/archive/ArchiveImporter.kt 'archive.pages.map { ImportedPage(' 'archive.pages.reversed().map { ImportedPage(' ;;
  draft) sub $J/ui/detail/ReceiptDetailViewModel.kt 'savedStateHandle.get<SavedState>(KEY_EDITOR)?.let' 'savedStateHandle.get<SavedState>("other")?.let' ;;
  updated-image) sub .maestro/scripts/run.sh '  adb install -r "$STANDARD"
' '  adb install -r "$STANDARD"
  adb root; adb wait-for-device
  adb shell "cd /data/data/$APP/files/receipts; set -- */*; ls -l */*; cat \$1 > /data/local/tmp/x; cat \$2 > \$1; cat /data/local/tmp/x > \$2; ls -l */*"
  adb unroot; adb wait-for-device
' ;;
  updated-values) sub .maestro/scripts/run.sh '  adb install -r "$STANDARD"
' '  adb install -r "$STANDARD"
  adb root; adb wait-for-device
  adb shell "ls /data/data/$APP/databases; rm /data/data/$APP/databases/*"
' ;;
  reinstalled) sub .maestro/update/uninstall.yaml '- tapOn: Keep .*app data.*
' '' ;;
  not-killed) sub .maestro/tests/process_death.yaml '- pressKey: Home
' '' ;;
esac
git diff --stat
