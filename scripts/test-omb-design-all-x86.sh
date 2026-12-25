#!/usr/bin/env bash
# The emulator-runner executes individual YAML script lines in separate shells.
# Keep both independent suite outcomes and only pass when both pass.
set -uo pipefail
notif=0
design=0
bash scripts/test-notification-share-x86.sh || notif=$?
bash scripts/test-omb-design-x86.sh || design=$?
echo "NOTIFICATION_EXIT=$notif DESIGN_EXIT=$design"
test "$notif" = 0 && test "$design" = 0
