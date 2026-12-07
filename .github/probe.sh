H=https://api.asmr-200.com/api
curl -s -m 30 "$H/works?order=release&sort=desc&page=1&pageSize=2" | jq -c '.works[0]|del(.tags,.vas,.language_editions,.rate_count_detail,.title)|keys'
curl -s -m 30 "$H/works?order=release&sort=desc&page=1&pageSize=6" | jq -c '[.works[]|{nsfw,age:.age_category,ag:.age,r:.rating,ageC:.ageCategory}]'
curl -s -m 30 "$H/work/1635099" | jq -c '{nsfw,age_category,age,ageCategory,rating}'
