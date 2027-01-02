# The form with the planned time itself: taken exactly when it was due, 20 minutes ago. One plan (daily, rolling) and
# two (the exact dose on the rolling or the daily one, the other at 18:00), online, offline and with a lost answer.
set -e
U=http://127.0.0.1:55981
H=(-sS -b jar -c jar -H 'Content-Type: application/json' -H "Origin: $U")
export TZ=$ZONE
utc(){ date -u -d "@$(date -d "$1" +%s)" +%FT%TZ; }
took(){ curl "${H[@]}" $U/api/medications/$1/intake -d "{\"takenAt\":\"$2\",\"scheduledFor\":\"$2\"}" -o /dev/null -w ' took %{http_code}'; }
t=$(date -d '20 minutes ago' +%H:%M); echo $t > exact; d=$(date -d '3 days ago' +%F)
daily(){ echo "{\"windowStart\":\"$1\",\"windowEnd\":\"23:59\",\"timesOfDay\":[\"$1\"]}"; }
rolling(){ echo "{\"windowStart\":\"$1\",\"windowEnd\":\"23:59\",\"timesOfDay\":[\"$1\"],\"rollingIntervalDays\":3}"; }
for way in online queue long lost lostlong web; do for plan in daily rolling tworolling twodaily; do
  case $plan in
    daily) s=$(daily $t);; rolling) s=$(rolling $t);;
    tworolling) s="$(rolling $t),$(daily 18:00)";; twodaily) s="$(daily $t),$(rolling 18:00)";;
  esac
  curl "${H[@]}" $U/api/medications -d "{\"name\":\"$plan-$way\",\"dose\":\"5 mg\",\"startsOn\":\"$d\",\"schedules\":[$s]}" -o r.json -w "$plan-$way $t %{http_code}"
  id=$(python3 -c "import json;print(json.load(open('r.json'))['data']['id'])")
  docker exec od-pg psql -U healthlog -qAt -c "update medications set created_at = now() - interval '4 days' where id='$id'"
  case $plan in rolling|tworolling) took $id $(utc "$d $t");; twodaily) took $id $(utc "$d 18:00");; esac
  echo; sleep 2
done; done
