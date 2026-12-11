#!/system/bin/sh
exec >/data/local/tmp/w/umh-kdp.log 2>&1
echo "start uid=$(id -u) ctx=$(cat /proc/self/attr/current 2>/dev/null) enforce=$(getenforce 2>/dev/null)"
echo "before: module=$(grep -c kernelsu /proc/modules 2>/dev/null)"
unshare -m sh -c '
  mount --bind /data/local/tmp/ksud-s25u-kdp /system/bin/logcat || { echo mount_failed; exit 11; }
  echo "bind mounted kdp"
  /system/bin/logcat --version
  # Stock ksud 3.3.0 does not support --ephemeral: it launches the manager (am start).
  # A fake am is used here only to block "automatically open the manager"; **do not move /data/adb/modules anymore** —
  # moving modules in the previous release skipped the KSU module stage, so Vector/Zygisk would never load during this boot
  # (user testing found that Vector loads after a soft reboot on the 3.2.5 path, but not on 3.3.0).
  # Tradeoff: the stage runs normally, and Vector/Zygisk restart system_server themselves (one framework restart).
  mkdir -p /data/local/tmp/w/nowam
  printf "#!/system/bin/sh\nexit 0\n" > /data/local/tmp/w/nowam/am
  chmod 755 /data/local/tmp/w/nowam/am
  export PATH=/data/local/tmp/w/nowam:/system/bin:/system/xbin
  if [ -f /data/local/tmp/w/disable-modules ]; then
      for d in /data/adb/modules/*/; do
          [ -d "$d" ] || continue
          [ -f "$d/disable" ] && continue
          [ -f "$d/remove" ] && continue
          touch "$d/disable" && echo "module disabled: $d"
      done
  fi
  /system/bin/logcat late-load --allow-shell --package-name me.weishu.kernelsu
  echo "late_rc=$?"
  if [ -f /data/local/tmp/w/hide-su-compat ]; then
      /system/bin/logcat feature set su_compat 0 && echo "su_compat disabled (hide /system/bin/su)" || echo "su_compat disable failed"
  fi
'
echo "outer_rc=$?"
echo "after: module=$(grep -c kernelsu /proc/modules 2>/dev/null)"
grep -i kernelsu /proc/modules 2>/dev/null
ls -l /data/adb/ksud /data/adb/ksu/bin/ksud 2>&1
dmesg 2>/dev/null | grep -iE "kernelsu|ksud|module|vermagic|kdp|rkp|defex" | tail -40 > /data/local/tmp/w/dmesg-lateload.log 2>&1
echo "dmesg saved"
