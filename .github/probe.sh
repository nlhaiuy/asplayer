H=https://api.asmr-200.com/api
T=$(curl -s -m 30 -X POST "$H/auth/me" -H 'Content-Type: application/json' -d '{"name":"cvcvcv22","password":"123456789s"}' | jq -r .token)
a() { curl -s -m 30 -H "Authorization: Bearer $T" "$@"; }
echo "== tags"; a "$H/tags" | jq -c 'if type=="array" then {n:length, first:.[0:3]} else keys end' | head -c 900
echo "== vas"; a "$H/vas" | jq -c 'if type=="array" then {n:length, first:.[0:3]} else keys end' | head -c 600
echo "== circles"; a "$H/circles" | jq -c 'if type=="array" then {n:length, first:.[0:3]} else keys end' | head -c 600
echo "== search -tag"; a -G "$H/search/%24-tag%3A%E8%80%B3%E8%88%90%E3%82%81%24" --data-urlencode order=release --data-urlencode page=1 | jq -c '{total:.pagination.totalCount}'
