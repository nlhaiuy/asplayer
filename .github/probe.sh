H=https://api.asmr-200.com/api
for o in dl_count review_count rate_average_2dp price id random create_date; do
  echo "== $o"
  curl -s -m 30 -G "$H/works" --data-urlencode order=$o --data-urlencode sort=desc --data-urlencode page=1 --data-urlencode pageSize=3 | jq -c '[.works[] | {id, dl:.dl_count, rc:.review_count, rate:.rate_count, avg:.rate_average_2dp, price}]' | head -c 400
done
