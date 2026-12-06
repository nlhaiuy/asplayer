H=https://api.asmr-200.com/api
t() {
  name="$1"; path="$2"; shift 2
  echo "== $name"
  curl -s -m 30 -G "$H/$path" "$@" | jq -c '{total:.pagination.totalCount, n:(.works|length), f:(.works[0]|{source_id,rate_average_2dp,duration,age_category,price,dl_count})}' 2>&1 | head -c 400
}
o="--data-urlencode order=release --data-urlencode page=1"
t "rate4.5" 'search/$rate:4.5$' $o
t "age adult" 'search/$age:adult$' $o
t "age general" 'search/$age:general$' $o
t "sell1000" 'search/$sell:1000$' $o
t "duration60" 'search/$duration:60$' $o
t "lang" 'search/$lang:zh-cn$' $o
t "-tag" 'search/$-tag:耳掏$' $o
t "tag+va" 'search/$tag:耳掏$ $va:小野大輔$' $o
t "works rate" works $o --data-urlencode rate=4.9
t "works duration" works $o --data-urlencode duration=300
t "works tags" works $o --data-urlencode tags=4
t "works nsfw" works $o --data-urlencode nsfw=false
echo "== tags (no auth)"; curl -s -m 30 "$H/tags" | head -c 300
echo "== tags (auth none) with pageSize"; curl -s -m 30 "$H/tags?page=1&pageSize=3" | head -c 300
