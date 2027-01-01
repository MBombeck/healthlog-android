# The slot has passed. The web ticked it early, and now the phone sends its take: at the slot, or three minutes after it.
set -e
U=http://127.0.0.1:55981
H=(-sS -b jar -c jar -H 'Content-Type: application/json' -H "Origin: $U")
Z=$(cat zone)
docker exec od-pg psql -U healthlog -At -c "delete from medications"
due=$(($(date +%s) - 600)); due=$((due - due % 60)); hm=$(TZ=$Z date -d @$due +%H:%M)
utc() { date -u -d @$1 +%FT%TZ; }
for early in 40 120 200; do for after in 0 3; do for before in taken skipped; do for age in old chain; do for way in card form; do
  n=$way-late$after-$before$age-$early
  curl "${H[@]}" $U/api/medications -d "{\"name\":\"$n\",\"dose\":\"1 mg\",\"startsOn\":\"$(TZ=$Z date -d @$((due - $([ $age = chain ] && echo 9 || echo 8) * 86400)) +%F)\",\"schedules\":[{\"windowStart\":\"$hm\",\"windowEnd\":\"23:59\",\"timesOfDay\":[\"$hm\"],\"rollingIntervalDays\":3}]}" -o r.json -w "$n %{http_code} "
  id=$(python3 -c "import json;print(json.load(open('r.json'))['data']['id'])")
  docker exec od-pg psql -U healthlog -qAt -c "update medications set created_at = now() - interval '40 days' where id='$id'"
  last=$(utc $((due - 3 * 86400)))
  # Every dose since the first, or only the last one.
  if [ $age = chain ]; then for d in 9 6; do
    t=$(utc $((due - d * 86400))); curl "${H[@]}" $U/api/medications/$id/intake -d "{\"takenAt\":\"$t\",\"scheduledFor\":\"$t\"}" -o /dev/null -w "%{http_code} "
  done; fi
  if [ $before = taken ]; then
    curl "${H[@]}" $U/api/medications/$id/intake -d "{\"takenAt\":\"$last\",\"scheduledFor\":\"$last\"}" -o /dev/null -w "%{http_code}\n"
  else
    first=$(utc $((due - 6 * 86400)))
    [ $age = chain ] || curl "${H[@]}" $U/api/medications/$id/intake -d "{\"takenAt\":\"$first\",\"scheduledFor\":\"$first\"}" -o /dev/null -w "%{http_code} "
    curl "${H[@]}" $U/api/medications/$id/intake -d "{\"skipped\":true,\"scheduledFor\":\"$last\"}" -o /dev/null -w "%{http_code}\n"
  fi
done; done; done; done; done
