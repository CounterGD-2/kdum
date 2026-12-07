# Device checks

Run these from a root shell on the phone and save the output before attempting DSU:

```sh
getprop ro.product.model
getprop ro.product.device
getprop ro.build.version.release
getprop ro.build.version.sdk
getprop ro.boot.dynamic_partitions
getprop ro.boot.super_partition
pm path com.android.dynsystem
command -v gsi_tool
gsi_tool status 2>&1
mount | grep ' /data '
df -h /data
zcat /proc/config.gz 2>/dev/null | grep -E 'CONFIG_(DM_VERITY|DM_VERITY_FEC|DM_SNAPSHOT|DM_THIN_PROVISIONING)='
ls -l /dev/block/by-name/super 2>/dev/null
```

Interpretation:
- `com.android.dynsystem` missing: the standard DSU UI/handoff may not be present.
- `ro.boot.dynamic_partitions` absent/false: investigate the partition layout; do not assume DSU is possible.
- `/data` should be ext4 or f2fs for standard DSU implementations.
- dm-verity and snapshot support are important platform requirements.
- `gsi_tool` availability and a successful status response are useful indicators, not a guarantee that custom images are accepted.
- AOSP documents an approximately 10 GB free-space recommendation for a DSU guest (system image plus guest userdata); reserve more when possible.

Do not change partition tables, AVB state, or boot images based only on one failed check.
