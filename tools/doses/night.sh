# The cases beside the 72: undo by list and adherence, early doses, doses as needed.
set -e
U=http://127.0.0.1:55981
H=(-sS -b jar -c jar -H 'Content-Type: application/json' -H "Origin: $U")
docker exec od-pg psql -U healthlog -At -c "delete from medications"

add(){ curl "${H[@]}" $U/api/medications -d "{\"name\":\"$1\",\"dose\":\"1 mg\",\"startsOn\":\"$2\",$3}" -o r.json -w "$1 %{http_code}\n"; grep -q error\":null r.json || cut -c1-300 r.json; }
daily(){ echo "\"schedules\":[{\"windowStart\":\"$1\",\"windowEnd\":\"23:59\",\"timesOfDay\":[\"$1\"],\"rrule\":\"FREQ=DAILY\"}]"; }
today=$(TZ=Europe/Berlin date +%F); past=$(TZ=Europe/Berlin date -d '-2 hours' +%H:%M); far=$(TZ=Europe/Berlin date -d '+7 hours' +%H:%M)
for n in undoskip undotake editback deletedtake deletedskip; do add $n $today "$(daily $past)"; done
start=$(TZ=Europe/Berlin date -d '+7 hours' +%F)
for n in early7 early7queued early7overnight; do add $n $start "$(daily $far)"; done
six=$(TZ=Europe/Berlin date -d "+350 minutes" +%H:%M); add early6 $(TZ=Europe/Berlin date -d "+350 minutes" +%F) "$(daily $six)"
for n in online-0 online-20 online-58 online-61 queued-0 queued-20 queued-58 queued-61 queued-1800 overnight-0 overnight-20 overnight-58 overnight-61 overnight-1800 samekey-0 samekey-120; do add $n $today '"asNeeded":true,"schedules":[]'; done
docker exec od-pg psql -U healthlog -At -c "update medications set created_at = now() - interval '40 days'"
