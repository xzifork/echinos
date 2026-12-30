#!/system/bin/sh
# trust.sh FILE: runs as root in the emulator. Puts the certificate authority FILE beside those Android comes with, in every
# app started from now on, until the emulator restarts. Nothing on the system image changes.
set -e
ALL=/data/local/tmp/cacerts
SYSTEM=/system/etc/security/cacerts
# Since Android 14 they come with the Conscrypt module.
if [ -d /apex/com.android.conscrypt/cacerts ]; then SYSTEM=/apex/com.android.conscrypt/cacerts; fi
rm -rf $ALL
mkdir $ALL
cp $SYSTEM/* "$1" $ALL/
chmod 755 $ALL
chmod 644 $ALL/*
chcon -R "$(ls -Zd $SYSTEM | cut -d ' ' -f 1)" $ALL
# Every app sees the files its zygote sees.
for P in 1 $(pidof zygote zygote64); do
  nsenter --mount=/proc/$P/ns/mnt -- mount --bind $ALL $SYSTEM
done
# The download service, which reads the certificates once.
pkill -f android.process.media || true
echo "trusted: $(ls $SYSTEM | wc -l) authorities in $SYSTEM"
