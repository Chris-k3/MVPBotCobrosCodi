#!/usr/bin/env bash
# Prueba real de CoDi con Pey por $0.01 MXN (monto fijo, no se puede cambiar).
#
# Uso:
#   export PEY_API_KEY=...            # de portal.pey.mx (no la escribas en ningún archivo)
#   export PEY_BANK_ACCOUNT_ID=...    # opcional: id de la cuenta en Pey (no la CLABE). Si solo tienes una cuenta, déjalo vacío.
#   bash pey-prueba-1-centavo.sh 4421234567     # celular de 10 dígitos que va a pagar
#
# Qué hace:
#   1. Manda una solicitud CoDi de $0.01 al celular (POST /codi/pn).
#   2. Consulta cada 10 s el estado (GET /transaction/{id}) hasta que diga PAID o pasen 6 minutos.
#
# Ojo: con la cuenta de prueba que da Pey, el dinero NO se devuelve. Por eso el monto está fijo en $0.01.

set -euo pipefail

MONTO="0.01"
API="${PEY_API_URL:-https://api.pey.mx}"
TEL="${1:-}"

if [[ -z "${PEY_API_KEY:-}" ]]; then
  read -r -s -p "Pega tu API key de Pey (no se muestra): " PEY_API_KEY; echo
fi
if [[ ! "$TEL" =~ ^[0-9]{10}$ ]]; then
  echo "Uso: bash $0 <celular de 10 dígitos>"; exit 1
fi
command -v python3 >/dev/null || { echo "Necesitas python3 para leer el JSON"; exit 1; }

REF=$(( RANDOM % 9000000 + 1000000 ))   # numRef: 7 dígitos
CUERPO=$(TEL="$TEL" REF="$REF" MONTO="$MONTO" CUENTA="${PEY_BANK_ACCOUNT_ID:-}" python3 -c '
import json, os
b = {"amount": float(os.environ["MONTO"]), "phoneNumber": os.environ["TEL"],
     "concept": "Prueba DentalBot 1 centavo", "expiration": 360, "numRef": os.environ["REF"],
     "metadata": {"origen": "prueba-1-centavo"}}
if os.environ["CUENTA"]:
    b["bankAccountId"] = os.environ["CUENTA"]
print(json.dumps(b))')

echo "Enviando cobro de \$${MONTO} a ...${TEL: -4} (ref ${REF})"
RESP=$(curl -sS -w '\n%{http_code}' -X POST "$API/codi/pn" \
  -H "Authorization: Bearer $PEY_API_KEY" -H "Content-Type: application/json" -d "$CUERPO")
CODIGO=$(tail -n1 <<<"$RESP"); JSON=$(sed '$d' <<<"$RESP")
echo "HTTP $CODIGO"; echo "$JSON"
[[ "$CODIGO" =~ ^2 ]] || { echo "Pey rechazó la solicitud. Revisa el mensaje de arriba."; exit 1; }

TX=$(python3 -c 'import json,sys; d=json.loads(sys.argv[1]); d=d.get("data",d); print(d.get("transactionId",""))' "$JSON")
[[ -n "$TX" ]] || { echo "No vino transactionId en la respuesta"; exit 1; }
echo "transactionId: $TX"
echo "Acepta el cobro en la app de tu banco. Reviso cada 10 s..."

for i in $(seq 1 36); do
  sleep 10
  E=$(curl -sS "$API/transaction/$TX" -H "Authorization: Bearer $PEY_API_KEY")
  ST=$(python3 -c 'import json,sys; d=json.loads(sys.argv[1]); d=d.get("data",d); print(d.get("status","?"))' "$E" 2>/dev/null || echo "?")
  echo "[$((i*10))s] status=$ST"
  if [[ "$ST" == "PAID" ]]; then echo "✅ Pago recibido."; echo "$E"; exit 0; fi
done
echo "⏱️ No se pagó en 6 minutos (la solicitud expira). Último estado: $ST"
exit 2
