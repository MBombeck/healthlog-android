# A server of its own with one account. IMAGE says which.
set -e
docker rm -f od-app od-pg > /dev/null 2>&1 || true
docker network create od > /dev/null 2>&1 || true
ST=$(openssl rand -hex 24)
docker run -d --name od-pg --network od -e POSTGRES_USER=healthlog -e POSTGRES_PASSWORD=throwaway -e POSTGRES_DB=healthlog postgres:18-alpine > /dev/null
until docker exec od-pg pg_isready -h 127.0.0.1 -U healthlog > /dev/null 2>&1; do sleep 1; done
U=http://127.0.0.1:55981
docker run -d --name od-app --network od -p 127.0.0.1:55981:3000 -e DATABASE_URL="postgresql://healthlog:throwaway@od-pg:5432/healthlog?schema=public" \
  -e ENCRYPTION_KEY="$(openssl rand -hex 32)" -e API_TOKEN_HMAC_KEY="$(openssl rand -hex 32)" -e APP_URL=$U -e NEXT_PUBLIC_APP_URL=$U \
  -e SESSION_COOKIE_SECURE=false -e SETUP_TOKEN="$ST" "$IMAGE" > /dev/null
for _ in $(seq 120); do curl -fsS $U/api/version 2> /dev/null && break; sleep 2; done; echo
rm -f jar
H=(-sS -b jar -c jar -H 'Content-Type: application/json' -H "Origin: $U")
curl "${H[@]}" $U/api/auth/register -d "{\"email\":\"tester@example.org\",\"username\":\"tester\",\"password\":\"correct horse battery\",\"timezone\":\"${ZONE:-Europe/Berlin}\",\"setupToken\":\"$ST\"}" -o /dev/null -w 'account %{http_code}\n'
