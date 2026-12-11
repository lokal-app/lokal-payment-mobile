#!/usr/bin/env bash
# Sanity-checks that the test suite actually catches bugs, rather than merely passing.
#
# Each entry breaks one thing in production code, runs the test that should catch it, and
# reverts. A "NOT CAUGHT" row means that test is vacuous — it passes whether the code is right
# or wrong. Run it whenever a test's meaningfulness is in doubt.
#
# Usage: bash scripts/mutation-check.sh          (from kmp/sdk/)
set -u

temp_dir="$(mktemp -d)" || exit 1
active_file=
active_backup=

restore_active_backup() {
  if [ -n "$active_backup" ]; then
    cp "$active_backup" "$active_file" || return 1
    active_file=
    active_backup=
  fi
}

cleanup() {
  restore_active_backup || return
  rm -rf -- "$temp_dir"
}

handle_signal() {
  local signal="$1"
  trap - EXIT HUP INT TERM
  cleanup
  kill -s "$signal" "$$"
}

trap cleanup EXIT

fail=0

mutate() {
  desc="$1"; file="$2"; from="$3"; to="$4"; task="$5"; filter="$6"
  if ! grep -q "$from" "$file"; then
    printf "%-46s SKIP (anchor moved: %s)\n" "$desc" "$from"
    fail=1
    return
  fi
  if ! cp "$file" "$temp_dir/mutation-orig.bak"; then
    printf "%-46s SKIP (backup failed)\n" "$desc"
    fail=1
    return
  fi
  active_file="$file"
  active_backup="$temp_dir/mutation-orig.bak"
  trap 'handle_signal HUP' HUP
  trap 'handle_signal INT' INT
  trap 'handle_signal TERM' TERM
  python3 - "$file" "$from" "$to" <<'PY'
import sys
path, old, new = sys.argv[1], sys.argv[2], sys.argv[3]
src = open(path).read()
open(path, "w").write(src.replace(old, new, 1))
PY
  if ./gradlew "$task" --tests "$filter" --rerun -q >"$temp_dir/mutation-out.txt" 2>&1; then
    printf "%-46s NOT CAUGHT  <-- vacuous test\n" "$desc"
    fail=1
  else
    printf "%-46s caught\n" "$desc"
  fi
  if ! restore_active_backup; then
    printf "Failed to restore mutation backup for %s\n" "$file" >&2
    exit 1
  fi
  trap - HUP INT TERM
}

mutate "http accepted as a trusted scheme" \
  webview/src/commonMain/kotlin/com/lokalapps/sdk/payment/webview/WebViewConfig.kt \
  'if (scheme != HTTPS_SCHEME) return null' \
  'if (scheme != HTTPS_SCHEME && scheme != "http") return null' \
  :webview:testAndroidHostTest '*BridgeHostPolicyTest'

mutate "customui cancel code copied from checkout" \
  gateways/razorpay-customui/src/commonMain/kotlin/com/lokalapps/sdk/payment/razorpay/RazorpayCustomUiResult.kt \
  'const val PAYMENT_CANCELLED = 5' \
  'const val PAYMENT_CANCELLED = 0' \
  :gateways:razorpay-customui:testAndroidHostTest '*RazorpayCustomUiResultTest'

mutate "juspay charged demoted to pending" \
  gateways/juspay/src/commonMain/kotlin/com/lokalapps/sdk/payment/juspay/JuspayMappings.kt \
  'PaymentResult.Success(data)' \
  'PaymentResult.Pending(data)' \
  :gateways:juspay:testAndroidHostTest '*JuspayMappingsTest'

mutate "upiParam accepts an empty key" \
  gateways/upi-intent/src/commonMain/kotlin/com/lokalapps/sdk/payment/upiintent/UpiIntentResultMapper.kt \
  'if (eq > 0 &&' \
  'if (eq >= 0 &&' \
  :gateways:upi-intent:testAndroidHostTest '*UpiIntentResultMapperTest'

mutate "razorpay signature wire key renamed" \
  gateways/razorpay-checkout/src/commonMain/kotlin/com/lokalapps/sdk/payment/razorpay/RazorpayResultMapper.kt \
  '@SerialName("razorpay_signature")' \
  '@SerialName("signature")' \
  :gateways:razorpay-checkout:testAndroidHostTest '*RazorpayResultMapperTest'

echo
if [ "$fail" -eq 0 ]; then
  echo "All mutations were caught."
else
  echo "Some mutations were not caught, or an anchor moved. See rows above."
fi
git status --short -- '*/src/commonMain' | grep -v WebViewCallbackSafety || true
exit "$fail"
