# A plan every three days from the last dose. The web ticks the coming dose early, the phone sends its own take an hour later.
set -e
U=http://127.0.0.1:55981
H=(-sS -b jar -c jar -H 'Content-Type: application/json' -H "Origin: $U")
Z=$(cat zone)
docker exec od-pg psql -U healthlog -At -c "delete from medications"
now=$(date +%s)
for early in 40 120 130 200 400; do
  due=$((now + (early - 60) * 60)); due=$((due - due % 60))
  hm=$(TZ=$Z date -d @$due +%H:%M); last=$((due - 3 * 86400))
  for way in card form; do for wait in queued overnight; do
    curl "${H[@]}" $U/api/medications -d "{\"name\":\"$way-$wait-$early\",\"dose\":\"1 mg\",\"startsOn\":\"$(TZ=$Z date -d @$last +%F)\",\"schedules\":[{\"windowStart\":\"$hm\",\"windowEnd\":\"23:59\",\"timesOfDay\":[\"$hm\"],\"rollingIntervalDays\":3}]}" -o r.json -w "$way-$wait-$early %{http_code} "
    id=$(python3 -c "import json;print(json.load(open('r.json'))['data']['id'])")
    docker exec od-pg psql -U healthlog -qAt -c "update medications set created_at = now() - interval '40 days' where id='$id'"
    at=$(date -u -d @$last +%FT%TZ)
    curl "${H[@]}" $U/api/medications/$id/intake -d "{\"takenAt\":\"$at\",\"scheduledFor\":\"$at\"}" -o /dev/null -w "%{http_code}\n"
  done; done
done
