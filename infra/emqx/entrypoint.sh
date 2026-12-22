#!/bin/sh
# EMQX container entrypoint wrapper:
# render built-in database bootstrap CSV from environment secrets (never commit real credentials),
# then hand over to the stock EMQX entrypoint.
set -eu

CSV_PATH="${EMQX_AUTH_BOOTSTRAP_FILE:-/opt/emqx/etc/auth-built-in-db-bootstrap.csv}"

: "${MQTT_GATEWAY_PASSWORD:?MQTT_GATEWAY_PASSWORD is required}"
: "${MQTT_DEVICE_PASSWORD:?MQTT_DEVICE_PASSWORD is required}"

for secret in "$MQTT_GATEWAY_PASSWORD" "$MQTT_DEVICE_PASSWORD"; do
    case "$secret" in
        *,*|*\"*)
            echo "MQTT passwords must not contain commas or double quotes (CSV bootstrap)" >&2
            exit 1
            ;;
    esac
    if [ "$(printf '%s' "$secret" | wc -l)" -ne 0 ]; then
        echo "MQTT passwords must be single-line values" >&2
        exit 1
    fi
done

umask 077
cat > "$CSV_PATH" <<EOF
user_id,password,is_superuser
mes-gateway,${MQTT_GATEWAY_PASSWORD},false
mes-device,${MQTT_DEVICE_PASSWORD},false
EOF

if [ "$#" -eq 0 ]; then
    set -- /opt/emqx/bin/emqx foreground
fi

exec /usr/bin/docker-entrypoint.sh "$@"
