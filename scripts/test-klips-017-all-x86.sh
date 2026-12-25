#!/usr/bin/env bash
set -uo pipefail
base=0;design=0;feature=0
bash scripts/test-notification-share-x86.sh || base=$?
bash scripts/test-omb-design-x86.sh || design=$?
bash scripts/test-klips-017-feature-x86.sh || feature=$?
echo "BASE_NOTIFICATION_EXIT=$base DESIGN_EXIT=$design FEATURE_UPGRADE_EXIT=$feature"
test "$base" = 0 && test "$design" = 0 && test "$feature" = 0
