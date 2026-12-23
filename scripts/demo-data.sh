#!/usr/bin/env bash
# Synthetic demo data for the walkthrough in the README (Demo): opens three accounts and makes four transfers through
# the gateway, the way a client would, so every rule and the audit trail apply. Leaves one transfer waiting for a
# checker and one posted transfer to reverse, both for the management panel. Each run opens new accounts, so running it
# again adds another set and never meets the daily limit of an earlier one.
#
#   docker compose --profile demo run --rm demo-data    # inside compose (no tools needed on the host)
#   scripts/demo-data.sh                                # from the host: needs curl, jq and COREBANK_DEMO_USER_PASSWORD
#
# Prints identifiers and statuses only; never an IBAN or a TCKN (CLAUDE.md, forbidden patterns).
set -euo pipefail

# shellcheck source=scripts/demo-client.sh
source "$(dirname "$0")/demo-client.sh"

# TRY needs a checker STRICTLY above 50000.00 (transfer-service's policy); the amounts sit clearly on either side.
readonly BELOW_THRESHOLD_AMOUNT=1250.00
readonly REVERSIBLE_AMOUNT=750.00
readonly ABOVE_THRESHOLD_AMOUNT=60000.00
readonly RETURN_AMOUNT=300.00
# One prefix per run: the idempotency keys stay unique, and the audit trail can be filtered by correlation id.
run_id="demo-$(date +%Y%m%d%H%M%S)"
readonly run_id

echo "Demo data through $GATEWAY_URL, correlation ids starting with $run_id"
admin_token=$(token accountadmin1)
zeynep_current=$(open_account "$CUSTOMER_ONE" "Zeynep Arslan" "$ZEYNEP_TCKN" 150000.00 "customer1-current")
zeynep_savings=$(open_account "$CUSTOMER_ONE" "Zeynep Arslan" "$ZEYNEP_TCKN" 20000.00 "customer1-savings")
mehmet_current=$(open_account "$CUSTOMER_TWO" "Mehmet Demir" "$MEHMET_TCKN" 5000.00 "customer2-current")

customer_one_token=$(token customer1)
transfer "$customer_one_token" "$zeynep_current" "$mehmet_current" "$BELOW_THRESHOLD_AMOUNT" POSTED "rent" >/dev/null
transfer "$customer_one_token" "$zeynep_current" "$mehmet_current" "$REVERSIBLE_AMOUNT" POSTED "duplicate" >/dev/null
transfer "$customer_one_token" "$zeynep_current" "$zeynep_savings" "$ABOVE_THRESHOLD_AMOUNT" PENDING_APPROVAL \
  "savings" >/dev/null
transfer "$(token customer2)" "$mehmet_current" "$zeynep_current" "$RETURN_AMOUNT" POSTED "refund" >/dev/null

echo "Done. In the panel: approve the 60000.00 transfer (checker1, Approvals), request the reversal of the 750.00"
echo "one (reverser1, Transfers) and decide it (checker2, Reversals); see README, Demo."
