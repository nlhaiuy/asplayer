H=https://api.asmr-200.com/api
t() {
  name="$1"; path="$2"; shift 2
  echo "== $name"
  curl -s -m 30 -G "$H/$path" "$@" | jq -c '{total:.pagination.totalCount, n:(.works|length), f:(.works[0]|{source_id,rate_average_2dp,duration,age_category,price,dl_count})}' 2>&1 | head -c 400
}
o="--data-urlencode order=release --data-urlencode page=1"
t "tag+rate" 'search/$tag:ASMR$%20$rate:4.8$' $o
t "rate+age+sell" 'search/$rate:4.8$%20$age:general$%20$sell:500$' $o
t "text+rate" 'search/百合%20$rate:4.5$' $o
t "-tag" 'search/$tag:ASMR$%20$-tag:耳舐め$' $o
t "-tag zh" 'search/$-tag:舔耳$' $o
