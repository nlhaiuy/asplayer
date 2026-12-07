H=https://api.asmr-200.com/api
echo "== popular"
curl -s -m 30 -X POST "$H/recommender/popular" -H 'content-type: application/json' -d '{"keyword":" ","page":1,"subtitle":0,"localSubtitledWorks":[],"withPlaylistStatus":[]}' | jq -c '{pg:.pagination, w:[.works[0:4][]|{id,dl:.dl_count,age:.age_category,rc:.review_count}]}' | head -c 600
echo; echo "== popular2"
curl -s -m 30 -X POST "$H/recommender/popular" -H 'content-type: application/json' -d '{"keyword":"","page":2,"pageSize":20,"subtitle":1,"localSubtitledWorks":[],"withPlaylistStatus":[]}' | head -c 400
echo; echo "== age"
curl -s -m 30 "$H/works?order=release&sort=desc&page=1&pageSize=3" | jq -c '[.works[]|{id,age:.age_category}]'
