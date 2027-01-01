# 45 cases on the 1.51 image: due 0, 2 and 4 days ago, weekly, rolling with a dose before, rolling without one.
set -e
U=http://127.0.0.1:55981
H=(-sS -b jar -c jar -H 'Content-Type: application/json' -H "Origin: $U")
docker exec od-pg psql -U healthlog -At -c "delete from medications"
for back in 0 2 4; do
 due=$(TZ=Europe/Berlin date -d "$back days ago" +%F); dow=$(LC_ALL=C TZ=Europe/Berlin date -d "$back days ago" +%a | cut -c1-2 | tr a-z A-Z); last=$(date -d "$due -7 days" +%F)
 for way in tap skip form queue twice; do for plan in weekly rolling first; do
  P="\"rollingIntervalDays\":7"; from=$last
  [ $plan = weekly ] && P="\"rrule\":\"FREQ=WEEKLY;BYDAY=$dow\"" && from=$due
  [ $plan = first ] && from=$due
  curl "${H[@]}" $U/api/medications -d "{\"name\":\"$way-$plan-$back\",\"dose\":\"1 mg\",\"startsOn\":\"$from\",\"schedules\":[{\"windowStart\":\"06:00\",\"windowEnd\":\"06:30\",\"timesOfDay\":[\"06:00\"],$P}]}" -o r.json -w "%{http_code} "
 done; done
done; echo
docker exec od-pg psql -U healthlog -At -c "update medications set created_at = now() - interval '40 days'"
curl "${H[@]}" $U/api/medications -o m.json
python3 - <<'P' > takes.txt
import json,datetime as d
from zoneinfo import ZoneInfo
b=ZoneInfo('Europe/Berlin'); t=d.datetime.now(b)
for m in json.load(open('m.json'))['data']:
    way,plan,back=m['name'].split('-')
    if plan=='rolling':
        x=(t-d.timedelta(days=int(back)+7)).replace(hour=6,minute=5,second=0,microsecond=0).astimezone(d.timezone.utc).strftime('%Y-%m-%dT%H:%M:%SZ')
        print(m['id'],x)
P
while read id at; do curl "${H[@]}" $U/api/medications/$id/intake -d "{\"takenAt\":\"$at\"}" -o /dev/null -w "%{http_code} "; done < takes.txt; echo
curl "${H[@]}" $U/api/medications | python3 -c "
import json,sys,collections
d=json.load(sys.stdin)['data']; print(len(d), collections.Counter((m['name'].split('-')[1]+m['name'].split('-')[2],m.get('nextDueAt'),m.get('nextDueOverdue')) for m in d))"
