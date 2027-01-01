set -e
U=http://127.0.0.1:55981
H=(-sS -b jar -c jar -H 'Content-Type: application/json' -H "Origin: $U")
for back in 0 2 4; do
 due=$(TZ=Europe/Berlin date -d "$back days ago" +%F); dow=$(LC_ALL=C TZ=Europe/Berlin date -d "$back days ago" +%a | cut -c1-2 | tr a-z A-Z); last=$(date -d "$due -7 days" +%F)
 for way in undotake undoskip undoqueued; do for plan in weekly rolling first; do
  P="\"rollingIntervalDays\":7"; from=$due; [ $plan = weekly ] && P="\"rrule\":\"FREQ=WEEKLY;BYDAY=$dow\""; [ $plan = rolling ] && from=$last
  curl "${H[@]}" $U/api/medications -d "{\"name\":\"$way-$plan-$back\",\"dose\":\"1 mg\",\"startsOn\":\"$from\",\"schedules\":[{\"windowStart\":\"06:00\",\"windowEnd\":\"06:30\",\"timesOfDay\":[\"06:00\"],$P}]}" -o r.json -w "%{http_code} "
 done; done
done; echo
docker exec od-pg psql -U healthlog -At -c "update medications set created_at = now() - interval '40 days' where name like 'undo%'"
curl "${H[@]}" $U/api/medications -o m.json
python3 - <<'P' > takes.txt
import json,datetime as d
from zoneinfo import ZoneInfo
b=ZoneInfo('Europe/Berlin'); t=d.datetime.now(b)
for m in json.load(open('m.json'))['data']:
    way,plan,back=m['name'].split('-')
    if plan=='rolling' and way.startswith('undo'):
        print(m['id'],(t-d.timedelta(days=int(back)+7)).replace(hour=6,minute=5,second=0,microsecond=0).astimezone(d.timezone.utc).strftime('%Y-%m-%dT%H:%M:%SZ'))
P
while read id at; do curl "${H[@]}" $U/api/medications/$id/intake -d "{\"takenAt\":\"$at\"}" -o /dev/null -w "%{http_code} "; done < takes.txt; echo
