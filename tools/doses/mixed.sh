# Two plans on one medication: every 3 days counted from the last dose, and daily at 00:30.
# The first dose is left out, the one three days ago is taken. startsOn 3 days ago is the control.
set -e
U=http://127.0.0.1:55981
H=(-sS -b jar -c jar -H 'Content-Type: application/json' -H "Origin: $U")
export TZ=$ZONE
utc(){ date -u -d "@$(date -d "$1" +%s)" +%FT%TZ; }
# The moment named twice: as the slot and as the time it was taken.
took(){ curl "${H[@]}" $U/api/medications/intake/bulk -H "Idempotency-Key: $3" -d "{\"entries\":[{\"medicationId\":\"$1\",\"idempotencyKey\":\"$3\",\"scheduledFor\":\"$2\",\"takenAt\":\"$2\",\"skipped\":false}]}" -o r.json -w ' took %{http_code}'; }
for way in card form reminder; do for morning in a b; do for start in 6 3; do for ahead in 30 180; do
  t=$(date -d "+$ahead minutes" +%H:%M); name=$way-$morning-$start-$ahead
  curl "${H[@]}" $U/api/medications -d "{\"name\":\"$name\",\"dose\":\"5 mg\",\"startsOn\":\"$(date -d "$start days ago" +%F)\",\"schedules\":[{\"windowStart\":\"$t\",\"windowEnd\":\"23:59\",\"timesOfDay\":[\"$t\"],\"rollingIntervalDays\":3},{\"windowStart\":\"00:30\",\"windowEnd\":\"01:30\",\"timesOfDay\":[\"00:30\"]}]}" -o r.json -w "$name $t %{http_code}"
  id=$(python3 -c "import json;print(json.load(open('r.json'))['data']['id'])")
  took $id $(utc "$(date -d '3 days ago' +%F) $t") $(uuidgen)
  [ $morning = a ] || took $id $(utc "$(date +%F) 00:30") $(uuidgen)
  echo; sleep 2
done; done; done; done
