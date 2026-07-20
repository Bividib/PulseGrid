#!/bin/sh
set -eu

SEMP_BASE="${SOLACE_SEMP_BASE_URL:-http://solace:8080/SEMP/v2/config}"
ADMIN_USERNAME="${SOLACE_ADMIN_USERNAME:-admin}"
ADMIN_PASSWORD="${SOLACE_ADMIN_PASSWORD:-admin}"
VPN_NAME="${SOLACE_VPN:-pulsegrid}"
APP_PROFILE="${SOLACE_APP_PROFILE:-pulsegrid-app}"
APP_ACL="${SOLACE_APP_ACL:-pulsegrid-app}"
CONTROL_PLANE_USERNAME="${SOLACE_CONTROL_PLANE_USERNAME:-pulsegrid-control-plane}"
CONTROL_PLANE_PASSWORD="${SOLACE_CONTROL_PLANE_PASSWORD:-pulsegrid-control-plane}"
WORKER_USERNAME="${SOLACE_WORKER_USERNAME:-pulsegrid-worker}"
WORKER_PASSWORD="${SOLACE_WORKER_PASSWORD:-pulsegrid-worker}"
DLQ_NAME="q.pulsegrid.dlq"

json_escape() {
  printf '%s' "$1" | sed 's/\\/\\\\/g; s/"/\\"/g'
}

request() {
  req_method="$1"
  req_path="$2"
  req_payload="${3:-}"
  response_file="/tmp/solace-response.json"

  if [ -n "$req_payload" ]; then
    HTTP_CODE=$(curl --silent --show-error \
      --user "${ADMIN_USERNAME}:${ADMIN_PASSWORD}" \
      --request "$req_method" \
      --header "Content-Type: application/json" \
      --data "$req_payload" \
      --output "$response_file" \
      --write-out '%{http_code}' \
      "${SEMP_BASE}${req_path}")
  else
    HTTP_CODE=$(curl --silent --show-error \
      --user "${ADMIN_USERNAME}:${ADMIN_PASSWORD}" \
      --request "$req_method" \
      --output "$response_file" \
      --write-out '%{http_code}' \
      "${SEMP_BASE}${req_path}")
  fi
}

require_success() {
  operation="$1"
  case "$HTTP_CODE" in
    200|201) ;;
    *)
      echo "Solace bootstrap failed while ${operation}; HTTP ${HTTP_CODE}" >&2
      cat /tmp/solace-response.json >&2 || true
      exit 1
      ;;
  esac
}

ensure_object() {
  collection_path="$1"
  item_path="$2"
  payload="$3"
  description="$4"

  request GET "$item_path"
  case "$HTTP_CODE" in
    200)
      request PATCH "$item_path" "$payload"
      require_success "updating ${description}"
      echo "Updated ${description}"
      ;;
    404)
      request POST "$collection_path" "$payload"
      require_success "creating ${description}"
      echo "Created ${description}"
      ;;
    400)
      if grep -Fq '"status":"NOT_FOUND"' /tmp/solace-response.json; then
        request POST "$collection_path" "$payload"
        require_success "creating ${description}"
        echo "Created ${description}"
      else
        echo "Unable to inspect ${description}; HTTP ${HTTP_CODE}" >&2
        cat /tmp/solace-response.json >&2 || true
        exit 1
      fi
      ;;
    *)
      echo "Unable to inspect ${description}; HTTP ${HTTP_CODE}" >&2
      cat /tmp/solace-response.json >&2 || true
      exit 1
      ;;
  esac
}

ensure_subscription() {
  queue_name="$1"
  topic="$2"
  collection_path="/msgVpns/${VPN_NAME}/queues/${queue_name}/subscriptions"

  request GET "${collection_path}?count=100"
  require_success "listing subscriptions for ${queue_name}"

  compact_response=$(tr -d '[:space:]' < /tmp/solace-response.json)
  escaped_topic=$(json_escape "$topic")
  if printf '%s' "$compact_response" | grep -Fq "\"subscriptionTopic\":\"${escaped_topic}\""; then
    echo "Subscription already present: ${queue_name} <- ${topic}"
    return
  fi

  request POST "$collection_path" "{
    \"msgVpnName\": \"${VPN_NAME}\",
    \"queueName\": \"${queue_name}\",
    \"subscriptionTopic\": \"${escaped_topic}\"
  }"
  require_success "subscribing ${queue_name} to ${topic}"
  echo "Subscribed ${queue_name} <- ${topic}"
}

ensure_queue() {
  queue_name="$1"
  access_type="$2"

  if [ "$queue_name" = "$DLQ_NAME" ]; then
    payload="{
      \"msgVpnName\": \"${VPN_NAME}\",
      \"queueName\": \"${queue_name}\",
      \"accessType\": \"non-exclusive\",
      \"egressEnabled\": true,
      \"ingressEnabled\": true,
      \"maxBindCount\": 100,
      \"maxMsgSpoolUsage\": 500,
      \"permission\": \"consume\",
      \"deliveryCountEnabled\": true,
      \"rejectMsgToSenderOnDiscardBehavior\": \"when-queue-enabled\"
    }"
  elif [ "$queue_name" = "q.pulsegrid.metrics" ]; then
    payload="{
      \"msgVpnName\": \"${VPN_NAME}\",
      \"queueName\": \"${queue_name}\",
      \"accessType\": \"${access_type}\",
      \"deadMsgQueue\": \"${DLQ_NAME}\",
      \"egressEnabled\": true,
      \"ingressEnabled\": true,
      \"maxBindCount\": 100,
      \"maxMsgSpoolUsage\": 100,
      \"maxRedeliveryCount\": 5,
      \"permission\": \"consume\",
      \"consumerAckPropagationEnabled\": true,
      \"deliveryCountEnabled\": true,
      \"redeliveryEnabled\": true,
      \"respectDmqEligibleEnabled\": true,
      \"respectTtlEnabled\": true,
      \"rejectMsgToSenderOnDiscardBehavior\": \"when-queue-enabled\"
    }"
  else
    payload="{
      \"msgVpnName\": \"${VPN_NAME}\",
      \"queueName\": \"${queue_name}\",
      \"accessType\": \"${access_type}\",
      \"deadMsgQueue\": \"${DLQ_NAME}\",
      \"egressEnabled\": true,
      \"ingressEnabled\": true,
      \"maxBindCount\": 100,
      \"maxMsgSpoolUsage\": 100,
      \"maxRedeliveryCount\": 5,
      \"permission\": \"consume\",
      \"consumerAckPropagationEnabled\": true,
      \"deliveryCountEnabled\": true,
      \"redeliveryEnabled\": true,
      \"respectDmqEligibleEnabled\": true,
      \"rejectMsgToSenderOnDiscardBehavior\": \"when-queue-enabled\"
    }"
  fi

  ensure_object \
    "/msgVpns/${VPN_NAME}/queues" \
    "/msgVpns/${VPN_NAME}/queues/${queue_name}" \
    "$payload" \
    "queue ${queue_name}"
}

wait_for_message_spool() {
  echo "Waiting for Solace message spool for VPN ${VPN_NAME}..."
  attempt=0
  ready_timeout_seconds="${SOLACE_READY_TIMEOUT_SECONDS:-300}"
  while :; do
    request GET "/msgVpns/${VPN_NAME}/queues?count=1"
    if [ "$HTTP_CODE" = "200" ]; then
      return
    fi

    if ! grep -Fq '"status":"MESSAGE_SPOOL_DATA_NOT_AVAILABLE"' /tmp/solace-response.json; then
      require_success "checking message spool readiness"
    fi

    attempt=$((attempt + 1))
    if [ "$attempt" -ge "$ready_timeout_seconds" ]; then
      echo "Solace message spool did not become ready within ${ready_timeout_seconds} seconds." >&2
      cat /tmp/solace-response.json >&2 || true
      exit 1
    fi
    sleep 1
  done
}

echo "Waiting for Solace SEMP API at ${SEMP_BASE}..."
attempt=0
ready_timeout_seconds="${SOLACE_READY_TIMEOUT_SECONDS:-300}"
until curl --silent --fail \
  --user "${ADMIN_USERNAME}:${ADMIN_PASSWORD}" \
  "${SEMP_BASE}/about/api" >/dev/null 2>&1; do
  attempt=$((attempt + 1))
  if [ "$attempt" -ge "$ready_timeout_seconds" ]; then
    echo "Solace did not become ready within ${ready_timeout_seconds} seconds." >&2
    exit 1
  fi
  sleep 1
done

echo "Provisioning PulseGrid Message VPN and credentials..."
ensure_object \
  "/msgVpns" \
  "/msgVpns/${VPN_NAME}" \
  "{
    \"msgVpnName\": \"${VPN_NAME}\",
    \"authenticationBasicType\": \"internal\",
    \"enabled\": true,
    \"maxConnectionCount\": 100,
    \"maxEndpointCount\": 250,
    \"maxMsgSpoolUsage\": 1500
  }" \
  "Message VPN ${VPN_NAME}"

wait_for_message_spool

ensure_object \
  "/msgVpns/${VPN_NAME}/aclProfiles" \
  "/msgVpns/${VPN_NAME}/aclProfiles/${APP_ACL}" \
  "{
    \"msgVpnName\": \"${VPN_NAME}\",
    \"aclProfileName\": \"${APP_ACL}\",
    \"clientConnectDefaultAction\": \"allow\",
    \"publishTopicDefaultAction\": \"allow\",
    \"subscribeTopicDefaultAction\": \"allow\"
  }" \
  "ACL profile ${APP_ACL}"

ensure_object \
  "/msgVpns/${VPN_NAME}/clientProfiles" \
  "/msgVpns/${VPN_NAME}/clientProfiles/${APP_PROFILE}" \
  "{
    \"msgVpnName\": \"${VPN_NAME}\",
    \"clientProfileName\": \"${APP_PROFILE}\",
    \"allowGuaranteedEndpointCreateEnabled\": false,
    \"allowGuaranteedMsgReceiveEnabled\": true,
    \"allowGuaranteedMsgSendEnabled\": true,
    \"allowSharedSubscriptionsEnabled\": true,
    \"allowTransactedSessionsEnabled\": true,
    \"maxConnectionCountPerClientUsername\": 100
  }" \
  "client profile ${APP_PROFILE}"

control_plane_password=$(json_escape "$CONTROL_PLANE_PASSWORD")
ensure_object \
  "/msgVpns/${VPN_NAME}/clientUsernames" \
  "/msgVpns/${VPN_NAME}/clientUsernames/${CONTROL_PLANE_USERNAME}" \
  "{
    \"msgVpnName\": \"${VPN_NAME}\",
    \"clientUsername\": \"${CONTROL_PLANE_USERNAME}\",
    \"aclProfileName\": \"${APP_ACL}\",
    \"clientProfileName\": \"${APP_PROFILE}\",
    \"enabled\": true,
    \"password\": \"${control_plane_password}\"
  }" \
  "client username ${CONTROL_PLANE_USERNAME}"

worker_password=$(json_escape "$WORKER_PASSWORD")
ensure_object \
  "/msgVpns/${VPN_NAME}/clientUsernames" \
  "/msgVpns/${VPN_NAME}/clientUsernames/${WORKER_USERNAME}" \
  "{
    \"msgVpnName\": \"${VPN_NAME}\",
    \"clientUsername\": \"${WORKER_USERNAME}\",
    \"aclProfileName\": \"${APP_ACL}\",
    \"clientProfileName\": \"${APP_PROFILE}\",
    \"enabled\": true,
    \"password\": \"${worker_password}\"
  }" \
  "client username ${WORKER_USERNAME}"

echo "Provisioning durable queues..."
ensure_queue "$DLQ_NAME" "non-exclusive"
ensure_queue "q.pulsegrid.global-scheduler" "non-exclusive"
ensure_queue "q.pulsegrid.cluster.eu" "non-exclusive"
ensure_queue "q.pulsegrid.cluster.am" "non-exclusive"
ensure_queue "q.pulsegrid.worker.eu.worker-eu-a" "exclusive"
ensure_queue "q.pulsegrid.worker.eu.worker-eu-b" "exclusive"
ensure_queue "q.pulsegrid.worker.eu.worker-eu-c" "exclusive"
ensure_queue "q.pulsegrid.worker.am.worker-am-a" "exclusive"
ensure_queue "q.pulsegrid.worker.am.worker-am-b" "exclusive"
ensure_queue "q.pulsegrid.realtime" "non-exclusive"
ensure_queue "q.pulsegrid.metrics" "non-exclusive"

echo "Provisioning topic subscriptions..."
ensure_subscription "q.pulsegrid.global-scheduler" "pulsegrid/job/queued/v1"
ensure_subscription "q.pulsegrid.global-scheduler" "pulsegrid/job/retrying/v1"
ensure_subscription "q.pulsegrid.global-scheduler" "pulsegrid/cluster/*/capacity-snapshot/v1"
ensure_subscription "q.pulsegrid.global-scheduler" "pulsegrid/cluster/*/placement-rejected/v1"

for region in eu am; do
  cluster_queue="q.pulsegrid.cluster.${region}"
  ensure_subscription "$cluster_queue" "pulsegrid/command/cluster/${region}/place-attempt/v1"
  ensure_subscription "$cluster_queue" "pulsegrid/command/cluster/${region}/cancel-attempt/v1"
  ensure_subscription "$cluster_queue" "pulsegrid/attempt/${region}/*/started/v1"
  ensure_subscription "$cluster_queue" "pulsegrid/attempt/${region}/*/completed/v1"
  ensure_subscription "$cluster_queue" "pulsegrid/attempt/${region}/*/failed/v1"
  ensure_subscription "$cluster_queue" "pulsegrid/attempt/${region}/*/cancelled/v1"
  ensure_subscription "$cluster_queue" "pulsegrid/worker/${region}/*/unhealthy/v1"
done

for worker in worker-eu-a worker-eu-b worker-eu-c; do
  queue_name="q.pulsegrid.worker.eu.${worker}"
  ensure_subscription "$queue_name" "pulsegrid/command/worker/eu/${worker}/run-attempt/v1"
  ensure_subscription "$queue_name" "pulsegrid/command/worker/eu/${worker}/cancel-attempt/v1"
  ensure_subscription "$queue_name" "pulsegrid/command/worker/eu/${worker}/restart/v1"
done

for worker in worker-am-a worker-am-b; do
  queue_name="q.pulsegrid.worker.am.${worker}"
  ensure_subscription "$queue_name" "pulsegrid/command/worker/am/${worker}/run-attempt/v1"
  ensure_subscription "$queue_name" "pulsegrid/command/worker/am/${worker}/cancel-attempt/v1"
  ensure_subscription "$queue_name" "pulsegrid/command/worker/am/${worker}/restart/v1"
done

ensure_subscription "q.pulsegrid.realtime" "pulsegrid/ui/>"
ensure_subscription "q.pulsegrid.realtime" "pulsegrid/job/>"
ensure_subscription "q.pulsegrid.metrics" "pulsegrid/worker/*/*/heartbeat/v1"

echo "Solace provisioning complete."
