#!/system/bin/sh
REPORT=/data/adb/kdum/device-report.txt
if [ -f "$REPORT" ]; then
  cat "$REPORT"
else
  echo "No report yet. Reboot once with KDUM Companion enabled."
fi
