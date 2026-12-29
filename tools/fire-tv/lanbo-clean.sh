#!/system/bin/sh
# AFTKRT only. No network listener, no commands or package names from callers.
set -f
[ "$(id -u)" = 2000 ] && [ "$(getprop ro.product.model)" = AFTKRT ] &&
 [ "$(getprop ro.product.device)" = karat ] && [ "$(getprop ro.build.version.sdk)" = 30 ] || exit 1
app_uid() {
 pm list packages -U tv.lanbo | sed -n 's/^package:tv\.lanbo uid:\([0-9]*\)$/\1/p'
}
owner=$(app_uid)
[ -n "$owner" ] || exit 1
in_front() {
 [ "$(cmd activity get-current-user)" = 0 ] &&
 dumpsys activity activities | grep 'mResumedActivity: .* u0 tv\.lanbo/\.Main ' >/dev/null
}
notify_app() {
 am broadcast --user 0 --receiver-registered-only --receiver-foreground -p tv.lanbo \
   -a tv.lanbo.CLEAN_RESULT --el ticket "$ticket" --ei count "$1" --ei failed "$2" --es candidate "${3:-none}" --el before "${4:--1}" --el after "${5:--1}"
}
# Fail closed on unexpected output from the package manager.
protect() {
 case "$1" in
  home) info=$(cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME) || return 1 ;;
  *) info=$(cmd package query-services --brief -a "$1") || return 1 ;;
 esac
 case "$info" in
  *" found:"*|*"No services found"*|*"No activities found"*) printf '%s\n' "$info" ;;
  *) return 1 ;;
 esac
}
clean() {
 [ "$(pidof tv.lanbo)" = "$sender" ] && [ "$(app_uid)" = "$owner" ] && in_front || return
 result=$(notify_app -1 0) || return
 case "$result" in *"Broadcast completed: result=275"*) ;; *) return ;; esac
 blocked=$(for role in home android.net.VpnService android.view.InputMethod android.accessibilityservice.AccessibilityService android.net.NetworkStackService android.net.NetworkRecommendationService; do
  protect "$role" || exit 1
 done) || { notify_app -4 0 >/dev/null; return; }
 third=$(pm list packages -3 -U --user 0) || { notify_app -4 0 >/dev/null; return; }
 users=$(ps -A -o USER) || { notify_app -4 0 >/dev/null; return; }
 stopped=0
 failed=0
 before=$(awk '/^MemAvailable:/{print $2;exit}' /proc/meminfo)
 while read -r entry id rest; do
  app=${entry#package:}
  uid=${id#uid:}
  case "$app" in ""|tv.lanbo|com.amazon.*|com.android.*|com.google.android.*|*[!a-zA-Z0-9._]*) continue ;; esac
  case "$uid" in 1[0-9][0-9][0-9][0-9]) ;; *) continue ;; esac
  [ "$uid" != "$owner" ] || continue
  user=u0_a$((uid-10000))
  printf '%s\n' "$users" | grep -qw "$user" || continue
  case "$blocked" in *"$app/"*) continue ;; esac
  result=$(notify_app -3 0 "$app" </dev/null) || break
  case "$result" in *"Broadcast completed: result=276"*) ;; *) continue ;; esac
  [ "$(pidof tv.lanbo)" = "$sender" ] && in_front </dev/null || break
  if am force-stop --user 0 "$app" </dev/null; then
   stopped=$((stopped+1))
  else
   failed=$((failed+1))
  fi
 done <<PACKAGES
$third
PACKAGES
 if [ "$stopped" -gt 0 ]; then sleep 1; fi
 after=$(awk '/^MemAvailable:/{print $2;exit}' /proc/meminfo)
 notify_app "$stopped" "$failed" none "$before" "$after" >/dev/null
}
# Verify the log metadata, then ask the live receiver to authorize this specific ticket.
logcat -b main -T 1 -v threadtime,uid -s LanboTvClean:I |
while read -r day stamp uid sender thread severity tag event ticket rest; do
 [ "$uid" = "$owner" ] && [ "$severity" = I ] && [ "$tag" = LanboTvClean: ] &&
 [ "$event" = request ] && [ -z "$rest" ] || continue
 case "$ticket" in ""|*[!0-9]*) continue ;; esac
 clean
done
