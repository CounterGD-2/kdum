#!/system/bin/sh
MODDIR=${0%/*}
BASE=/data/adb/kdum
mkdir -p "$BASE"
{
  echo "KDUM capability snapshot"
  date
  echo "model=$(getprop ro.product.model)"
  echo "device=$(getprop ro.product.device)"
  echo "android=$(getprop ro.build.version.release)"
  echo "sdk=$(getprop ro.build.version.sdk)"
  echo "dynamic_partitions=$(getprop ro.boot.dynamic_partitions)"
  echo "super_partition=$(getprop ro.boot.super_partition)"
  echo "dynsystem=$(pm path com.android.dynsystem 2>&1)"
  echo "gsi_tool=$(command -v gsi_tool 2>&1)"
  echo "-- gsi_tool status --"
  gsi_tool status 2>&1
  echo "-- data --"
  df -h /data 2>&1
  echo "-- config --"
  zcat /proc/config.gz 2>/dev/null | grep -E 'CONFIG_(DM_VERITY|DM_VERITY_FEC|DM_SNAPSHOT|DM_THIN_PROVISIONING)='
} > "$BASE/device-report.txt"
chmod 0600 "$BASE/device-report.txt"
