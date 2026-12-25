#!/usr/bin/env bash
# One shell: all independent suites run; no success if any gate fails.
set -uo pipefail
notif=0; design=0; feature=0
bash scripts/test-notification-share-x86.sh || notif=$?
bash scripts/test-omb-design-x86.sh || design=$?
bash scripts/test-klips-016-feature-x86.sh || feature=$?
echo "BASE_NOTIFICATION_EXIT=$notif DESIGN_EXIT=$design FEATURE_UPGRADE_EXIT=$feature"
test "$notif" = 0 && test "$design" = 0 && test "$feature" = 0
