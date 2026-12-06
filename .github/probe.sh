H=https://api.asmr-200.com/api
t() {
  name="$1"; path="$2"; shift 2
  echo "== $name"
  curl -s -m 30 -G "$H/$path" "$@" | jq -c '{total:.pagination.totalCount, n:(.works|length), f:(.works[0]|{source_id,rate_average_2dp,duration,age_category,price,dl_count})}' 2>&1 | head -c 400
}
o="--data-urlencode order=release --data-urlencode page=1"
t "age r15" 'search/$age:r15$' $o
t "dur3600" 'search/$duration:3600$' $o
t "dur7200" 'search/$duration:7200$' $o
t "price" 'search/$price:500$' $o
t "tag" 'search/$tag:ASMR$' $o
t "-tag ASMR" 'search/$tag:ASMR$ $-tag:ASMR$' $o
t "tag+rate" 'search/$tag:ASMR$ $rate:4.8$' $o
t "rate+age+sell" 'search/$rate:4.8$ $age:general$ $sell:500$' $o
t "text+rate" 'search/百合 $rate:4.5$' $o
